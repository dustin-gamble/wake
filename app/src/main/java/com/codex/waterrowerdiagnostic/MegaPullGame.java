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

/**
 * Mega Pull: a carnival high-striker. Five strokes, hardest you have got; the puck flies up the
 * tower to your peak watts and rings the bell if you clear the target. The target creeps up as
 * your record does. Pure peak, ten seconds, good between sets.
 *
 * <p>3.19.4 (the emulator screenshot was a pole on purple): a night fairground - striped tents, a
 * string of twinkling bulbs, sweeping spotlights, a crowd that jumps when the bell rings - and a
 * tower whose bulbs light up behind the puck and chase when you ring it.
 *
 * <p>Five ways to play, picked from pills drawn on the canvas (there are no header chips):
 * <ul>
 * <li><b>STRIKE</b> - the original five-stroke go, now for prizes on a shelf: a mini plush, a
 * bunny, a teddy at the bell and a giant bear above it. Tier heights are fractions of the bell, so
 * they follow the rower's own record. Best tier ever is {@code megapull.prize} (1-4).</li>
 * <li><b>LADDER</b> - best of three against a named strongman, and there are five of them:
 * Bruno, Magda, Ivo, Olga and Titan, each stronger than the last as a multiple of your own record.
 * Beating the top one you have unlocked opens the next ({@code megapull.rung}); your best pull
 * against each is kept separately as {@code megapull.rival.1}..{@code .5}. Match wins are counted
 * in {@code megapull.wins}.</li>
 * <li><b>STEADY</b> - the consistency test: land five strokes in a row within 9% of the mark. The
 * first stroke sets the mark, and a miss re-sets it to that stroke. Twenty strokes to do it; the
 * record is the fewest strokes it took, {@code megapull.steady}.</li>
 * <li><b>CALL</b> - the barker calls a number and you have to hit it within +/-5 W on the next
 * stroke. Three lives, fourteen strokes; the record is the most numbers hit,
 * {@code megapull.called}.</li>
 * <li><b>TEN</b> - ten pulls, the score is the sum of all ten, so the fade at the end counts. The
 * fatigue (last three against first three) is drawn as you go. Record {@code megapull.ten}.</li>
 * </ul>
 *
 * <p><b>Tickets</b> ({@code megapull.tickets}) are paid out per stroke, by how high that stroke
 * went, and fly across the screen into the booth roll. They buy the prizes on the shelf outright -
 * tap one you can afford - so a bad night still moves you toward the giant bear. What you have
 * bought is a bitmask in {@code megapull.owned}.
 *
 * <p>A <b>weekly board</b> hangs on the left: the best pull of each day of the current week
 * ({@code megapull.week.0}..{@code .6}, cleared when {@code megapull.weekid} changes).
 *
 * <p>Fireworks go up when a record falls, and the crowd fills in and gets louder the closer you are
 * to the bell (or the strongman's mark, or five in a row).
 */
final class MegaPullGame extends GameView {

    private enum Phase { READY, RIVAL_TURN, PULLING, ROUND_END, RESULT }

    private enum Mode { STRIKE, RIVAL, STEADY, CALL, TEN }

    private static final Mode[] MODES = {Mode.STRIKE, Mode.RIVAL, Mode.STEADY, Mode.CALL, Mode.TEN};
    private static final String[] MODE_NAMES = {"STRIKE", "LADDER", "STEADY", "CALL", "TEN"};
    /** Remembered for the life of the process, so going again keeps the mode you picked. */
    private static Mode lastMode = Mode.STRIKE;

    private static final int STROKES = 5;
    private static final int RIVAL_STROKES = 3;
    private static final int STEADY_TARGET = 5;
    private static final int STEADY_LIMIT = 20;
    private static final float STEADY_TOLERANCE = 0.09f;
    /** The rower asked for this by name: hit the called number within five watts either way. */
    private static final int CALL_BAND = 5;
    private static final int CALL_LIVES = 3;
    private static final int CALL_LIMIT = 14;
    private static final int TEN_PULLS = 10;
    /** Seconds a result stays up before the next go arms itself, so nobody has to let go of the handle. */
    private static final double REARM_SECONDS = 8.0;

    /** The ladder, weakest first. Strength is a multiple of your own record (or high watts). */
    private static final String[] RIVALS = {"BRUNO", "MAGDA", "IVO", "OLGA", "TITAN"};
    private static final float[] RIVAL_STRENGTH = {0.88f, 0.97f, 1.05f, 1.14f, 1.25f};
    private static final int[] RIVAL_SINGLET = {0xFFC62F3A, 0xFF2E7DC4, 0xFF2FA05A, 0xFF8A4FC0, 0xFFD8891A};
    private static final float[] RIVAL_SCALE = {0.94f, 0.98f, 1.02f, 1.06f, 1.12f};

    /** Prize tiers as fractions of the bell: mini plush, bunny, teddy (the bell itself), giant bear. */
    private static final float[] PRIZE_AT = {0.72f, 0.86f, 1.0f, 1.08f};
    private static final String[] PRIZE_NAME = {"MINI PLUSH", "BUNNY", "TEDDY", "GIANT BEAR"};
    private static final int[] PRIZE_COLOR = {0xFFFF9EC4, 0xFF8FC8FF, 0xFFC8915A, 0xFF8A5A33};
    private static final float[] PRIZE_X = {0.645f, 0.715f, 0.795f, 0.895f};
    private static final float[] PRIZE_SIZE = {30f, 42f, 56f, 90f};
    /** Tickets each prize costs at the booth, if you would rather buy it than pull for it. */
    private static final int[] PRIZE_COST = {60, 150, 320, 700};

    private static final String[] WEEKDAY = {"M", "T", "W", "T", "F", "S", "S"};

    private static final int[] FIREWORK = {0xFFFF5A7A, 0xFFF5C518, 0xFF6BD8FF, 0xFF35D0BA,
            0xFFB78CFF, 0xFFFFFFFF};

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Fx.Particles fx = new Fx.Particles();
    private final Fx.Particles sparks = new Fx.Particles();
    private final Fx.Shake shake = new Fx.Shake();
    private final android.graphics.Path tent = new android.graphics.Path();
    private final RectF oval = new RectF();
    private final RectF[] pills = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    /** Tap targets on the prize shelf (buy with tickets) and on the strongman ladder. */
    private final RectF[] prizeHit = {new RectF(), new RectF(), new RectF(), new RectF()};
    private final RectF[] rivalHit = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private LinearGradient skyShader;

    /*
     * 3.25.0 graphics pass. Everything below is drawing state only - nothing here feeds the game.
     * Shaders and static paths are built once per view size in ensureScene(); render allocates
     * nothing. Fills that use a shader go through shaderPaint, whose colour is always opaque white.
     */
    private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final Path farPath = new Path();
    private final Path wirePath = new Path();
    private final Path bellPath = new Path();
    private float sceneW;
    private float sceneH;
    /** Where the far ground meets the sky, as a fraction of the height. */
    private static final float HORIZON = 0.82f;
    private LinearGradient groundShader;
    private final LinearGradient[] beamShader = new LinearGradient[3];
    private final LinearGradient[] tentShade = new LinearGradient[2];
    private LinearGradient tentFloorShade;
    private LinearGradient doorShader;
    private LinearGradient towerShader;
    private LinearGradient plinthShader;
    private LinearGradient bellShader;
    private LinearGradient boothShader;
    private LinearGradient awningShade;
    private LinearGradient shelfShader;
    private LinearGradient boardFrameShader;
    private LinearGradient boardInnerShader;
    private LinearGradient skelterShade;
    private static final int FAR_LIGHTS = 40;
    private final float[] farLightX = new float[FAR_LIGHTS];
    private final float[] farLightY = new float[FAR_LIGHTS];
    private int farLights;
    private final float[] tentX = new float[11];
    private double wheelAngle;
    /** The bell flashes when the puck shown on screen reaches it, not when the reading did. */
    private boolean bellFlashed;
    private double bellFlashAt = -10;
    private float puckPrev;
    private float puckVel;
    private float rivalPuckPrev;
    private float rivalPuckVel;

    private static final int RED = 0xFFB8323A;
    private static final int CREAM = 0xFFEDE3D0;
    private static final int GOLD = 0xFFC8962A;
    private static final int HAZE = 0xFF2A1E48;
    private static final int[] SHIRTS = {0xFFC0405A, 0xFF4068C0, 0xFF40A070, 0xFFD0A040, 0xFF8050C0,
            0xFF40A0B0, 0xFFD07040, 0xFFD8D8E0, 0xFF505868, 0xFFB03080};
    private static final int[] SKINS = {0xFFF1C27D, 0xFFE0A47A, 0xFFC68642, 0xFF8D5524, 0xFF6B3E1E};
    private static final int[] HAIRS = {0xFF1A1210, 0xFF3A2414, 0xFF6A4A2A, 0xFFB08A50, 0xFF2A2A2A,
            0xFF8A3A1A};
    private static final int[] BALLOONS = {0xFFFF5A7A, 0xFFF5C518, 0xFF6BD8FF, 0xFF6BFFB8, 0xFFB78CFF};
    private static final int[] GONDOLA = {0xFFC8505A, 0xFF4E78C8, 0xFFD8A040, 0xFF50A878};

    private Mode mode = Mode.STRIKE;
    private Phase phase = Phase.READY;
    private boolean goStarted;
    private int strokesLeft;
    private int peak;
    /** Highest watts since the last stroke tick - one stroke's peak, whatever the phase. */
    private int windowPeak;
    private float puck;          // 0..1 shown
    private float puckTarget;
    /** Watts at the top of the tower. */
    private float scaleMax;
    private int bell;            // watts to ring it
    private boolean rang;
    private boolean success;
    private double resultAt;
    /** The record when this go started; beating it mid-pull fires the NEW BEST burst once. */
    private float recordAtStart;
    private double newBestUntil;

    // Prizes (STRIKE).
    private int prizeTier;
    private int hopTier;
    private double hopAt = -10;

    /** The best single pull of this go, whatever the mode - what the records are written from. */
    private int bestPull;

    // Tickets.
    private int tickets;
    /** Bitmask of prizes bought at the booth, so the shelf keeps them between gos. */
    private int owned;
    private int ticketsThisGo;
    private double ticketPopAt = -10;
    private static final int TK = 16;
    private static final double TK_FLIGHT = 0.8;
    private final float[] tkX = new float[TK];
    private final float[] tkY = new float[TK];
    private final double[] tkAt = new double[TK];
    private final int[] tkVal = new int[TK];
    private final boolean[] tkLive = new boolean[TK];
    private float jarX;
    private float jarY;

    // Weekly bell-height board.
    private final float[] week = new float[7];
    private final float[] weekShown = new float[7];
    private int weekToday;
    private int weekId;

    // Rival ladder (RIVAL).
    private static int lastRivalIdx;
    private int rivalIdx;
    private int rungUnlocked = 1;
    private int matchBest;
    private int rivalRound;
    private int youWins;
    private int rivalWins;
    private int rivalMark;
    private float rivalPuck;
    private float rivalPuckTarget;
    private double rivalTurnAt;
    private boolean rivalSlammed;
    private boolean roundYours;
    private double roundEndAt;

    // Consistency (STEADY).
    private int mark;
    private int streak;
    private int bestStreak;
    private int steadyStrokes;
    private int lastStrokeW;
    private double puckHoldUntil;

    // Called number (CALL).
    private int called;
    private int callsHit;
    private int callStrokes;
    private int callLives;
    private double callAt;
    private int callMiss;

    // Ten pulls (TEN).
    private final int[] tenPull = new int[TEN_PULLS];
    private final float[] tenShown = new float[TEN_PULLS];
    private int tenCount;
    private int tenScore;

    // Feedback line under the big number.
    private String feedback = "";
    private int feedbackColor = TEXT;
    private double feedbackUntil;

    // Crowd: 0 = a few onlookers, 1 = packed and roaring.
    private static final int CROWD = 72;
    /** Three rows of 24, back to front, so the crowd has depth. */
    private static final int CROWD_ROW = CROWD / 3;
    private final float[] crowdIn = new float[CROWD];
    // How each person looks: fixed per seat, from a hash, so nobody changes clothes between frames.
    private final int[] crowdShirt = new int[CROWD];
    private final int[] crowdSkin = new int[CROWD];
    private final int[] crowdHair = new int[CROWD];
    private final int[] crowdHat = new int[CROWD];
    private final float[] crowdTall = new float[CROWD];
    private final float[] crowdWide = new float[CROWD];
    private final float[] crowdJit = new float[CROWD];
    private final int[] crowdBalloon = new int[CROWD];
    private float crowd;
    private boolean celebrate;

    // Fireworks.
    private static final int ROCKETS = 10;
    private final float[] rkX = new float[ROCKETS];
    private final float[] rkY = new float[ROCKETS];
    private final float[] rkVy = new float[ROCKETS];
    private final float[] rkFuse = new float[ROCKETS];
    private final int[] rkCol = new int[ROCKETS];
    private final boolean[] rkLive = new boolean[ROCKETS];
    private final double[] rkBoomAt = new double[ROCKETS];
    private double fireworksUntil;
    private double nextRocketAt;

    MegaPullGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        // render() paints every pixel (the sky overhangs the view), so a view background would
        // only be one more full-screen fill for the GPU.
        setBackground(null);
        for (int i = 0; i < CROWD; i++) {
            crowdShirt[i] = SHIRTS[(int) (hash01(i * 11 + 1) * SHIRTS.length) % SHIRTS.length];
            crowdSkin[i] = SKINS[(int) (hash01(i * 11 + 2) * SKINS.length) % SKINS.length];
            crowdHair[i] = HAIRS[(int) (hash01(i * 11 + 3) * HAIRS.length) % HAIRS.length];
            crowdHat[i] = (int) (hash01(i * 11 + 4) * 6) % 6;
            // Kids to tall adults.
            crowdTall[i] = 0.8f + hash01(i * 11 + 5) * 0.34f;
            crowdWide[i] = 0.85f + hash01(i * 11 + 6) * 0.3f;
            crowdJit[i] = hash01(i * 11 + 7) - 0.5f;
            crowdBalloon[i] = hash01(i * 11 + 8) < 0.17f
                    ? BALLOONS[(int) (hash01(i * 11 + 9) * BALLOONS.length) % BALLOONS.length] : 0;
        }
    }

    /** Deterministic 0..1 from an integer - procedural detail without java.util.Random. */
    private static float hash01(int n) {
        n = (n << 13) ^ n;
        n = n * (n * n * 15731 + 789221) + 1376312589;
        return (n & 0x7fffffff) / (float) 0x7fffffff;
    }

    private static int mix(int a, int b, float f) {
        if (f <= 0f) {
            return a;
        }
        int ar = (a >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF;
        int ab = a & 0xFF;
        int r = ar + (int) ((((b >> 16) & 0xFF) - ar) * f);
        int g = ag + (int) ((((b >> 8) & 0xFF) - ag) * f);
        int bl = ab + (int) (((b & 0xFF) - ab) * f);
        return (a & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    /**
     * Every gradient and static path in the scene, rebuilt only when the view changes size. The
     * geometry here has to match the draw code: tents at 0.17/0.83 of the width, tower from 0.12 to
     * 0.86 of the height, the booth between 0.60 and 0.955 of the width.
     */
    private void ensureScene(float w, float h) {
        if (w == sceneW && h == sceneH && skyShader != null) {
            return;
        }
        sceneW = w;
        sceneH = h;
        Shader.TileMode cl = Shader.TileMode.CLAMP;
        // Deep violet overhead, warming to a magenta haze where the fair's lights hit the horizon.
        skyShader = new LinearGradient(0, 0, 0, h,
                new int[] {0xFF12082A, 0xFF261044, 0xFF4A1A52, 0xFF2A1238, 0xFF0A0E14},
                new float[] {0f, 0.42f, 0.78f, 0.86f, 1f}, cl);
        float hz = h * HORIZON;
        groundShader = new LinearGradient(0, hz, 0, h,
                new int[] {0xFF2C1C40, 0xFF161024, 0xFF07070C}, new float[] {0f, 0.35f, 1f}, cl);
        float len = h * 1.1f;
        beamShader[0] = new LinearGradient(0, 0, 0, -len, 0x46BFD8FF, 0x00BFD8FF, cl);
        beamShader[1] = new LinearGradient(0, 0, 0, -len, 0x56FFF0C8, 0x00FFF0C8, cl);
        beamShader[2] = new LinearGradient(0, 0, 0, -len, 0x6CFFE28A, 0x00FFE28A, cl);
        // Tents are lit from the striker in the middle: bright on the side facing it, dark round the back.
        float tw = w * 0.13f;
        float l0 = w * 0.17f;
        float r0 = w * 0.83f;
        tentShade[0] = new LinearGradient(l0 - tw, 0, l0 + tw, 0,
                new int[] {0xA8000000, 0x58000000, 0x00000000, 0x1CFFE8C0, 0x48000000},
                new float[] {0f, 0.24f, 0.56f, 0.76f, 1f}, cl);
        tentShade[1] = new LinearGradient(r0 - tw, 0, r0 + tw, 0,
                new int[] {0x48000000, 0x1CFFE8C0, 0x00000000, 0x58000000, 0xA8000000},
                new float[] {0f, 0.24f, 0.44f, 0.76f, 1f}, cl);
        tentFloorShade = new LinearGradient(0, h * 0.5f, 0, h * 0.9f + dp(10f),
                new int[] {0x00000000, 0x00000000, 0x78000000}, new float[] {0f, 0.5f, 1f}, cl);
        float doorTop = h * 0.66f + dp(26f);
        float doorBottom = h * 0.9f + dp(10f);
        doorShader = new LinearGradient(0, doorTop, 0, doorBottom,
                new int[] {0xFF7A3220, 0xFFE0883A, 0xFFFFD884}, new float[] {0f, 0.55f, 1f}, cl);
        float cx = w * 0.5f;
        towerShader = new LinearGradient(cx - dp(18f), 0, cx + dp(18f), 0,
                new int[] {0xFF1A1030, 0xFF4A3078, 0xFF8462C0, 0xFF4A3078, 0xFF140C26},
                new float[] {0f, 0.28f, 0.42f, 0.72f, 1f}, cl);
        float base = h * 0.86f;
        plinthShader = new LinearGradient(0, base, 0, base + dp(20f), 0xFF7454A6, 0xFF22163A, cl);
        bellShader = new LinearGradient(-dp(19f), 0, dp(19f), 0,
                new int[] {0xFF6A4606, 0xFFD8A828, 0xFFFFF2A8, 0xFFC08A18, 0xFF4A3004},
                new float[] {0f, 0.3f, 0.42f, 0.66f, 1f}, cl);
        bellPath.rewind();
        bellPath.moveTo(-dp(19f), 0);
        bellPath.cubicTo(-dp(15f), -dp(4f), -dp(15f), -dp(21f), 0, -dp(22f));
        bellPath.cubicTo(dp(15f), -dp(21f), dp(15f), -dp(4f), dp(19f), 0);
        bellPath.lineTo(dp(19f), dp(2.5f));
        bellPath.lineTo(-dp(19f), dp(2.5f));
        bellPath.close();
        float awnBot = h * 0.245f;
        float shelfY = h * 0.44f;
        boothShader = new LinearGradient(0, awnBot, 0, shelfY, 0xF0401634, 0xF01C0A22, cl);
        awningShade = new LinearGradient(0, h * 0.20f, 0, awnBot + dp(12f),
                new int[] {0x78000000, 0x18000000, 0x00000000}, new float[] {0f, 0.6f, 1f}, cl);
        shelfShader = new LinearGradient(0, shelfY - dp(2f), 0, shelfY + dp(11f), 0xFFA8703E, 0xFF4A2A14, cl);
        float by0 = h * 0.47f;
        float by1 = h * 0.66f;
        boardFrameShader = new LinearGradient(0, by0 - dp(4f), 0, by1 + dp(4f), 0xFF7A56B0, 0xFF3A2460, cl);
        boardInnerShader = new LinearGradient(0, by0 + dp(18f), 0, by1, 0xFF261C3E, 0xFF120C1C, cl);
        float sx = w * 0.655f;
        float sh = w * 0.02f;
        skelterShade = new LinearGradient(sx - sh, 0, sx + sh, 0,
                new int[] {0x30FFE8C0, 0x00000000, 0x98000000}, new float[] {0f, 0.35f, 1f}, cl);

        // The far side of the fair: stalls, domes and trees, one hazy silhouette path.
        farPath.rewind();
        farLights = 0;
        float x = -dp(20f);
        int n = 0;
        while (x < w + dp(20f)) {
            float sw = dp(50f) + hash01(n * 7 + 1) * dp(90f);
            float stall = h * (0.03f + hash01(n * 7 + 2) * 0.055f);
            int type = (int) (hash01(n * 7 + 3) * 4) % 4;
            if (type == 0) {
                farPath.addRect(x, hz - stall, x + sw, hz + dp(2f), Path.Direction.CW);
                farPath.moveTo(x - dp(4f), hz - stall);
                farPath.lineTo(x + sw * 0.5f, hz - stall * 1.6f);
                farPath.lineTo(x + sw + dp(4f), hz - stall);
                farPath.close();
            } else if (type == 1) {
                farPath.addRect(x, hz - stall * 0.6f, x + sw, hz + dp(2f), Path.Direction.CW);
                oval.set(x, hz - stall * 1.25f, x + sw, hz);
                farPath.addOval(oval, Path.Direction.CW);
            } else if (type == 2) {
                float cr = sw * 0.28f;
                farPath.addCircle(x + sw * 0.3f, hz - cr * 0.9f, cr, Path.Direction.CW);
                farPath.addCircle(x + sw * 0.62f, hz - cr * 1.3f, cr * 1.15f, Path.Direction.CW);
                farPath.addCircle(x + sw * 0.85f, hz - cr * 0.7f, cr * 0.8f, Path.Direction.CW);
                farPath.addRect(x + sw * 0.1f, hz - cr, x + sw, hz + dp(2f), Path.Direction.CW);
            } else {
                farPath.addRect(x, hz - stall * 0.7f, x + sw, hz + dp(2f), Path.Direction.CW);
                farPath.addRect(x + sw * 0.45f, hz - stall * 1.6f, x + sw * 0.45f + dp(4f), hz - stall * 0.7f,
                        Path.Direction.CW);
                farPath.addRect(x + sw * 0.3f, hz - stall * 2.0f, x + sw * 0.75f, hz - stall * 1.6f,
                        Path.Direction.CW);
            }
            if (farLights < FAR_LIGHTS && type != 2) {
                farLightX[farLights] = x + sw * (0.2f + 0.6f * hash01(n * 7 + 4));
                farLightY[farLights] = hz - stall * (0.2f + 0.3f * hash01(n * 7 + 5));
                farLights++;
            }
            x += sw * (0.75f + hash01(n * 7 + 6) * 0.5f);
            n++;
        }

        // The wire the bulb string hangs from, sagging a little between bulbs.
        wirePath.rewind();
        int bulbs = 26;
        for (int i = 0; i < bulbs; i++) {
            float f = i / (bulbs - 1f);
            float bx = w * f;
            float by = h * 0.08f + (float) Math.sin(f * Math.PI) * h * 0.1f - dp(6f);
            if (i == 0) {
                wirePath.moveTo(bx, by);
            } else {
                float pf = (i - 1) / (bulbs - 1f);
                float px = w * pf;
                float py = h * 0.08f + (float) Math.sin(pf * Math.PI) * h * 0.1f - dp(6f);
                wirePath.quadTo((px + bx) * 0.5f, (py + by) * 0.5f + dp(7f), bx, by);
            }
        }
        // 3.29: the spotlight beam, built once in its own frame (the canvas turns it), and the far
        // skyline's extent for its baked layer.
        beamPath.rewind();
        beamPath.moveTo(-dp(6f), 0);
        beamPath.lineTo(dp(6f), 0);
        beamPath.lineTo(dp(70f), -len);
        beamPath.lineTo(-dp(70f), -len);
        beamPath.close();
        farPath.computeBounds(farBounds, false);
    }

    @Override
    protected void onStart() {
        fireworksUntil = 0;
        nextRocketAt = 0;
        for (int i = 0; i < ROCKETS; i++) {
            rkLive[i] = false;
            rkBoomAt[i] = -10;
        }
        crowd = 0f;
        for (int i = 0; i < TK; i++) {
            tkLive[i] = false;
        }
        tickets = Math.round(bests.get("megapull.tickets", 0f));
        owned = Math.round(bests.get("megapull.owned", 0f));
        loadWeek();
        for (int i = 0; i < 7; i++) {
            weekShown[i] = 0f;
        }
        resetGo();
    }

    /**
     * Leaving the screen banks anything still in the air, so tickets earned on the last stroke are
     * never lost. Saved here rather than per frame, the way Skyline saves its city.
     */
    @Override
    protected void onStop() {
        for (int i = 0; i < TK; i++) {
            if (tkLive[i]) {
                tkLive[i] = false;
                tickets += tkVal[i];
            }
        }
        bests.putFloat("megapull.tickets", tickets);
        bests.putFloat("megapull.owned", owned);
        // A go that is abandoned half way still happened: bank its best pull, or a record stroke
        // taken on the fourth of five would be thrown away by walking out of the screen.
        finishGo();
        dropLayers();
    }

    /** A fresh go in the current mode. Leaves the rowing clock alone, unlike {@link #start()}. */
    private void resetGo() {
        mode = lastMode;
        phase = Phase.READY;
        goStarted = false;
        strokesLeft = mode == Mode.RIVAL ? RIVAL_STROKES : STROKES;
        peak = 0;
        windowPeak = 0;
        puck = 0f;
        puckTarget = 0f;
        rang = false;
        success = false;
        float best = bests.get("megapull.peak", 0f);
        recordAtStart = best;
        newBestUntil = 0;
        // No record yet: set the bell a fifth above the rower's high power, not a fixed 180 W.
        bell = Math.max(20, best > 0 ? Math.round(best * 1.03f) : (int) Math.round(profile.highWatts() * 1.2));
        scaleMax = bell * 1.15f;
        prizeTier = 0;
        hopTier = 0;
        hopAt = -10;
        youWins = 0;
        rivalWins = 0;
        rivalRound = 1;
        rivalMark = 0;
        rivalPuck = 0f;
        rivalPuckTarget = 0f;
        mark = 0;
        streak = 0;
        bestStreak = 0;
        steadyStrokes = 0;
        lastStrokeW = 0;
        puckHoldUntil = 0;
        feedbackUntil = 0;
        bestPull = 0;
        ticketsThisGo = 0;
        matchBest = 0;
        callsHit = 0;
        callStrokes = 0;
        callLives = CALL_LIVES;
        called = 0;
        callMiss = 0;
        tenCount = 0;
        tenScore = 0;
        for (int i = 0; i < TEN_PULLS; i++) {
            tenPull[i] = 0;
            tenShown[i] = 0f;
        }
        if (mode == Mode.STEADY) {
            scaleMax = (float) Math.max(30.0, profile.highWatts() * 1.35);
        } else if (mode == Mode.TEN) {
            // The bell still means something here - every pull is measured against it.
            scaleMax = (float) Math.max(bell * 1.1, profile.highWatts() * 1.35);
        } else if (mode == Mode.CALL) {
            called = 0;
            newCall();
        } else if (mode == Mode.RIVAL) {
            rungUnlocked = Math.max(1, Math.min(RIVALS.length,
                    Math.round(bests.get("megapull.rung", 1f))));
            rivalIdx = Math.max(0, Math.min(rungUnlocked - 1, lastRivalIdx));
            startRivalTurn();
        }
    }

    /** Who you are up against on the ladder right now. */
    private String rivalName() {
        return RIVALS[Math.max(0, Math.min(RIVALS.length - 1, rivalIdx))];
    }

    /** The number the whole ladder is scaled from: your record, or your high power before there is one. */
    private double benchmark() {
        return recordAtStart > 0 ? recordAtStart : profile.highWatts() * 1.2;
    }

    /** The strongman steps up: sets his mark for this round, then swings (animated in render). */
    private void startRivalTurn() {
        phase = Phase.RIVAL_TURN;
        rivalTurnAt = sessionSeconds;
        rivalSlammed = false;
        peak = 0;
        puck = 0f;
        puckTarget = 0f;
        rang = false;
        strokesLeft = RIVAL_STROKES;
        rivalPuck = 0f;
        rivalPuckTarget = 0f;
        // Each rung is a multiple of your own best, so Bruno is beatable and Titan is not, yet.
        // Leading makes them dig deeper, trailing eases them off - matches should go the distance.
        double base = benchmark() * RIVAL_STRENGTH[rivalIdx];
        double adj = 1.0 + 0.05 * (youWins - rivalWins);
        double m = base * adj * (0.95 + Math.random() * 0.1);
        rivalMark = (int) Math.round(Math.max(profile.typicalWatts(), m));
        scaleMax = Math.max(bell, rivalMark) * 1.15f;
    }

    /** A fresh called number, in the rower's own band, on a 5 W grid and never the same twice. */
    private void newCall() {
        double lo = Math.max(30, profile.lowWatts() * 1.02);
        double hi = Math.max(lo + 30, profile.highWatts() * 1.08);
        int next = called;
        for (int guard = 0; guard < 8 && next == called; guard++) {
            next = (int) (Math.round((lo + Math.random() * (hi - lo)) / 5.0) * 5);
        }
        called = next;
        callAt = sessionSeconds;
        scaleMax = (float) Math.max(called * 1.5, profile.highWatts() * 1.3);
    }

    /**
     * The peak has to be sampled from every reading, not from the stroke tick.
     *
     * <p>This game used to read watts inside {@link #onStroke}, which fires when the stroke
     * <em>counter</em> increments - about a second after the drive, by which time instantaneous
     * power has usually collapsed back toward zero (it reads exactly zero in 27% of samples taken
     * mid-row). The tower was therefore being built from the troughs between pulls, and looked
     * dead however hard the handle was moved.
     */
    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (s == null) {
            return;
        }
        if (s.watts > windowPeak) {
            windowPeak = s.watts;
        }
        if (mode != Mode.STRIKE && mode != Mode.RIVAL) {
            // STEADY, CALL and TEN are judged one stroke at a time, so their puck rides the live
            // drive (windowPeak) in render rather than a running maximum.
            return;
        }
        // Before the first stroke only count readings taken while actually rowing: the S4 holds a
        // stale watts figure after a stop, which would otherwise fling the puck up on its own.
        boolean live = phase == Phase.PULLING || (phase == Phase.READY && driving);
        if (!live) {
            return;
        }
        raisePeak(s.watts);
    }

    /** A reading counts toward this go's peak: puck, bursts, NEW BEST, prize tiers, the bell. */
    private void raisePeak(int watts) {
        if (watts > peak) {
            peak = watts;
            bestPull = Math.max(bestPull, watts);
            matchBest = Math.max(matchBest, watts);
            puckTarget = Math.min(1f, peak / scaleMax);
            fx.burst(getWidth() * 0.5f, getHeight() * 0.85f, 16, dp(150f), 0.5f, dp(3f), 0xFFF5C518, true);
            // Shake scaled to the rower's own power: a typical pull is a solid thump for anyone.
            shake.kick(dp(4f) + (float) (watts / Math.max(1.0, profile.typicalWatts())) * dp(5f));
            if (recordAtStart > 0 && peak > recordAtStart && newBestUntil == 0) {
                newBestUntil = sessionSeconds + 2.5;
                fx.burst(getWidth() * 0.5f, getHeight() * 0.5f, 80, dp(320f), 1.4f, dp(4.5f), 0xFF35D0BA, true);
                shake.kick(dp(18f));
                launchFireworks(5.0);
            }
            if (mode == Mode.STRIKE) {
                int tier = tierFor(peak);
                if (tier > prizeTier) {
                    prizeTier = tier;
                    hopTier = tier;
                    hopAt = sessionSeconds;
                    fx.burst(getWidth() * PRIZE_X[tier - 1], getHeight() * 0.44f - dp(PRIZE_SIZE[tier - 1] * 0.5f),
                            30, dp(180f), 0.9f, dp(3.5f), PRIZE_COLOR[tier - 1], true);
                    say("PRIZE: " + PRIZE_NAME[tier - 1] + "!", PRIZE_COLOR[tier - 1]);
                }
            }
        }
        if (peak >= bell && !rang) {
            rang = true;
            fx.burst(getWidth() * 0.5f, getHeight() * 0.12f, 60, dp(260f), 1.2f, dp(4f), 0xFFF5C518, true);
            shake.kick(dp(16f));
            bests.recordHighest("megapull.peak", peak);
        }
    }

    @Override
    protected void onStroke(int watts) {
        // The tick lands about a second after the drive, so the stroke's own peak is the highest
        // reading since the previous tick, not the power right now.
        int strokeW = Math.max(windowPeak, watts);
        windowPeak = 0;
        if (phase == Phase.READY) {
            phase = Phase.PULLING;
            goStarted = true;
            if (mode == Mode.RIVAL) {
                // This tick's drive usually happened while Bruno was still swinging, when readings
                // are not live - but it spends one of the three strokes, so its peak must count.
                raisePeak(strokeW);
            }
        }
        if (phase != Phase.PULLING) {
            return;
        }
        bestPull = Math.max(bestPull, strokeW);
        if (mode == Mode.STEADY) {
            judgeSteady(strokeW);
            return;
        }
        if (mode == Mode.CALL) {
            judgeCall(strokeW);
            return;
        }
        if (mode == Mode.TEN) {
            judgeTen(strokeW);
            return;
        }
        payTickets(strokeW);
        strokesLeft--;
        if (strokesLeft <= 0) {
            if (mode == Mode.RIVAL) {
                endRound();
            } else {
                endStrike();
            }
        }
    }

    private int tierFor(int watts) {
        int t = 0;
        for (int k = 0; k < PRIZE_AT.length; k++) {
            if (watts >= PRIZE_AT[k] * bell) {
                t = k + 1;
            }
        }
        return t;
    }

    /* ---------------- tickets ---------------- */

    /**
     * Pays the tickets one stroke earned and sends them flying to the booth roll. Priced off the
     * bell, which is itself the rower's own record, so a hard pull is worth the same to anyone.
     */
    private void payTickets(int strokeW) {
        int n = (int) Math.round(6.0 * strokeW / Math.max(20, bell));
        if (strokeW >= bell) {
            n += 6;
        }
        if (n > 0) {
            awardTickets(n, getWidth() * 0.5f, puckY(strokeW));
        }
    }

    /** Spawns the flying tickets; the balance only goes up when one lands in the roll. */
    private void awardTickets(int n, float fromX, float fromY) {
        if (n <= 0) {
            return;
        }
        ticketsThisGo += n;
        int sprites = Math.max(1, Math.min(5, n / 4));
        int each = n / sprites;
        int rest = n - each * sprites;
        for (int k = 0; k < sprites; k++) {
            int value = each + (k == 0 ? rest : 0);
            if (value <= 0) {
                continue;
            }
            boolean flew = false;
            for (int i = 0; i < TK; i++) {
                if (!tkLive[i]) {
                    tkLive[i] = true;
                    tkX[i] = fromX + ((float) Math.random() - 0.5f) * dp(60f);
                    tkY[i] = fromY + ((float) Math.random() - 0.5f) * dp(30f);
                    tkAt[i] = sessionSeconds + k * 0.09;
                    tkVal[i] = value;
                    flew = true;
                    break;
                }
            }
            if (!flew) {
                // Every sprite is already in the air (a stroke payout landing on top of a NEW BEST
                // bonus). Credit it straight into the roll rather than dropping it on the floor -
                // ticketsThisGo has already counted it, so losing it here would not even show.
                tickets += value;
                ticketPopAt = sessionSeconds;
                bests.putFloat("megapull.tickets", tickets);
            }
        }
    }

    private void stepTickets() {
        for (int i = 0; i < TK; i++) {
            if (tkLive[i] && sessionSeconds - tkAt[i] >= TK_FLIGHT) {
                tkLive[i] = false;
                tickets += tkVal[i];
                ticketPopAt = sessionSeconds;
                bests.putFloat("megapull.tickets", tickets);
            }
        }
    }

    /** Buys a prize off the shelf. Tapping is the only way to spend, so it is never a surprise. */
    private boolean buyPrize(int k) {
        if ((owned & (1 << k)) != 0 || tickets < PRIZE_COST[k]) {
            return false;
        }
        tickets -= PRIZE_COST[k];
        owned |= 1 << k;
        bests.putFloat("megapull.tickets", tickets);
        bests.putFloat("megapull.owned", owned);
        // Deliberately NOT written to megapull.prize: that record means the highest tier you have
        // ever *pulled*, and buying the bear with tickets must not claim you rang for it.
        hopTier = k + 1;
        hopAt = sessionSeconds;
        say("BOUGHT: " + PRIZE_NAME[k] + "  -" + PRIZE_COST[k] + " tickets", PRIZE_COLOR[k]);
        fx.burst(getWidth() * PRIZE_X[k], getHeight() * 0.44f - dp(PRIZE_SIZE[k] * 0.5f), 40, dp(200f),
                1.0f, dp(3.5f), PRIZE_COLOR[k], true);
        launchFireworks(3.0);
        return true;
    }

    /* ---------------- the weekly board ---------------- */

    /** Reads this week's board, clearing it when the week has turned over. */
    private void loadWeek() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setFirstDayOfWeek(java.util.Calendar.MONDAY);
        // Monday first: Calendar counts Sunday as 1, so shift and wrap.
        weekToday = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;
        int year = cal.get(java.util.Calendar.YEAR);
        int wk = cal.get(java.util.Calendar.WEEK_OF_YEAR);
        if (cal.get(java.util.Calendar.MONTH) == java.util.Calendar.DECEMBER && wk <= 2) {
            year++; // that last stub of December already belongs to next year's week 1
        }
        weekId = year * 100 + wk;
        if (Math.round(bests.get("megapull.weekid", 0f)) != weekId) {
            for (int i = 0; i < 7; i++) {
                bests.putFloat("megapull.week." + i, 0f);
            }
            bests.putFloat("megapull.weekid", weekId);
        }
        for (int i = 0; i < 7; i++) {
            week[i] = bests.get("megapull.week." + i, 0f);
        }
    }

    /** Puts a pull on today's column of the weekly board if it beats what is already there. */
    private void bankWeek(int watts) {
        if (watts <= 0) {
            return;
        }
        loadWeek();
        if (watts > week[weekToday]) {
            week[weekToday] = watts;
            bests.putFloat("megapull.week." + weekToday, watts);
        }
    }

    /** Every go ends here: the record, the weekly board and the ticket tally. */
    private void finishGo() {
        if (bestPull > 0) {
            bests.recordHighest("megapull.peak", bestPull);
            bankWeek(bestPull);
        }
    }

    /* ---------------- the called number ---------------- */

    /**
     * The per-stroke modes do not run through {@link #raisePeak}, so the all-time record has to be
     * celebrated here or a record pull in STEADY, CALL or TEN would pass unnoticed.
     */
    private void noteNewBest(int sw) {
        if (recordAtStart > 0 && sw > recordAtStart && newBestUntil == 0) {
            newBestUntil = sessionSeconds + 2.5;
            fx.burst(getWidth() * 0.5f, getHeight() * 0.5f, 80, dp(320f), 1.4f, dp(4.5f), 0xFF35D0BA, true);
            shake.kick(dp(18f));
            launchFireworks(5.0);
            awardTickets(25, getWidth() * 0.5f, getHeight() * 0.5f);
        }
    }

    private void judgeCall(int sw) {
        if (sw <= 0) {
            return;
        }
        noteNewBest(sw);
        callStrokes++;
        lastStrokeW = sw;
        puckHoldUntil = sessionSeconds + 0.9;
        int off = sw - called;
        callMiss = off;
        if (Math.abs(off) <= CALL_BAND) {
            callsHit++;
            awardTickets(8 + callsHit, getWidth() * 0.5f, puckY(sw));
            fx.burst(getWidth() * 0.5f, puckY(sw), 40, dp(220f), 0.9f, dp(3.5f), 0xFFF5C518, true);
            shake.kick(dp(10f));
            say("CALLED IT  " + sw + " W  -  " + callsHit + " hit", 0xFFF5C518);
            newCall();
        } else {
            callLives--;
            shake.kick(dp(12f));
            say((off > 0 ? "OVER BY " : "UNDER BY ") + Math.abs(off) + " W  -  "
                    + (callLives > 0 ? callLives + " left" : "out"), BAD);
            if (callLives > 0) {
                newCall();
            }
        }
        if (callLives <= 0 || callStrokes >= CALL_LIMIT) {
            phase = Phase.RESULT;
            resultAt = sessionSeconds;
            success = callsHit > 0;
            boolean had = bests.has("megapull.called");
            if (bests.recordHighest("megapull.called", callsHit) && had && callsHit > 0) {
                launchFireworks(5.0);
            }
            awardTickets(callsHit * 4, getWidth() * 0.5f, getHeight() * 0.5f);
            finishGo();
        }
    }

    /* ---------------- ten pulls ---------------- */

    private void judgeTen(int sw) {
        if (sw <= 0) {
            return;
        }
        noteNewBest(sw);
        lastStrokeW = sw;
        puckHoldUntil = sessionSeconds + 0.9;
        tenPull[tenCount] = sw;
        tenCount++;
        tenScore += sw;
        payTickets(sw);
        fx.burst(getWidth() * 0.5f, puckY(sw), 24, dp(180f), 0.7f, dp(3f), 0xFFF5C518, true);
        shake.kick(dp(4f) + (float) (sw / Math.max(1.0, profile.typicalWatts())) * dp(5f));
        scaleMax = Math.max(scaleMax, sw * 1.2f);
        int left = TEN_PULLS - tenCount;
        say(sw + " W  ·  total " + tenScore + (left > 0 ? "  ·  " + left + " to go" : ""),
                sw >= bell ? 0xFFF5C518 : TEXT);
        if (tenCount >= TEN_PULLS) {
            phase = Phase.RESULT;
            resultAt = sessionSeconds;
            boolean had = bests.has("megapull.ten");
            success = bests.recordHighest("megapull.ten", tenScore);
            if (success && had) {
                launchFireworks(5.0);
            }
            awardTickets(Math.round(tenScore / Math.max(20f, bell) * 5f), getWidth() * 0.5f,
                    getHeight() * 0.5f);
            finishGo();
        }
    }

    /** The fade: the last three pulls against the first three, 1.0 = no drop-off at all. */
    private float tenFade() {
        if (tenCount < 4) {
            return 1f;
        }
        int early = 0;
        int late = 0;
        for (int i = 0; i < 3; i++) {
            early += tenPull[i];
            late += tenPull[tenCount - 1 - i];
        }
        return early <= 0 ? 1f : late / (float) early;
    }

    private void endStrike() {
        phase = Phase.RESULT;
        resultAt = sessionSeconds;
        success = prizeTier > 0;
        finishGo();
        if (prizeTier > 0) {
            boolean had = bests.has("megapull.prize");
            boolean better = bests.recordHighest("megapull.prize", prizeTier);
            if ((better && had) || prizeTier == PRIZE_AT.length) {
                launchFireworks(5.0);
            }
            hopTier = prizeTier;
            awardTickets(prizeTier * 15, getWidth() * PRIZE_X[prizeTier - 1], getHeight() * 0.42f);
        }
    }

    private void endRound() {
        roundYours = peak > rivalMark;
        if (roundYours) {
            youWins++;
            fx.burst(getWidth() * 0.5f, getHeight() * 0.45f, 50, dp(260f), 1.0f, dp(4f), ACCENT, true);
            say("ROUND YOURS  " + peak + " vs " + rivalMark + " W", ACCENT);
            awardTickets(20, getWidth() * 0.5f, getHeight() * 0.45f);
        } else {
            rivalWins++;
            shake.kick(dp(8f));
            say(rivalName() + " TAKES IT  " + peak + " vs " + rivalMark + " W", BAD);
            awardTickets(6, getWidth() * 0.5f, getHeight() * 0.45f);
        }
        phase = Phase.ROUND_END;
        roundEndAt = sessionSeconds;
        // Your best pull against this particular strongman, kept per rung.
        bests.recordHighest("megapull.rival." + (rivalIdx + 1), matchBest);
        finishGo();
    }

    private void judgeSteady(int sw) {
        if (sw <= 0) {
            return; // no reading landed for that stroke; do not judge it on nothing
        }
        noteNewBest(sw);
        steadyStrokes++;
        lastStrokeW = sw;
        puckHoldUntil = sessionSeconds + 0.9;
        if (mark <= 0) {
            mark = sw;
            streak = 1;
            say("MARK SET  " + sw + " W - now match it", ACCENT);
        } else if (Math.abs(sw - mark) <= steadyBand()) {
            streak++;
            awardTickets(4 + streak * 2, getWidth() * 0.5f, puckY(sw));
            fx.burst(getWidth() * 0.5f, puckY(sw), 30, dp(200f), 0.8f, dp(3.5f), 0xFF6BFFB8, true);
            shake.kick(dp(6f));
            say("HIT  " + sw + " W  -  " + streak + " in a row", 0xFF6BFFB8);
        } else {
            say((sw > mark ? "TOO HARD  " : "TOO SOFT  ") + sw + " W - new mark", BAD);
            shake.kick(dp(10f));
            mark = sw;
            streak = 1;
        }
        scaleMax = Math.max(scaleMax, mark * 1.35f);
        bestStreak = Math.max(bestStreak, streak);
        if (streak >= STEADY_TARGET) {
            phase = Phase.RESULT;
            resultAt = sessionSeconds;
            success = true;
            fx.burst(getWidth() * 0.5f, getHeight() * 0.12f, 60, dp(260f), 1.2f, dp(4f), 0xFFF5C518, true);
            boolean had = bests.has("megapull.steady");
            if (bests.recordLowest("megapull.steady", steadyStrokes) && had) {
                launchFireworks(5.0);
            }
            awardTickets(30, getWidth() * 0.5f, getHeight() * 0.5f);
            finishGo();
        } else if (steadyStrokes >= STEADY_LIMIT) {
            phase = Phase.RESULT;
            resultAt = sessionSeconds;
            success = false;
            finishGo();
        }
    }

    private float steadyBand() {
        return Math.max(6f, mark * STEADY_TOLERANCE);
    }

    private void say(String text, int color) {
        feedback = text;
        feedbackColor = color;
        feedbackUntil = sessionSeconds + 2.2;
    }

    private float puckY(float watts) {
        float h = getHeight();
        float top = h * 0.12f;
        float base = h * 0.86f;
        return base - (base - top) * Math.min(1f, watts / scaleMax);
    }

    /** A pulsing target band across the tower, used by STEADY's mark and CALL's called number. */
    private void drawBand(Canvas c, float cx, float top, float base, float centre, float band,
                          int color, String text) {
        float y0 = base - (base - top) * Math.min(1f, (centre + band) / scaleMax);
        float y1 = base - (base - top) * Math.min(1f, (centre - band) / scaleMax);
        if (y1 - y0 < dp(5f)) {
            float mid = (y0 + y1) * 0.5f;
            y0 = mid - dp(2.5f);
            y1 = mid + dp(2.5f);
        }
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 4);
        paint.setColor(((int) (0x30 + 0x50 * pulse) << 24) | (color & 0x00FFFFFF));
        c.drawRect(cx - dp(70f), y0, cx + dp(70f), y1, paint);
        paint.setColor(color);
        c.drawRect(cx - dp(70f), y0 - dp(1f), cx + dp(70f), y0 + dp(1f), paint);
        c.drawRect(cx - dp(70f), y1 - dp(1f), cx + dp(70f), y1 + dp(1f), paint);
        label(c, text, cx - dp(76f), (y0 + y1) * 0.5f + dp(4f), 9.5f, color, Paint.Align.RIGHT);
    }

    private boolean pillsVisible() {
        return phase == Phase.RESULT || (!goStarted && rivalRound == 1 && phase != Phase.ROUND_END);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            if (pillsVisible()) {
                for (int k = 0; k < pills.length; k++) {
                    if (pills[k].contains(e.getX(), e.getY())) {
                        lastMode = MODES[k];
                        resetGo();
                        return true;
                    }
                }
            }
            // Buying a prize with tickets works at any point in a STRIKE go.
            if (mode == Mode.STRIKE) {
                for (int k = 0; k < prizeHit.length; k++) {
                    if (prizeHit[k].contains(e.getX(), e.getY())) {
                        if (buyPrize(k)) {
                            return true;
                        }
                        if ((owned & (1 << k)) == 0) {
                            say(PRIZE_NAME[k] + " costs " + PRIZE_COST[k] + " - you have " + tickets,
                                    FAINT);
                            return true;
                        }
                    }
                }
            }
            // Picking a strongman off the ladder, but never mid-match.
            if (mode == Mode.RIVAL && (!goStarted || phase == Phase.RESULT)) {
                for (int k = 0; k < rivalHit.length; k++) {
                    if (rivalHit[k].contains(e.getX(), e.getY())) {
                        if (k < rungUnlocked) {
                            lastRivalIdx = k;
                            resetGo();
                        } else {
                            say(RIVALS[k] + " is locked - beat " + RIVALS[rungUnlocked - 1] + " first",
                                    FAINT);
                        }
                        return true;
                    }
                }
            }
            if (phase == Phase.RESULT) {
                resetGo();
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    /* ---------------- fireworks ---------------- */

    private void launchFireworks(double seconds) {
        fireworksUntil = Math.max(fireworksUntil, sessionSeconds + seconds);
        if (nextRocketAt < sessionSeconds) {
            nextRocketAt = sessionSeconds;
        }
    }

    private void stepFireworks(float dt, float w, float h) {
        if (sessionSeconds < fireworksUntil && sessionSeconds >= nextRocketAt) {
            nextRocketAt = sessionSeconds + 0.22 + Math.random() * 0.22;
            for (int i = 0; i < ROCKETS; i++) {
                if (!rkLive[i]) {
                    rkLive[i] = true;
                    rkX[i] = w * (0.08f + 0.84f * (float) Math.random());
                    rkY[i] = h;
                    // Tuned so every burst lands between ~10% and ~55% of the height, never off the top.
                    rkVy[i] = -h * (0.9f + 0.3f * (float) Math.random());
                    rkFuse[i] = 0.65f + 0.3f * (float) Math.random();
                    rkCol[i] = FIREWORK[(int) (Math.random() * FIREWORK.length) % FIREWORK.length];
                    break;
                }
            }
        }
        for (int i = 0; i < ROCKETS; i++) {
            if (!rkLive[i]) {
                continue;
            }
            rkY[i] += rkVy[i] * dt;
            rkVy[i] += h * 0.55f * dt;
            rkFuse[i] -= dt;
            if (Math.random() < 0.5) {
                sparks.spawn(rkX[i], rkY[i], ((float) Math.random() - 0.5f) * dp(24f), dp(40f), 0.35f,
                        dp(2f), 0xFFFFD58A, false);
            }
            if (rkFuse[i] <= 0f) {
                rkLive[i] = false;
                rkBoomAt[i] = sessionSeconds;
                int n = 34;
                for (int j = 0; j < n; j++) {
                    double a = Math.PI * 2 * j / n;
                    float sp = dp(230f) * (0.85f + 0.3f * (float) Math.random());
                    sparks.spawn(rkX[i], rkY[i], (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                            1.1f + 0.5f * (float) Math.random(), dp(3.2f), rkCol[i], true);
                }
                for (int j = 0; j < 12; j++) {
                    double a = Math.PI * 2 * j / 12 + 0.2;
                    float sp = dp(100f);
                    sparks.spawn(rkX[i], rkY[i], (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                            0.8f, dp(2.5f), 0xFFFFFFFF, true);
                }
            }
        }
        sparks.step(dt, dp(90f));
    }

    private void drawFireworks(Canvas c) {
        for (int i = 0; i < ROCKETS; i++) {
            if (rkLive[i]) {
                paint.setColor(0xFFFFF2C8);
                c.drawCircle(rkX[i], rkY[i], dp(3f), paint);
                Fx.glow(c, rkX[i], rkY[i], dp(14f), 0x88FFD58A);
            }
            double since = sessionSeconds - rkBoomAt[i];
            if (since >= 0 && since < 0.3) {
                int a = (int) (0xAA * (1 - since / 0.3));
                Fx.glow(c, rkX[i], rkY[i], dp(110f), (a << 24) | (rkCol[i] & 0x00FFFFFF));
            }
        }
        sparks.draw(c);
    }

    /* ---------------- scenery ---------------- */

    /**
     * The night fair, back to front: stars and a moon, fireworks, sweeping spotlights, the far side
     * of the fair in haze, the ground, a big wheel and a helter-skelter, the prize booth's legs,
     * two lit tents, the bulb string and the crowd.
     */
    private void drawFairground(Canvas c, float w, float h, float dt) {
        double t = sessionSeconds;
        long scene = sceneKey();
        // Stars. 3.29: sorted into four sizes and drawn as four batched dot draws, not 40 circles;
        // a quarter-pixel step in a twinkle is invisible.
        for (int i = 0; i < 40; i++) {
            float sx = (i * 197 % 1000) / 1000f * w;
            float sy = (i * 331 % 1000) / 1000f * h * 0.45f;
            float tw = 0.5f + 0.5f * (float) Math.sin(t * 2 + i);
            dot(Math.min(STAR_SIZES - 1, (int) (tw * STAR_SIZES)), sx, sy);
        }
        for (int k = 0; k < STAR_SIZES; k++) {
            dots(c, k, dp(1f) + (k + 0.5f) / STAR_SIZES * dp(1f), 0x88FFFFFF);
        }
        drawMoon(c, w * 0.355f, h * 0.075f);
        drawFireworks(c);
        // Spotlights from the bottom corners: they sweep the sky when nothing is happening and
        // swing in onto the tower as the crowd builds. Each beam fades out along its length.
        int beam = celebrate ? 2 : crowd > 0.6f ? 1 : 0;
        for (int side = 0; side < 2; side++) {
            float ox = side == 0 ? w * 0.08f : w * 0.92f;
            double sweep = -Math.PI / 2 + Math.sin(t * 0.6 + side * 2) * 0.55;
            double onTower = Math.atan2(h * 0.14f - h, w * 0.5f - ox) + Math.sin(t * 2.5 + side) * 0.05;
            double a = sweep + (onTower - sweep) * Math.min(1f, crowd * 1.2f);
            c.save();
            c.translate(ox, h);
            c.rotate((float) Math.toDegrees(a) + 90f);
            shaderPaint.setColor(0xFFFFFFFF);
            shaderPaint.setShader(beamShader[beam]);
            c.drawPath(beamPath, shaderPaint);
            shaderPaint.setShader(null);
            c.restore();
        }
        // The far side of the fair and the ground (baked: the skyline path is concave and big).
        if (!farLayer.ready(scene)) {
            Canvas bc = farLayer.begin(-dp(30f), farBounds.top - dp(2f), w + dp(30f), h + dp(30f));
            if (bc != null) {
                drawFarAndGround(bc, w, h, false);
                farLayer.end(scene);
            }
        }
        if (farLayer.bmp != null) {
            blit(c, farLayer);
            drawFarLights(c, t);
        } else {
            drawFarAndGround(c, w, h, true);
        }
        // The middle distance: a big wheel that turns faster as the crowd builds, and a helter-skelter.
        wheelAngle += dt * (0.12 + crowd * 0.35 + (celebrate ? 0.4 : 0));
        float wx = w * 0.38f;
        float wy = h * 0.64f;
        float wr = h * 0.14f;
        float sx = w * 0.655f;
        float sTop = h * 0.59f;
        float sGround = h * 0.87f;
        float sHalf = w * 0.02f;
        if (!rideLayer.ready(scene)) {
            float peak = sTop - (sGround - sTop) * 0.2f;
            Canvas bc = rideLayer.begin(wx - wr - dp(8f), Math.min(wy - wr, peak - dp(16f)) - dp(8f),
                    sx + sHalf * 2.2f + dp(8f), Math.max(h * 0.86f, sGround) + dp(10f));
            if (bc != null) {
                drawWheelStatic(bc, wx, wy, wr, h * 0.86f);
                drawSkelterStatic(bc, sx, sTop, sGround, sHalf);
                rideLayer.end(scene);
            }
        }
        if (rideLayer.bmp != null) {
            blit(c, rideLayer);
            drawWheelLive(c, wx, wy, wr, t);
            drawSkelterLive(c, sx, sTop, sGround, sHalf, t);
        } else {
            drawWheelStatic(c, wx, wy, wr, h * 0.86f);
            drawWheelLive(c, wx, wy, wr, t);
            drawSkelterStatic(c, sx, sTop, sGround, sHalf);
            drawSkelterLive(c, sx, sTop, sGround, sHalf, t);
        }
        if (mode == Mode.STRIKE) {
            // The prize booth stands on two posts behind the right-hand tent.
            float bx0 = w * 0.60f;
            float bx1 = w * 0.955f;
            paint.setColor(0x66000000);
            oval.set(bx0 - dp(16f), h * 0.88f - dp(5f), bx0 + dp(20f), h * 0.88f + dp(5f));
            c.drawOval(oval, paint);
            drawPost(c, bx0 - dp(4f), bx0 + dp(6f), h * 0.20f, h * 0.88f);
            drawPost(c, bx1 - dp(6f), bx1 + dp(4f), h * 0.20f, h * 0.88f);
        }
        drawTent(c, 0, w, h, t);
        drawTent(c, 1, w, h, t);
        // A string of bulbs swinging across the top; they flicker faster as the crowd builds.
        // The wire and the bulb holders are baked; the bulbs blink live.
        if (!wireLayer.ready(scene)) {
            Canvas bc = wireLayer.begin(-dp(6f), h * 0.08f - dp(12f), w + dp(6f), h * 0.18f + dp(8f));
            if (bc != null) {
                drawWire(bc, w, h);
                wireLayer.end(scene);
            }
        }
        if (wireLayer.bmp != null) {
            blit(c, wireLayer);
        } else {
            drawWire(c, w, h);
        }
        int n = 26;
        for (int i = 0; i < n; i++) {
            float f = i / (n - 1f);
            float x = w * f;
            float y = h * 0.08f + (float) Math.sin(f * Math.PI) * h * 0.1f;
            boolean on = celebrate ? ((int) (t * 10) + i) % 2 == 0
                    : ((int) (t * (3 + crowd * 5)) + i) % 5 != 0;
            dot(on ? i % 3 : 3, x, y);
        }
        dots(c, 0, dp(5f), 0xFFFF5A7A);
        dots(c, 1, dp(5f), 0xFFF5C518);
        dots(c, 2, dp(5f), 0xFF6BD8FF);
        dots(c, 3, dp(5f), 0xFF3A2A48);
        // Glows and highlights after every bulb: the bulbs are far enough apart that nothing a
        // glow touches is drawn after it, so the order change is invisible.
        for (int i = 0; i < n; i++) {
            float f = i / (n - 1f);
            float x = w * f;
            float y = h * 0.08f + (float) Math.sin(f * Math.PI) * h * 0.1f;
            boolean on = celebrate ? ((int) (t * 10) + i) % 2 == 0
                    : ((int) (t * (3 + crowd * 5)) + i) % 5 != 0;
            if (on) {
                int col = i % 3 == 0 ? 0xFFFF5A7A : i % 3 == 1 ? 0xFFF5C518 : 0xFF6BD8FF;
                Fx.glow(c, x, y, dp(16f), (col & 0x00FFFFFF) | 0x55000000);
                dot(4, x - dp(1.5f), y - dp(1.5f));
            }
        }
        dots(c, 4, dp(1.6f), 0xCCFFFFFF);
        drawCrowd(c, w, h, dt);
    }

    private static final int STAR_SIZES = 4;
    /** Far-window twinkle, in steps: an eighth of the swing each, too fine to see. */
    private static final int TWINKLE_STEPS = 6;

    /** The far side of the fair, pale in the haze, then the ground. Lights go between when live. */
    private void drawFarAndGround(Canvas c, float w, float h, boolean withLights) {
        paint.setColor(0xFF2E1E4A);
        c.drawPath(farPath, paint);
        if (withLights) {
            drawFarLights(c, sessionSeconds);
        }
        // Ground: the fair's floor, darkening toward the viewer.
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(groundShader);
        c.drawRect(-dp(30f), h * HORIZON, w + dp(30f), h + dp(30f), shaderPaint);
        shaderPaint.setShader(null);
    }

    /**
     * The far windows. Every one sits above the horizon, so drawing them after the ground (as the
     * baked path does) changes nothing. Batched by colour and twinkle step.
     */
    private void drawFarLights(Canvas c, double t) {
        for (int i = 0; i < farLights; i++) {
            float tw = 0.6f + 0.4f * (float) Math.sin(t * 1.3 + i * 2.1);
            int step = Math.max(0, Math.min(TWINKLE_STEPS - 1, (int) ((tw - 0.2f) / 0.8f * TWINKLE_STEPS)));
            dot(step * 2 + (i % 3 == 0 ? 0 : 1), farLightX[i], farLightY[i]);
        }
        for (int step = 0; step < TWINKLE_STEPS; step++) {
            float tw = 0.2f + (step + 0.5f) / TWINKLE_STEPS * 0.8f;
            int a = (int) (0x70 + 0x80 * tw) << 24;
            dots(c, step * 2, dp(1.8f), a | 0xFF9EC4);
            dots(c, step * 2 + 1, dp(1.8f), a | 0xFFC870);
        }
    }

    /** The wire the bulb string hangs from, and each bulb's holder. */
    private void drawWire(Canvas c, float w, float h) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0x50C8B8E0);
        c.drawPath(wirePath, paint);
        paint.setStyle(Paint.Style.FILL);
        int n = 26;
        paint.setColor(0xFF1A1226);
        for (int i = 0; i < n; i++) {
            float f = i / (n - 1f);
            float x = w * f;
            float y = h * 0.08f + (float) Math.sin(f * Math.PI) * h * 0.1f;
            c.drawRect(x - dp(2.5f), y - dp(8f), x + dp(2.5f), y - dp(3.5f), paint);
        }
    }

    private void drawMoon(Canvas c, float x, float y) {
        Fx.glow(c, x, y, dp(80f), 0x30F4EEDC);
        paint.setColor(0xFFF2ECDA);
        c.drawCircle(x, y, dp(20f), paint);
        paint.setColor(0xFFDCD2BC);
        c.drawCircle(x - dp(6f), y - dp(4f), dp(4.5f), paint);
        c.drawCircle(x + dp(7f), y + dp(5f), dp(3.5f), paint);
        c.drawCircle(x + dp(2f), y - dp(10f), dp(2.5f), paint);
        // The shadow side, so it reads as a sphere and not a disc.
        paint.setColor(0x30302040);
        c.drawCircle(x + dp(5f), y + dp(3f), dp(17f), paint);
    }

    /** A wooden post with a lit edge on the side facing the tower. */
    private void drawPost(Canvas c, float x0, float x1, float top, float bottom) {
        paint.setColor(0xFF4A2E1A);
        c.drawRect(x0, top, x1, bottom, paint);
        paint.setColor(0xFF9A6A3A);
        c.drawRect(x0, top, x0 + dp(2f), bottom, paint);
        paint.setColor(0xFF24140A);
        c.drawRect(x1 - dp(2f), top, x1, bottom, paint);
    }

    /**
     * The big wheel's fixed parts: shadow, A-frame legs and both rims. The rims used to be drawn
     * over the spokes; the spokes are the rims' own colour at 60%, so over or under reads the same.
     */
    private void drawWheelStatic(Canvas c, float wx, float wy, float r, float ground) {
        paint.setColor(0x60000000);
        oval.set(wx - r * 0.8f, ground - dp(5f), wx + r * 0.8f, ground + dp(6f));
        c.drawOval(oval, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(6f));
        paint.setColor(0xFF2E2048);
        c.drawLine(wx, wy, wx - r * 0.62f, ground, paint);
        c.drawLine(wx, wy, wx + r * 0.62f, ground, paint);
        paint.setStrokeWidth(dp(3f));
        c.drawLine(wx - r * 0.42f, ground - (ground - wy) * 0.32f, wx + r * 0.42f, ground - (ground - wy) * 0.32f,
                paint);
        paint.setStrokeWidth(dp(3.5f));
        paint.setColor(0xFF5E4590);
        c.drawCircle(wx, wy, r, paint);
        paint.setStrokeWidth(dp(1.5f));
        c.drawCircle(wx, wy, r * 0.86f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private final float[] spokePts = new float[12 * 4];

    /** The big wheel's moving parts: spokes, swinging gondolas, chasing rim bulbs and the hub. */
    private void drawWheelLive(Canvas c, float wx, float wy, float r, double t) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0x995E4590);
        for (int i = 0; i < 12; i++) {
            double a = wheelAngle + i * Math.PI / 6;
            spokePts[i * 4] = wx;
            spokePts[i * 4 + 1] = wy;
            spokePts[i * 4 + 2] = wx + (float) Math.cos(a) * r;
            spokePts[i * 4 + 3] = wy + (float) Math.sin(a) * r;
        }
        c.drawLines(spokePts, paint);
        paint.setStyle(Paint.Style.FILL);
        // Gondolas hang straight down whatever the wheel's angle, and swing a little.
        for (int i = 0; i < 12; i++) {
            double a = wheelAngle + i * Math.PI / 6 + Math.PI / 12;
            float gx = wx + (float) Math.cos(a) * r;
            float gy = wy + (float) Math.sin(a) * r;
            float sway = (float) Math.sin(t * 1.4 + i) * dp(1.5f);
            paint.setColor(0xFF2E2048);
            c.drawRect(gx - dp(1f), gy, gx + dp(1f), gy + dp(4f), paint);
            paint.setColor(shade(GONDOLA[i % GONDOLA.length], 0.62f));
            c.drawRoundRect(gx - dp(9f) + sway, gy + dp(3f), gx + dp(9f) + sway, gy + dp(16f), dp(4f), dp(4f), paint);
            paint.setColor(0x90FFD890);
            c.drawRect(gx - dp(6f) + sway, gy + dp(6f), gx + dp(6f) + sway, gy + dp(9.5f), paint);
        }
        // Rim bulbs, batched by colour. They sit on the rim between the gondola hangers.
        int bulbs = 24;
        for (int i = 0; i < bulbs; i++) {
            double a = wheelAngle + i * Math.PI * 2 / bulbs;
            boolean lit = celebrate ? ((int) (t * 8) + i) % 2 == 0 : ((int) (t * 4) + i) % 3 != 0;
            dot(lit ? (i % 2 == 0 ? 0 : 1) : 2, wx + (float) Math.cos(a) * r, wy + (float) Math.sin(a) * r);
        }
        dots(c, 0, dp(2.4f), 0xB8FFD070);
        dots(c, 1, dp(2.4f), 0xB8FF7AA0);
        dots(c, 2, dp(2.4f), 0xFF3A2A50);
        Fx.glow(c, wx, wy, dp(28f), 0x40FFD890);
        paint.setColor(0xFF7A5CA8);
        c.drawCircle(wx, wy, dp(7f), paint);
        paint.setColor(0xFFF5C518);
        c.drawCircle(wx, wy, dp(3f), paint);
    }

    /**
     * A striped helter-skelter's fixed parts: tapered tower, a spiral slide, a cone roof and the
     * gold finial. Baked, so the clipPath that cuts the slide's bands runs once, not every frame.
     */
    private void drawSkelterStatic(Canvas c, float x, float top, float ground, float half) {
        float topHalf = half * 0.62f;
        paint.setColor(0x60000000);
        oval.set(x - half * 2.2f, ground - dp(4f), x + half * 2.2f, ground + dp(5f));
        c.drawOval(oval, paint);
        outline.rewind();
        outline.moveTo(x - topHalf, top);
        outline.lineTo(x + topHalf, top);
        outline.lineTo(x + half, ground);
        outline.lineTo(x - half, ground);
        outline.close();
        paint.setColor(0xFFB2A894);
        c.drawPath(outline, paint);
        // The slide winds round it: slanted red bands, clipped to the tower.
        c.save();
        c.clipPath(outline);
        paint.setColor(0xFF8E2C3A);
        int bands = 8;
        float bandH = (ground - top) / bands;
        for (int b = 0; b < bands; b++) {
            float y = top + b * bandH;
            tent.rewind();
            tent.moveTo(x - half * 1.4f, y + bandH * 0.55f);
            tent.lineTo(x + half * 1.4f, y);
            tent.lineTo(x + half * 1.4f, y + bandH * 0.42f);
            tent.lineTo(x - half * 1.4f, y + bandH * 0.97f);
            tent.close();
            c.drawPath(tent, paint);
        }
        c.restore();
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(skelterShade);
        c.drawPath(outline, shaderPaint);
        shaderPaint.setShader(null);
        // A door at the foot, lit from inside, and the mat the slide lands on.
        paint.setColor(0xFFE0883A);
        c.drawRoundRect(x - half * 0.35f, ground - dp(22f), x + half * 0.35f, ground, dp(4f), dp(4f), paint);
        paint.setColor(0xFF6A2A40);
        c.drawRoundRect(x + half * 0.9f, ground - dp(5f), x + half * 2.1f, ground, dp(2f), dp(2f), paint);
        // Cone roof, half in shadow, with a gold ball and a flag.
        float peak = top - (ground - top) * 0.2f;
        tent.rewind();
        tent.moveTo(x - topHalf * 1.7f, top + dp(2f));
        tent.lineTo(x, peak);
        tent.lineTo(x + topHalf * 1.7f, top + dp(2f));
        tent.close();
        paint.setColor(0xFF9A2E3C);
        c.drawPath(tent, paint);
        tent.rewind();
        tent.moveTo(x, top + dp(2f));
        tent.lineTo(x, peak);
        tent.lineTo(x + topHalf * 1.7f, top + dp(2f));
        tent.close();
        paint.setColor(0xFF5E1A26);
        c.drawPath(tent, paint);
        // (The roof bulbs are drawn live, before this in the original order; they sit on the
        // roof's rim, clear of the finial, so drawing them after it changes nothing.)
        paint.setColor(GOLD);
        c.drawRect(x - dp(1f), peak - dp(16f), x + dp(1f), peak, paint);
        c.drawCircle(x, peak, dp(3f), paint);
    }

    /** The helter-skelter's moving parts: the blinking roof bulbs and the flag. */
    private void drawSkelterLive(Canvas c, float x, float top, float ground, float half, double t) {
        float topHalf = half * 0.62f;
        for (int i = 0; i < 5; i++) {
            boolean lit = ((int) (t * 3) + i) % 2 == 0;
            dot(lit ? 0 : 1, x - topHalf * 1.5f + i * topHalf * 0.75f, top + dp(3f));
        }
        dots(c, 0, dp(2.2f), 0xE0FFD070);
        dots(c, 1, dp(2.2f), 0xFF3A2A50);
        float peak = top - (ground - top) * 0.2f;
        float flap = (float) Math.sin(t * 5 + 1.7) * dp(3f);
        tent.rewind();
        tent.moveTo(x + dp(1f), peak - dp(16f));
        tent.lineTo(x + dp(16f), peak - dp(12f) + flap);
        tent.lineTo(x + dp(1f), peak - dp(8f));
        tent.close();
        paint.setColor(0xFF6BD8FF);
        c.drawPath(tent, paint);
    }

    /** Bottom edge of a tent wall: the front of the drum bulges toward the viewer. */
    private float wallBottom(float x, float tcx, float tw, float floor) {
        float u = (x - tcx) / tw;
        return floor + dp(10f) * (1f - u * u);
    }

    /**
     * A big top: stripes spaced as they would be round a drum, so they crowd together toward the
     * edges; a concave canvas roof; scalloped valance with bulbs; shading from the tower's side; and
     * a doorway lit from inside with its curtains tied back.
     */
    private void drawTent(Canvas c, int k, float w, float h, double t) {
        float tcx = k == 0 ? w * 0.17f : w * 0.83f;
        float tw = w * 0.13f;
        float roofTop = h * 0.50f;
        float eave = h * 0.66f;
        float floor = h * 0.9f;
        float sag = dp(16f);
        int stripes = tentX.length - 1;
        for (int i = 0; i <= stripes; i++) {
            tentX[i] = tcx + tw * (float) Math.sin(-Math.PI / 2 + Math.PI * i / stripes);
        }
        // 3.29: the whole tent is baked except its blinking valance bulbs and the pennant. The
        // bulbs sit on the valance rail, clear of everything drawn after them in the original
        // order (doorway, curtains, flagpole), so drawing them after the bake changes nothing.
        Layer layer = tentLayer[k];
        long scene = sceneKey();
        if (!layer.ready(scene)) {
            Canvas bc = layer.begin(tcx - tw * 1.2f, roofTop - dp(48f), tcx + tw * 1.2f, floor + dp(40f));
            if (bc != null) {
                drawTentBody(bc, k, w, h, t, false);
                layer.end(scene);
            }
        }
        if (layer.bmp != null) {
            blit(c, layer);
            drawTentBulbs(c, k, eave, t);
        } else {
            drawTentBody(c, k, w, h, t, true);
        }
        paint.setColor(0xFFF5C518);
        float flap = (float) Math.sin(t * 5 + k) * dp(4f);
        tent.rewind();
        tent.moveTo(tcx + dp(1.5f), roofTop - dp(28f));
        tent.lineTo(tcx + dp(26f), roofTop - dp(22f) + flap);
        tent.lineTo(tcx + dp(1.5f), roofTop - dp(16f));
        tent.close();
        c.drawPath(tent, paint);
    }

    /** The valance bulbs, batched by colour, then their glows. */
    private void drawTentBulbs(Canvas c, int k, float eave, double t) {
        int stripes = tentX.length - 1;
        for (int i = 0; i <= stripes; i++) {
            boolean on = ((int) (t * 3) + i + k) % 2 == 0 || celebrate;
            dot(on ? 0 : 1, tentX[i], eave - dp(2.5f));
        }
        dots(c, 0, dp(3.2f), 0xFFFFE08A);
        dots(c, 1, dp(3.2f), 0xFF6A5040);
        for (int i = 0; i <= stripes; i++) {
            boolean on = ((int) (t * 3) + i + k) % 2 == 0 || celebrate;
            if (on) {
                Fx.glow(c, tentX[i], eave - dp(2.5f), dp(12f), 0x66FFD070);
            }
        }
    }

    /**
     * A big top without its pennant: stripes spaced as they would be round a drum, a concave
     * canvas roof, scalloped valance, shading from the tower's side, a lit doorway with its
     * curtains tied back, and the flagpole. Bulbs only when drawn live ({@code withBulbs}).
     */
    private void drawTentBody(Canvas c, int k, float w, float h, double t, boolean withBulbs) {
        float tcx = k == 0 ? w * 0.17f : w * 0.83f;
        float tw = w * 0.13f;
        float roofTop = h * 0.50f;
        float eave = h * 0.66f;
        float floor = h * 0.9f;
        float sag = dp(16f);
        int stripes = tentX.length - 1;
        for (int i = 0; i <= stripes; i++) {
            tentX[i] = tcx + tw * (float) Math.sin(-Math.PI / 2 + Math.PI * i / stripes);
        }
        // Contact shadow on the ground.
        paint.setColor(0x80000000);
        oval.set(tcx - tw * 1.14f, floor - dp(4f), tcx + tw * 1.14f, floor + dp(24f));
        c.drawOval(oval, paint);
        // Walls.
        for (int i = 0; i < stripes; i++) {
            float x0 = tentX[i];
            float x1 = tentX[i + 1];
            paint.setColor((i & 1) == 0 ? RED : CREAM);
            tent.rewind();
            tent.moveTo(x0, eave);
            tent.lineTo(x1, eave);
            tent.lineTo(x1, wallBottom(x1, tcx, tw, floor));
            tent.lineTo(x0, wallBottom(x0, tcx, tw, floor));
            tent.close();
            c.drawPath(tent, paint);
        }
        // Roof: each panel's edges sag inward, so the whole roof sweeps like canvas on ropes.
        for (int i = 0; i < stripes; i++) {
            float x0 = tentX[i];
            float x1 = tentX[i + 1];
            paint.setColor((i & 1) == 0 ? RED : CREAM);
            tent.rewind();
            tent.moveTo(tcx, roofTop);
            tent.quadTo(tcx + (x0 - tcx) * 0.5f, (roofTop + eave) * 0.5f + sag * Math.abs(x0 - tcx) / tw,
                    x0, eave);
            tent.lineTo(x1, eave);
            tent.quadTo(tcx + (x1 - tcx) * 0.5f, (roofTop + eave) * 0.5f + sag * Math.abs(x1 - tcx) / tw,
                    tcx, roofTop);
            tent.close();
            c.drawPath(tent, paint);
        }
        // Light and shade over the whole tent: one pass across, one down toward the ground.
        outline.rewind();
        outline.moveTo(tcx, roofTop);
        outline.quadTo(tcx - tw * 0.5f, (roofTop + eave) * 0.5f + sag, tentX[0], eave);
        for (int i = 0; i <= stripes; i++) {
            outline.lineTo(tentX[i], wallBottom(tentX[i], tcx, tw, floor));
        }
        outline.lineTo(tentX[stripes], eave);
        outline.quadTo(tcx + tw * 0.5f, (roofTop + eave) * 0.5f + sag, tcx, roofTop);
        outline.close();
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(tentShade[k]);
        c.drawPath(outline, shaderPaint);
        shaderPaint.setShader(tentFloorShade);
        c.drawPath(outline, shaderPaint);
        shaderPaint.setShader(null);
        // Valance: a scallop under each roof panel, in the other colour, darker toward the edges.
        for (int i = 0; i < stripes; i++) {
            float x0 = tentX[i];
            float x1 = tentX[i + 1];
            float mid = (x0 + x1) * 0.5f;
            float u = Math.abs(mid - tcx) / tw;
            float depth = dp(15f) * Math.max(0.35f, (x1 - x0) / (2f * tw / stripes) * 0.75f);
            float lit = k == 0 ? (mid > tcx ? 1f : 0.62f) : (mid < tcx ? 1f : 0.62f);
            paint.setColor(shade((i & 1) == 0 ? CREAM : RED, lit * (1f - 0.35f * u * u)));
            tent.rewind();
            tent.moveTo(x0, eave - dp(2f));
            tent.lineTo(x1, eave - dp(2f));
            tent.quadTo(mid, eave + depth * 2f, x0, eave - dp(2f));
            tent.close();
            c.drawPath(tent, paint);
        }
        paint.setColor(GOLD);
        c.drawRect(tentX[0], eave - dp(4f), tentX[stripes], eave - dp(1f), paint);
        if (withBulbs) {
            for (int i = 0; i <= stripes; i++) {
                boolean on = ((int) (t * 3) + i + k) % 2 == 0 || celebrate;
                paint.setColor(on ? 0xFFFFE08A : 0xFF6A5040);
                c.drawCircle(tentX[i], eave - dp(2.5f), dp(3.2f), paint);
                if (on) {
                    Fx.glow(c, tentX[i], eave - dp(2.5f), dp(12f), 0x66FFD070);
                }
            }
        }
        // The doorway, lit from inside.
        float dw = tw * 0.44f;
        float dl = tcx - dw * 0.5f;
        float dt = eave + dp(26f);
        float db = floor + dp(10f);
        float dh = db - dt;
        Fx.glow(c, tcx, db - dh * 0.35f, dw * 0.95f, 0x48FFC070);
        tent.rewind();
        tent.moveTo(dl, db);
        tent.lineTo(dl, dt + dw * 0.25f);
        tent.quadTo(dl, dt, tcx, dt);
        tent.quadTo(dl + dw, dt, dl + dw, dt + dw * 0.25f);
        tent.lineTo(dl + dw, db);
        tent.close();
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(doorShader);
        c.drawPath(tent, shaderPaint);
        shaderPaint.setShader(null);
        // Someone inside, against the light.
        paint.setColor(0xCC3A1A14);
        float px = tcx + (k == 0 ? -dw * 0.1f : dw * 0.12f);
        c.drawRoundRect(px - dp(7f), db - dh * 0.42f, px + dp(7f), db, dp(6f), dp(6f), paint);
        c.drawCircle(px, db - dh * 0.42f - dp(7f), dp(6.5f), paint);
        // Curtains tied back on either side.
        for (int side = 0; side < 2; side++) {
            float s = side == 0 ? 1f : -1f;
            float edge = side == 0 ? dl : dl + dw;
            tent.rewind();
            tent.moveTo(edge - s * dp(3f), dt + dw * 0.18f);
            tent.lineTo(edge + s * dw * 0.46f, dt - dp(2f));
            tent.quadTo(edge + s * dw * 0.18f, dt + dh * 0.35f, edge + s * dw * 0.05f, dt + dh * 0.62f);
            tent.quadTo(edge + s * dw * 0.15f, dt + dh * 0.82f, edge - s * dp(2f), db);
            tent.close();
            paint.setColor(0xFF8E2230);
            c.drawPath(tent, paint);
            paint.setColor(GOLD);
            c.drawCircle(edge + s * dw * 0.05f, dt + dh * 0.62f, dp(3f), paint);
        }
        // Light spilling out onto the ground in front.
        paint.setColor(0x38FFB060);
        oval.set(tcx - dw * 0.95f, db - dp(4f), tcx + dw * 0.95f, db + dp(22f));
        c.drawOval(oval, paint);
        // Flagpole, finial and pennant.
        paint.setColor(0xFFF5C518);
        c.drawRect(tcx - dp(1.5f), roofTop - dp(30f), tcx + dp(1.5f), roofTop, paint);
        Fx.glow(c, tcx, roofTop - dp(30f), dp(12f), 0x66F5C518);
        c.drawCircle(tcx, roofTop - dp(30f), dp(3.5f), paint);
    }

    /**
     * The crowd builds as you close in: onlookers drift in from below until the front is packed,
     * the jumping gets higher, arms and pennants go up, and near the top they chant. Three rows,
     * the back one smaller and lost in the haze; everyone has their own build, clothes and hat,
     * a few carry balloons, and the near rows are rim-lit from the tower.
     */
    // Crowd atlas (3.29): every person, arms down and arm up, baked once per screen width.
    private final Layer crowdAtlas = new Layer();
    private static final int ATLAS_COLS = 16;
    private int cellW;
    private int cellH;
    private int cellAnchor;
    private final Rect crowdSrc = new Rect();
    private final RectF crowdDst = new RectF();

    /** A person's place in the crowd, exactly as drawCrowd places them. */
    private float crowdX(float w, int i) {
        int row = i / CROWD_ROW;
        int j = i % CROWD_ROW;
        float offset = row == 0 ? 0.5f : row == 1 ? 0f : 0.25f;
        return w * (j + offset) / CROWD_ROW + crowdJit[i] * dp(16f);
    }

    /**
     * Bakes the atlas: each cell holds one person standing on {@code cellAnchor}, at the same
     * sub-pixel x they stand at on screen, so a blit lands them exactly where the live draw did.
     */
    private void ensureCrowdAtlas(float w) {
        long k = key(29L, w);
        if (crowdAtlas.ready(k)) {
            return;
        }
        // Tallest pose: a raised hand ~76 dp above the feet; widest: that hand ~22 dp out.
        cellW = 2 * (int) Math.ceil(dp(25f));
        cellAnchor = (int) Math.ceil(dp(86f));
        cellH = cellAnchor + (int) Math.ceil(dp(16f));
        for (int i = 0; i < CROWD; i++) {
            crowdFacing[i] = crowdX(w, i) < w * 0.5f ? 1f : -1f;
        }
        int rows = (CROWD * 2 + ATLAS_COLS - 1) / ATLAS_COLS;
        Canvas bc = crowdAtlas.begin(0, 0, ATLAS_COLS * cellW, rows * cellH);
        if (bc == null) {
            return;
        }
        for (int i = 0; i < CROWD; i++) {
            int row = i / CROWD_ROW;
            float x = crowdX(w, i);
            float frac = x - (float) Math.floor(x);
            for (int pose = 0; pose < 2; pose++) {
                int cell = i * 2 + pose;
                float px = (cell % ATLAS_COLS) * cellW + cellW / 2 + frac;
                float gy = (cell / ATLAS_COLS) * cellH + cellAnchor;
                drawPerson(bc, i, row, px, gy, 0f, pose == 1);
            }
        }
        crowdAtlas.end(k);
    }

    /**
     * One person in the crowd, feet at {@code gy}: a raised arm behind the body, long hair, the
     * rim light from the tower, body, neck, head and headwear. {@code x} decides which way they
     * face, so the atlas passes the on-screen side through {@link #crowdFacing}.
     */
    private void drawPerson(Canvas c, int i, int row, float x, float gy, float rise, boolean armUp) {
        float scale = row == 0 ? 1.06f : row == 1 ? 0.86f : 0.7f;
        float haze = row == 0 ? 0f : row == 1 ? 0.3f : 0.58f;
        float night = row == 0 ? 0.5f : row == 1 ? 0.6f : 0.7f;
        int rimCol = row == 0 ? 0x80FFD8A8 : 0x50FFD8A8;
        float s = scale * crowdTall[i];
        float sw = scale * crowdWide[i];
        float hr = dp(9f) * scale;
        float torsoTop = gy - dp(34f) * s;
        float headY = torsoTop - dp(4f) * scale - hr;
        float dir = crowdFacing[i];   // the side facing the tower
        int shirt = mix(shade(crowdShirt[i], night), HAZE, haze);
        int skin = mix(shade(crowdSkin[i], night + 0.12f), HAZE, haze);
        int hair = mix(crowdHair[i], HAZE, haze);
        // A raised arm goes behind the body, so it is drawn first.
        if (armUp) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(6f) * scale);
            paint.setColor(shirt);
            float shx = x + dir * dp(8f) * sw;
            float hx = x + dir * dp(15f) * sw;
            float hy = torsoTop - dp(26f) * s;
            c.drawLine(shx, torsoTop + dp(5f) * s, hx, hy, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(skin);
            c.drawCircle(hx, hy, dp(3.6f) * scale, paint);
        }
        if (crowdHat[i] == 2) {
            // Long hair falls behind the head and shoulders.
            paint.setColor(hair);
            c.drawRoundRect(x - hr * 1.1f, headY - hr * 1.05f, x + hr * 1.1f, headY + hr * 1.5f,
                    hr, hr, paint);
        }
        if (row < 2) {
            // Rim light: the same shapes nudged toward the tower, mostly hidden by the body.
            paint.setColor(rimCol);
            c.drawRoundRect(x - dp(11f) * sw + dir * dp(1.8f), torsoTop - dp(1.2f),
                    x + dp(11f) * sw + dir * dp(1.8f), gy + dp(10f) * s + rise, dp(8f) * sw, dp(8f) * sw,
                    paint);
            c.drawCircle(x + dir * dp(1.6f), headY - dp(1f), hr, paint);
        }
        paint.setColor(shirt);
        c.drawRoundRect(x - dp(11f) * sw, torsoTop, x + dp(11f) * sw, gy + dp(10f) * s + rise,
                dp(8f) * sw, dp(8f) * sw, paint);
        paint.setColor(skin);
        c.drawRect(x - dp(3f) * scale, headY + hr * 0.6f, x + dp(3f) * scale, torsoTop + dp(1f), paint);
        c.drawCircle(x, headY, hr, paint);
        drawHeadwear(c, crowdHat[i], x, headY, hr, hair, mix(shade(lighten(crowdShirt[i], 0.2f),
                night + 0.1f), HAZE, haze), dir);
    }

    /** Which way each person faces (toward the tower), set by drawCrowd from where they stand. */
    private final float[] crowdFacing = new float[CROWD];

    private void drawCrowd(Canvas c, float w, float h, float dt) {
        double t = sessionSeconds;
        float visible = 12 + crowd * (CROWD - 12);
        for (int i = 0; i < CROWD; i++) {
            int order = (i * 37) % CROWD;
            float want = order < visible ? 1f : 0f;
            crowdIn[i] += (want - crowdIn[i]) * Math.min(1f, 3f * dt);
        }
        ensureCrowdAtlas(w);
        for (int row = 2; row >= 0; row--) {
            float scale = row == 0 ? 1.06f : row == 1 ? 0.86f : 0.7f;
            float rowGround = row == 0 ? h + dp(6f) : row == 1 ? h - dp(14f) : h - dp(30f);
            float haze = row == 0 ? 0f : row == 1 ? 0.3f : 0.58f;
            float night = row == 0 ? 0.5f : row == 1 ? 0.6f : 0.7f;
            float offset = row == 0 ? 0.5f : row == 1 ? 0f : 0.25f;
            for (int j = 0; j < CROWD_ROW; j++) {
                int i = row * CROWD_ROW + j;
                float in = crowdIn[i];
                if (in < 0.02f) {
                    continue;
                }
                float x = w * (j + offset) / CROWD_ROW + crowdJit[i] * dp(16f);
                float rise = (1f - in) * dp(80f);
                float jump = celebrate ? (float) Math.abs(Math.sin(t * 9 + i)) * dp(12f)
                        : (float) Math.abs(Math.sin(t * (1.5 + crowd * 6) + i))
                        * (dp(1.5f) + crowd * crowd * dp(11f));
                float gy = rowGround + rise - jump;
                float s = scale * crowdTall[i];
                float sw = scale * crowdWide[i];
                float hr = dp(9f) * scale;
                float torsoTop = gy - dp(34f) * s;
                float headY = torsoTop - dp(4f) * scale - hr;
                float dir = x < w * 0.5f ? 1f : -1f;   // the side facing the tower
                int shirt = mix(shade(crowdShirt[i], night), HAZE, haze);
                boolean armUp = (celebrate && i % 3 == 0) || (crowd > 0.7f && i % 4 == 1)
                        || (crowd > 0.9f && i % 2 == 0);
                // A balloon on a string, bobbing above.
                if (crowdBalloon[i] != 0 && row < 2 && Math.abs(x - w * 0.5f) > dp(120f)) {
                    // (none right under the tower: it is drawn after the crowd and would cut them off)
                    float handX = x - dir * dp(12f) * sw;
                    float bx = handX - dir * dp(6f) + (float) Math.sin(t * 1.1 + i) * dp(3f);
                    float by = headY - dp(46f) * scale + (float) Math.sin(t * 1.7 + i) * dp(4f);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1f));
                    paint.setColor(0x80D8D0E8);
                    c.drawLine(handX, gy - dp(14f) * s, bx, by + dp(12f) * scale, paint);
                    paint.setStyle(Paint.Style.FILL);
                    int bc = mix(shade(crowdBalloon[i], 0.85f), HAZE, haze);
                    paint.setColor(bc);
                    oval.set(bx - dp(10f) * scale, by - dp(12f) * scale, bx + dp(10f) * scale, by + dp(12f) * scale);
                    c.drawOval(oval, paint);
                    paint.setColor(lighten(bc, 0.55f));
                    c.drawCircle(bx - dp(3.5f) * scale, by - dp(5f) * scale, dp(2.6f) * scale, paint);
                }
                // 3.29: a settled person is one sprite from the crowd atlas (both arm poses are baked);
                // anyone still walking in or out is drawn live, because their body stretches.
                if (crowdAtlas.bmp != null && rise < dp(0.5f)) {
                    int cell = i * 2 + (armUp ? 1 : 0);
                    int sl = (cell % ATLAS_COLS) * cellW;
                    int st = (cell / ATLAS_COLS) * cellH;
                    crowdSrc.set(sl, st, sl + cellW, st + cellH);
                    float dl = (float) Math.floor(x) - cellW / 2;
                    float dtop = gy - cellAnchor;
                    crowdDst.set(dl, dtop, dl + cellW, dtop + cellH);
                    c.drawBitmap(crowdAtlas.bmp, crowdSrc, crowdDst, blitPaint);
                } else {
                    drawPerson(c, i, row, x, gy, rise, armUp);
                }
                // Pennants come out once it gets exciting.
                if ((crowd > 0.55f || celebrate) && i % 5 == 0) {
                    float px = x + dp(11f) * sw;
                    float top = gy - dp(72f) * s;
                    paint.setColor(shirt);
                    c.drawRect(px, top, px + dp(2.5f) * scale, gy - dp(30f) * s, paint);
                    int col = mix(FIREWORK[i % 4], HAZE, haze);
                    paint.setColor(col);
                    float wave = (float) Math.sin(t * 8 + i) * dp(5f) * scale;
                    tent.rewind();
                    tent.moveTo(px + dp(2.5f) * scale, top);
                    tent.lineTo(px + dp(26f) * scale, top + dp(7f) * scale + wave);
                    tent.lineTo(px + dp(2.5f) * scale, top + dp(14f) * scale);
                    tent.close();
                    c.drawPath(tent, paint);
                }
            }
        }
        if (!celebrate && crowd > 0.75f && (phase == Phase.PULLING || phase == Phase.READY)
                && ((int) (t * 3) % 2 == 0)) {
            int col = crowd > 0.92f ? 0xFFF5C518 : 0xCCFFFFFF;
            bold(c, "GO!  GO!", w * 0.33f, h * 0.80f, 16f, col, Paint.Align.CENTER);
            bold(c, "GO!  GO!", w * 0.67f, h * 0.80f, 16f, col, Paint.Align.CENTER);
        }
    }

    /** Hair and hats: 0 short hair, 1 cap, 2 long hair, 3 bobble hat, 4 bun, 5 bare. */
    private void drawHeadwear(Canvas c, int kind, float x, float y, float hr, int hair, int hat, float dir) {
        if (kind == 5) {
            return;
        }
        if (kind == 3) {
            paint.setColor(hat);
            oval.set(x - hr * 1.02f, y - hr * 1.15f, x + hr * 1.02f, y + hr * 0.5f);
            c.drawArc(oval, 180f, 180f, true, paint);
            paint.setColor(lighten(hat, 0.3f));
            c.drawRect(x - hr * 1.02f, y - hr * 0.42f, x + hr * 1.02f, y - hr * 0.18f, paint);
            c.drawCircle(x, y - hr * 1.15f, hr * 0.36f, paint);
            return;
        }
        paint.setColor(hair);
        oval.set(x - hr * 1.04f, y - hr * 1.06f, x + hr * 1.04f, y + hr * 0.3f);
        c.drawArc(oval, 180f, 180f, true, paint);
        if (kind == 1) {
            paint.setColor(hat);
            oval.set(x - hr * 1.04f, y - hr * 1.12f, x + hr * 1.04f, y + hr * 0.1f);
            c.drawArc(oval, 180f, 180f, true, paint);
            float b0 = x + dir * hr * 0.3f;
            float b1 = x + dir * hr * 1.6f;
            c.drawRect(Math.min(b0, b1), y - hr * 0.52f, Math.max(b0, b1), y - hr * 0.3f, paint);
        } else if (kind == 4) {
            c.drawCircle(x, y - hr * 1.1f, hr * 0.45f, paint);
        }
    }

    /* ---------------- ticket booth, weekly board, ladder, ten-pull row ---------------- */

    /** The booth roll: the ticket balance, which bounces as each ticket lands in it. */
    private void drawTicketRoll(Canvas c, float w, float h) {
        float x = jarX;
        float y = jarY;
        double since = sessionSeconds - ticketPopAt;
        float pop = since >= 0 && since < 0.4 ? (float) Math.sin(Math.PI * since / 0.4) : 0f;
        float r = dp(26f) + pop * dp(5f);
        // Fixed radius on purpose: Fx.glow caches by radius, and this one is drawn every frame.
        Fx.glow(c, x, y, dp(48f), 0x44F5C518);
        // A roll of tickets seen end-on.
        paint.setColor(0xFF3A2414);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xFFF5C518);
        c.drawCircle(x, y, r * 0.82f, paint);
        paint.setColor(0xFFCE9A0E);
        for (int i = 0; i < 8; i++) {
            double a = sessionSeconds * 0.6 + i * Math.PI / 4;
            c.drawCircle(x + (float) Math.cos(a) * r * 0.5f, y + (float) Math.sin(a) * r * 0.5f,
                    dp(2.4f), paint);
        }
        paint.setColor(0xFF1A1016);
        c.drawCircle(x, y, r * 0.22f, paint);
        if (tickets != ticketTextKey) {
            ticketTextKey = tickets;
            ticketText = tickets + "";
        }
        if (ticketsThisGo != ticketCapKey) {
            ticketCapKey = ticketsThisGo;
            ticketCap = "TICKETS" + (ticketsThisGo > 0 ? "   +" + ticketsThisGo + " this go" : "");
        }
        bold(c, ticketText, x + dp(44f), y + dp(6f), 20f + pop * 4f, 0xFFF5C518, Paint.Align.LEFT);
        label(c, ticketCap, x + dp(44f), y + dp(20f), 9f, FAINT, Paint.Align.LEFT);
    }

    /** Tickets arcing from the pull into the roll. They are the payout, so they have to be seen. */
    private void drawFlyingTickets(Canvas c) {
        for (int i = 0; i < TK; i++) {
            if (!tkLive[i]) {
                continue;
            }
            float p = (float) Math.max(0, (sessionSeconds - tkAt[i]) / TK_FLIGHT);
            if (p <= 0f) {
                continue;
            }
            float x = tkX[i] + (jarX - tkX[i]) * p;
            float y = tkY[i] + (jarY - tkY[i]) * p - (float) Math.sin(Math.PI * p) * dp(120f);
            c.save();
            c.rotate(p * 540f, x, y);
            paint.setColor(0xFFF5C518);
            c.drawRoundRect(x - dp(13f), y - dp(7f), x + dp(13f), y + dp(7f), dp(2f), dp(2f), paint);
            paint.setColor(0xFF8A6A0A);
            c.drawCircle(x - dp(13f), y, dp(2.5f), paint);
            c.drawCircle(x + dp(13f), y, dp(2.5f), paint);
            c.drawRect(x - dp(7f), y - dp(1.5f), x + dp(7f), y + dp(1.5f), paint);
            c.restore();
        }
    }

    /**
     * The weekly board: the best pull of each day this week, hung on a post by the left tent. Today
     * is lit; the bars grow into place rather than appearing.
     */
    private void drawWeekBoard(Canvas c, float w, float h) {
        // 3.29: baked, and rebaked only when something on it changes by a quarter pixel or more
        // (a bar easing into place) - most of the time it is one blit.
        float x0 = w * 0.025f;
        float x1 = w * 0.195f;
        float y0 = h * 0.47f;
        float y1 = h * 0.66f;
        float top = y0 + dp(26f);
        float floor = y1 - dp(16f);
        float peakW = Math.max(1f, Math.max(bell, maxWeek()));
        long k = key(key(key(sceneKey(), weekToday), bell), peakW);
        for (int i = 0; i < 7; i++) {
            float bh = Math.max(0f, Math.min(1f, weekShown[i] / peakW)) * (floor - top);
            k = key(key(k, Math.round(bh * 4f)), Math.round(week[i]));
            k = key(k, week[i] > 0 ? 1 : 0);
        }
        if (!boardLayer.ready(k)) {
            Canvas bc = boardLayer.begin(x0 - dp(14f), y0 - dp(8f), x1 + dp(14f), h * 0.9f + dp(6f));
            if (bc != null) {
                drawWeekBoardBody(bc, w, h);
                boardLayer.end(k);
            }
        }
        if (boardLayer.bmp != null) {
            blit(c, boardLayer);
        } else {
            drawWeekBoardBody(c, w, h);
        }
    }

    private void drawWeekBoardBody(Canvas c, float w, float h) {
        float x0 = w * 0.025f;
        float x1 = w * 0.195f;
        float y0 = h * 0.47f;
        float y1 = h * 0.66f;
        float mx = (x0 + x1) * 0.5f;
        paint.setColor(0x66000000);
        oval.set(mx - dp(18f), h * 0.9f - dp(4f), mx + dp(18f), h * 0.9f + dp(4f));
        c.drawOval(oval, paint);
        drawPost(c, mx - dp(5f), mx + dp(5f), y1, h * 0.9f);
        // Drop shadow, dark outer edge, lit frame, then the recessed face the bars sit in.
        paint.setColor(0x66000000);
        c.drawRoundRect(x0 - dp(1f), y0, x1 + dp(8f), y1 + dp(9f), dp(8f), dp(8f), paint);
        paint.setColor(0xFF120D1C);
        c.drawRoundRect(x0 - dp(4f), y0 - dp(4f), x1 + dp(4f), y1 + dp(4f), dp(8f), dp(8f), paint);
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(boardFrameShader);
        c.drawRoundRect(x0, y0, x1, y1, dp(6f), dp(6f), shaderPaint);
        shaderPaint.setShader(boardInnerShader);
        c.drawRoundRect(x0 + dp(4f), y0 + dp(18f), x1 - dp(4f), y1 - dp(4f), dp(5f), dp(5f), shaderPaint);
        shaderPaint.setShader(null);
        paint.setColor(0x60FFFFFF);
        c.drawRect(x0 + dp(6f), y0, x1 - dp(6f), y0 + dp(1f), paint);
        label(c, "THIS WEEK'S BEST PULL", (x0 + x1) * 0.5f, y0 + dp(13f), 8.5f, 0xFFF5C518,
                Paint.Align.CENTER);
        float top = y0 + dp(26f);
        float floor = y1 - dp(16f);
        float span = (x1 - x0 - dp(16f)) / 7f;
        float peakW = Math.max(1f, Math.max(bell, maxWeek()));
        for (int i = 0; i < 7; i++) {
            float bx = x0 + dp(8f) + i * span;
            float bw = span * 0.62f;
            float value = weekShown[i];
            float bh = Math.max(0f, Math.min(1f, value / peakW)) * (floor - top);
            boolean today = i == weekToday;
            paint.setColor(0xFF261B3A);
            c.drawRoundRect(bx, top, bx + bw, floor, dp(2.5f), dp(2.5f), paint);
            if (bh > 0.5f) {
                int barCol = today ? 0xFFF5C518 : 0xFF35D0BA;
                paint.setColor(shade(barCol, 0.7f));
                c.drawRoundRect(bx, floor - bh, bx + bw, floor, dp(2.5f), dp(2.5f), paint);
                paint.setColor(barCol);
                c.drawRoundRect(bx, floor - bh, bx + bw * 0.72f, floor, dp(2.5f), dp(2.5f), paint);
                if (bh > dp(5f)) {
                    // Gloss down the lit side.
                    paint.setColor(lighten(barCol, 0.45f));
                    c.drawRect(bx + bw * 0.14f, floor - bh + dp(2f), bx + bw * 0.3f, floor - dp(1f), paint);
                }
                if (today) {
                    Fx.glow(c, bx + bw * 0.5f, floor - bh, dp(18f), 0x55F5C518);
                }
            }
            label(c, WEEKDAY[i], bx + bw * 0.5f, y1 - dp(5f), 8f, today ? 0xFFF5C518 : FAINT,
                    Paint.Align.CENTER);
            if (week[i] > 0) {
                label(c, Math.round(week[i]) + "", bx + bw * 0.5f, floor - bh - dp(3f), 7.5f,
                        today ? 0xFFF5C518 : DIM, Paint.Align.CENTER);
            }
        }
        // The bell itself, drawn across the week: a bar reaching it rang it that day.
        float bellLine = floor - Math.min(1f, bell / peakW) * (floor - top);
        paint.setColor(0xFFF0B132);
        for (float dx = x0 + dp(6f); dx < x1 - dp(6f); dx += dp(9f)) {
            c.drawRect(dx, bellLine - dp(1f), dx + dp(5f), bellLine + dp(1f), paint);
        }
        label(c, "BELL " + bell, x1 - dp(8f), bellLine - dp(3f), 7.5f, 0xFFF0B132, Paint.Align.RIGHT);
    }

    /** A HUD panel: soft drop shadow, the fill, a faint border and a lit top edge. */
    private void hudPanel(Canvas c, float l, float t, float r, float b, float rad, int fill) {
        paint.setColor(0x55000000);
        c.drawRoundRect(l + dp(2f), t + dp(4f), r + dp(2f), b + dp(5f), rad, rad, paint);
        paint.setColor(fill);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x2CFFFFFF);
        c.drawRoundRect(l + dp(0.5f), t + dp(0.5f), r - dp(0.5f), b - dp(0.5f), rad, rad, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x50FFFFFF);
        c.drawRect(l + rad, t, r - rad, t + dp(1f), paint);
    }

    private float maxWeek() {
        float m = 0f;
        for (int i = 0; i < 7; i++) {
            m = Math.max(m, week[i]);
        }
        return m;
    }

    /** The ladder of strongmen: who is unlocked, how hard they pull, your best against each. */
    private void drawLadder(Canvas c, float w, float h) {
        float x0 = w * 0.63f;
        float x1 = w * 0.965f;
        float y0 = h * 0.18f;
        float rowH = dp(34f);
        hudPanel(c, x0 - dp(8f), y0 - dp(24f), x1 + dp(8f), y0 + rowH * RIVALS.length + dp(8f), dp(10f),
                0xCC120D1C);
        label(c, "THE LADDER", (x0 + x1) * 0.5f, y0 - dp(8f), 9.5f, 0xFFF5C518, Paint.Align.CENTER);
        for (int k = 0; k < RIVALS.length; k++) {
            RectF r = rivalHit[k];
            r.set(x0, y0 + k * rowH, x1, y0 + (k + 1) * rowH - dp(4f));
            boolean unlocked = k < rungUnlocked;
            boolean current = k == rivalIdx;
            paint.setColor(current ? 0x33F5C518 : unlocked ? 0x18FFFFFF : 0x10FFFFFF);
            c.drawRoundRect(r, dp(6f), dp(6f), paint);
            paint.setColor(unlocked ? RIVAL_SINGLET[k] : 0xFF3A3050);
            c.drawRoundRect(r.left + dp(5f), r.top + dp(6f), r.left + dp(11f), r.bottom - dp(6f),
                    dp(3f), dp(3f), paint);
            int strength = (int) Math.round(benchmark() * RIVAL_STRENGTH[k]);
            bold(c, unlocked ? RIVALS[k] : "? ? ?", r.left + dp(18f), r.centerY() + dp(4f), 11.5f,
                    unlocked ? (current ? 0xFFF5C518 : TEXT) : FAINT, Paint.Align.LEFT);
            if (unlocked) {
                label(c, "~" + strength + " W", r.left + dp(92f), r.centerY() + dp(4f), 9f, DIM,
                        Paint.Align.LEFT);
                float mine = bests.get("megapull.rival." + (k + 1), 0f);
                label(c, mine > 0 ? "you " + Math.round(mine) + " W" : "not met",
                        r.right - dp(8f), r.centerY() + dp(4f), 9f,
                        mine > strength ? ACCENT : FAINT, Paint.Align.RIGHT);
            } else {
                label(c, "beat " + RIVALS[k - 1] + " to unlock", r.right - dp(8f),
                        r.centerY() + dp(4f), 9f, FAINT, Paint.Align.RIGHT);
            }
        }
        if (!goStarted || phase == Phase.RESULT) {
            label(c, "tap a name to take them on", (x0 + x1) * 0.5f,
                    y0 + rowH * RIVALS.length + dp(2f), 8.5f, FAINT, Paint.Align.CENTER);
        }
    }

    /** Ten pulls as ten bars, with the fade drawn across them. */
    private void drawTenBoard(Canvas c, float w, float h) {
        float x0 = w * 0.63f;
        float x1 = w * 0.965f;
        float y0 = h * 0.24f;
        float y1 = h * 0.44f;
        hudPanel(c, x0 - dp(8f), y0 - dp(24f), x1 + dp(8f), y1 + dp(26f), dp(10f), 0xCC120D1C);
        label(c, "TEN PULLS", (x0 + x1) * 0.5f, y0 - dp(8f), 9.5f, 0xFFF5C518, Paint.Align.CENTER);
        float span = (x1 - x0) / TEN_PULLS;
        float ref = Math.max(1f, Math.max(bell, tenMax()));
        for (int i = 0; i < TEN_PULLS; i++) {
            float bx = x0 + i * span;
            float bw = span * 0.68f;
            float bh = Math.max(0f, Math.min(1f, tenShown[i] / ref)) * (y1 - y0);
            paint.setColor(i == tenCount && phase != Phase.RESULT ? 0x44F5C518 : 0xFF241A38);
            c.drawRect(bx, y0, bx + bw, y1, paint);
            if (bh > 0.5f) {
                int col = tenPull[i] >= bell ? 0xFFF5C518 : tenPull[i] >= bell * 0.8f
                        ? 0xFF35D0BA : 0xFF6F8CFF;
                paint.setColor(col);
                c.drawRect(bx, y1 - bh, bx + bw, y1, paint);
                label(c, tenPull[i] + "", bx + bw * 0.5f, y1 - bh - dp(3f), 7.5f, DIM,
                        Paint.Align.CENTER);
            }
            label(c, (i + 1) + "", bx + bw * 0.5f, y1 + dp(11f), 7.5f,
                    i < tenCount ? DIM : FAINT, Paint.Align.CENTER);
        }
        float fade = tenFade();
        int drop = Math.round((1f - fade) * 100);
        String fadeText = tenCount < 4 ? "fatigue shows after four pulls"
                : drop <= 0 ? "HOLDING - no fade at all"
                : "FADE " + drop + "%  (last three against first three)";
        label(c, fadeText, (x0 + x1) * 0.5f, y1 + dp(22f), 9f,
                tenCount < 4 ? FAINT : drop > 25 ? BAD : drop > 10 ? WARN : ACCENT,
                Paint.Align.CENTER);
    }

    private float tenMax() {
        float m = 0f;
        for (int i = 0; i < TEN_PULLS; i++) {
            m = Math.max(m, tenPull[i]);
        }
        return m;
    }

    /** The barker's board: the number you have to hit, and the lives you have left. */
    private void drawCallBoard(Canvas c, float w, float h) {
        float cx = w * 0.795f;
        float y0 = h * 0.20f;
        float bw = w * 0.15f;
        hudPanel(c, cx - bw, y0, cx + bw, y0 + dp(128f), dp(12f), 0xFF120D1C);
        // Bulbs round the sign, chasing while a call is live.
        int n = 18;
        for (int i = 0; i < n; i++) {
            float f = i / (float) n;
            float bx;
            float by;
            if (f < 0.5f) {
                bx = cx - bw + 2 * bw * (f / 0.5f);
                by = y0;
            } else {
                bx = cx + bw - 2 * bw * ((f - 0.5f) / 0.5f);
                by = y0 + dp(128f);
            }
            boolean on = ((int) (sessionSeconds * 6) + i) % 3 != 0;
            paint.setColor(on ? 0xFFF5C518 : 0xFF3A2A48);
            c.drawCircle(bx, by, dp(3.5f), paint);
        }
        label(c, "THE BARKER CALLS", cx, y0 + dp(24f), 9f, FAINT, Paint.Align.CENTER);
        float since = (float) (sessionSeconds - callAt);
        float pop = since < 0.5f ? 1f + (0.5f - since) * 0.5f : 1f;
        bold(c, called + " W", cx, y0 + dp(72f), 34f * pop, 0xFFF5C518, Paint.Align.CENTER);
        label(c, "hit it within " + CALL_BAND + " W either way", cx, y0 + dp(92f), 9f, DIM,
                Paint.Align.CENTER);
        for (int i = 0; i < CALL_LIVES; i++) {
            float lx = cx - dp(24f) + i * dp(24f);
            float ly = y0 + dp(112f);
            boolean alive = i < callLives;
            if (alive) {
                Fx.glow(c, lx, ly, dp(16f), 0x66FF5A7A);
            }
            paint.setColor(alive ? 0xFFFF5A7A : 0xFF3A2A48);
            c.drawCircle(lx, ly, dp(7f), paint);
        }
        if (callStrokes > 0 && Math.abs(callMiss) > CALL_BAND && sessionSeconds < feedbackUntil) {
            // Which way you missed, on the sign itself.
            label(c, callMiss > 0 ? "LAST: " + callMiss + " W OVER" : "LAST: " + (-callMiss) + " W UNDER",
                    cx, y0 + dp(146f), 10f, BAD, Paint.Align.CENTER);
        }
    }

    /** The prize shelf for STRIKE: what you have won lights up and hops. */
    private void drawPrizes(Canvas c, float w, float h) {
        float shelfY = h * 0.44f;
        drawBooth(c, w, h, shelfY);
        label(c, "PRIZES", w * 0.7775f, shelfY + dp(24f), 9f, 0xFFF5C518, Paint.Align.CENTER);
        int best = (int) bests.get("megapull.prize", 0f);
        for (int k = 0; k < PRIZE_AT.length; k++) {
            float x = w * PRIZE_X[k];
            float size = dp(PRIZE_SIZE[k]);
            boolean bought = (owned & (1 << k)) != 0;
            boolean won = prizeTier > k || bought;
            prizeHit[k].set(x - size * 0.5f, shelfY - size - dp(10f), x + size * 0.5f, shelfY + dp(8f));
            float hop = 0f;
            double since = sessionSeconds - hopAt;
            if (hopTier == k + 1 && since >= 0 && since < 0.6) {
                hop = (float) Math.sin(Math.PI * since / 0.6) * dp(22f);
            }
            if (phase == Phase.RESULT && prizeTier == k + 1) {
                hop = (float) Math.abs(Math.sin(sessionSeconds * 5)) * dp(12f);
            }
            if (won) {
                Fx.glow(c, x, shelfY - size * 0.5f - hop, size * 0.9f, (PRIZE_COLOR[k] & 0x00FFFFFF) | 0x55000000);
            }
            // Contact shadow on the shelf, shrinking as the prize hops off it.
            float sh = size * 0.36f * (1f - Math.min(0.6f, hop / dp(40f)));
            paint.setColor(0x70000000);
            oval.set(x - sh, shelfY - dp(4f), x + sh, shelfY + dp(1f));
            c.drawOval(oval, paint);
            // 3.29: each plush (won or not) is baked once and blitted at its hop height.
            Layer pl = plushLayer[k * 2 + (won ? 1 : 0)];
            long pk = sceneKey();
            if (!pl.ready(pk)) {
                Canvas bc = pl.begin(x - size * 0.5f - dp(2f), shelfY - size * 1.35f - dp(2f),
                        x + size * 0.5f + dp(2f), shelfY + size * 0.1f + dp(2f));
                if (bc != null) {
                    drawPlush(bc, x, shelfY, size, PRIZE_COLOR[k], k, won ? 1f : 0.45f);
                    pl.end(pk);
                }
            }
            if (pl.bmp != null) {
                c.drawBitmap(pl.bmp, pl.x, pl.y - hop, blitPaint);
            } else {
                drawPlush(c, x, shelfY - hop, size, PRIZE_COLOR[k], k, won ? 1f : 0.45f);
            }
            if (best > k && !won) {
                // Won on an earlier go: a small star so the shelf shows your collection.
                paint.setColor(0xFFF5C518);
                c.drawCircle(x + size * 0.3f, shelfY - size - dp(4f), dp(3f), paint);
            }
            // The ticket price, and whether you can afford it right now.
            if (bought) {
                label(c, "YOURS", x, shelfY + dp(40f), 8.5f, PRIZE_COLOR[k], Paint.Align.CENTER);
            } else {
                boolean afford = tickets >= PRIZE_COST[k];
                if (afford) {
                    float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 5);
                    Fx.glow(c, x, shelfY - size * 0.5f, size * 0.85f,
                            ((int) (0x40 + 0x50 * pulse) << 24) | 0x00F5C518);
                }
                int ai = afford ? 1 : 0;
                if (costText[k][ai] == null) {
                    costText[k][ai] = PRIZE_COST[k] + " tkts" + (afford ? "  ·  TAP" : "");
                }
                label(c, costText[k][ai], x, shelfY + dp(40f),
                        8.5f, afford ? 0xFFF5C518 : FAINT, Paint.Align.CENTER);
            }
        }
    }

    /**
     * The prize booth: a velvet back drape, a striped awning with a scalloped edge and chasing
     * bulbs, the front of the two posts, and a thick shelf on brackets. The posts' lower half is
     * drawn with the scenery, behind the right-hand tent.
     */
    private void drawBooth(Canvas c, float w, float h, float shelfY) {
        // 3.29: the booth is baked except its chasing bulbs, which hang clear of the shelf and
        // brackets drawn after them, so they go on top of the bake unchanged.
        long k = sceneKey();
        float bx0 = w * 0.60f;
        float bx1 = w * 0.955f;
        float awnTop = h * 0.20f;
        float awnBot = h * 0.245f;
        if (!boothLayer.ready(k)) {
            Canvas bc = boothLayer.begin(bx0 - dp(26f), Math.min(awnTop - dp(6f), awnBot - dp(84f)),
                    bx1 + dp(26f), shelfY + dp(32f));
            if (bc != null) {
                drawBoothBody(bc, w, h, shelfY, false);
                boothLayer.end(k);
            }
        }
        if (boothLayer.bmp != null) {
            blit(c, boothLayer);
            drawBoothBulbs(c, bx0 - dp(14f), bx1 + dp(14f), awnBot, sessionSeconds);
        } else {
            drawBoothBody(c, w, h, shelfY, true);
        }
    }

    /** The awning's chasing bulbs, batched by colour, then the glows on every other one. */
    private void drawBoothBulbs(Canvas c, float bl, float br, float awnBot, double t) {
        int n = 14;
        float by = awnBot + dp(12f);
        for (int i = 0; i < n; i++) {
            float bx = bl + (br - bl) * (i + 0.5f) / n;
            boolean on = celebrate ? ((int) (t * 10) + i) % 2 == 0 : ((int) (t * 4) + i) % 3 != 0;
            dot(on ? 0 : 1, bx, by);
        }
        dots(c, 0, dp(3.2f), 0xFFFFE08A);
        dots(c, 1, dp(3.2f), 0xFF5A4038);
        for (int i = 0; i < n; i++) {
            float bx = bl + (br - bl) * (i + 0.5f) / n;
            boolean on = celebrate ? ((int) (t * 10) + i) % 2 == 0 : ((int) (t * 4) + i) % 3 != 0;
            if (on && (i & 1) == 0) {
                Fx.glow(c, bx, by, dp(14f), 0x66FFD070);
            }
        }
    }

    /** The prize booth: drape, folds, light, posts, then the awning and shelf. */
    private void drawBoothBody(Canvas c, float w, float h, float shelfY, boolean withBulbs) {
        float bx0 = w * 0.60f;
        float bx1 = w * 0.955f;
        float awnTop = h * 0.20f;
        float awnBot = h * 0.245f;
        double t = sessionSeconds;
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(boothShader);
        c.drawRect(bx0, awnBot, bx1, shelfY, shaderPaint);
        shaderPaint.setShader(null);
        // Folds in the drape.
        paint.setColor(0x10FFFFFF);
        for (float x = bx0 + dp(12f); x < bx1 - dp(12f); x += dp(34f)) {
            c.drawRect(x, awnBot, x + dp(12f), shelfY, paint);
        }
        // Light from the bulbs under the awning, falling on the drape.
        Fx.glow(c, bx0 + (bx1 - bx0) * 0.2f, awnBot + dp(8f), dp(90f), 0x30FFD890);
        Fx.glow(c, bx0 + (bx1 - bx0) * 0.5f, awnBot + dp(8f), dp(90f), 0x30FFD890);
        Fx.glow(c, bx0 + (bx1 - bx0) * 0.8f, awnBot + dp(8f), dp(90f), 0x30FFD890);
        drawPost(c, bx0 - dp(4f), bx0 + dp(6f), awnTop, shelfY + dp(11f));
        drawPost(c, bx1 - dp(6f), bx1 + dp(4f), awnTop, shelfY + dp(11f));
        drawAwning(c, w, h, shelfY, withBulbs);
    }

    /** The striped awning, its bulbs (when live), and the shelf on its brackets. */
    private void drawAwning(Canvas c, float w, float h, float shelfY, boolean withBulbs) {
        float bx0 = w * 0.60f;
        float bx1 = w * 0.955f;
        float awnTop = h * 0.20f;
        float awnBot = h * 0.245f;
        double t = sessionSeconds;
        // Awning: wider at the front edge than at the back, so it leans out toward you.
        int n = 14;
        float tl = bx0 + dp(4f);
        float tr = bx1 - dp(4f);
        float bl = bx0 - dp(14f);
        float br = bx1 + dp(14f);
        for (int i = 0; i < n; i++) {
            float f0 = i / (float) n;
            float f1 = (i + 1) / (float) n;
            float xa = tl + (tr - tl) * f0;
            float xb = tl + (tr - tl) * f1;
            float xc = bl + (br - bl) * f0;
            float xd = bl + (br - bl) * f1;
            paint.setColor((i & 1) == 0 ? RED : CREAM);
            tent.rewind();
            tent.moveTo(xa, awnTop);
            tent.lineTo(xb, awnTop);
            tent.lineTo(xd, awnBot);
            tent.lineTo(xc, awnBot);
            tent.close();
            c.drawPath(tent, paint);
            tent.rewind();
            tent.moveTo(xc, awnBot - dp(1f));
            tent.lineTo(xd, awnBot - dp(1f));
            tent.quadTo((xc + xd) * 0.5f, awnBot + dp(24f), xc, awnBot - dp(1f));
            tent.close();
            paint.setColor(shade((i & 1) == 0 ? RED : CREAM, 0.9f));
            c.drawPath(tent, paint);
        }
        outline.rewind();
        outline.moveTo(tl, awnTop);
        outline.lineTo(tr, awnTop);
        outline.lineTo(br, awnBot);
        outline.lineTo(bl, awnBot);
        outline.close();
        shaderPaint.setShader(awningShade);
        c.drawPath(outline, shaderPaint);
        shaderPaint.setShader(null);
        paint.setColor(GOLD);
        c.drawRoundRect(tl - dp(6f), awnTop - dp(5f), tr + dp(6f), awnTop + dp(2f), dp(3f), dp(3f), paint);
        paint.setColor(0xFFF0D070);
        c.drawRect(tl - dp(4f), awnTop - dp(5f), tr + dp(4f), awnTop - dp(3.5f), paint);
        if (withBulbs) {
            drawBoothBulbs(c, bl, br, awnBot, t);
        }
        // Shelf: a thick plank with a lit top edge, on a bracket at each post (the middle is
        // left clear for the PRIZES caption).
        paint.setColor(0xFF2A180E);
        for (int i = 0; i < 2; i++) {
            float x = i == 0 ? bx0 + dp(6f) : bx1 - dp(28f);
            tent.rewind();
            tent.moveTo(x, shelfY + dp(10f));
            tent.lineTo(x + dp(22f), shelfY + dp(10f));
            tent.lineTo(x + (i == 1 ? dp(22f) : 0f), shelfY + dp(28f));
            tent.close();
            c.drawPath(tent, paint);
        }
        shaderPaint.setShader(shelfShader);
        c.drawRect(bx0 - dp(8f), shelfY - dp(2f), bx1 + dp(8f), shelfY + dp(11f), shaderPaint);
        shaderPaint.setShader(null);
        paint.setColor(0xFFE0A870);
        c.drawRect(bx0 - dp(8f), shelfY - dp(2f), bx1 + dp(8f), shelfY - dp(0.5f), paint);
    }

    private static int shade(int color, float f) {
        int r = (int) (((color >> 16) & 0xFF) * f);
        int g = (int) (((color >> 8) & 0xFF) * f);
        int b = (int) ((color & 0xFF) * f);
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    private static int lighten(int color, float f) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        r += (int) ((255 - r) * f);
        g += (int) ((255 - g) * f);
        b += (int) ((255 - b) * f);
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** A plush toy standing on {@code foot}: kind 0 mini bear, 1 bunny, 2 teddy, 3 giant bear. */
    private void drawPlush(Canvas c, float x, float foot, float size, int body, int kind, float dim) {
        int col = shade(body, dim);
        int light = shade(lighten(body, 0.45f), dim);
        float bodyCy = foot - size * 0.30f;
        float bodyRx = size * 0.27f;
        float bodyRy = size * 0.30f;
        float headCy = foot - size * 0.70f;
        float hr = size * 0.23f;
        paint.setColor(col);
        if (kind == 1) {
            oval.set(x - hr * 0.8f, headCy - hr * 2.4f, x - hr * 0.25f, headCy - hr * 0.4f);
            c.drawOval(oval, paint);
            oval.set(x + hr * 0.25f, headCy - hr * 2.4f, x + hr * 0.8f, headCy - hr * 0.4f);
            c.drawOval(oval, paint);
        } else {
            c.drawCircle(x - hr * 0.78f, headCy - hr * 0.72f, hr * 0.4f, paint);
            c.drawCircle(x + hr * 0.78f, headCy - hr * 0.72f, hr * 0.4f, paint);
        }
        c.drawCircle(x - bodyRx * 0.6f, foot - size * 0.07f, size * 0.09f, paint);
        c.drawCircle(x + bodyRx * 0.6f, foot - size * 0.07f, size * 0.09f, paint);
        oval.set(x - bodyRx, bodyCy - bodyRy, x + bodyRx, bodyCy + bodyRy);
        c.drawOval(oval, paint);
        c.drawCircle(x - bodyRx * 0.95f, bodyCy - bodyRy * 0.25f, size * 0.08f, paint);
        c.drawCircle(x + bodyRx * 0.95f, bodyCy - bodyRy * 0.25f, size * 0.08f, paint);
        c.drawCircle(x, headCy, hr, paint);
        paint.setColor(light);
        oval.set(x - bodyRx * 0.55f, bodyCy - bodyRy * 0.5f, x + bodyRx * 0.55f, bodyCy + bodyRy * 0.75f);
        c.drawOval(oval, paint);
        c.drawCircle(x, headCy + hr * 0.35f, hr * 0.42f, paint);
        if (kind == 1) {
            oval.set(x - hr * 0.66f, headCy - hr * 2.1f, x - hr * 0.4f, headCy - hr * 0.7f);
            c.drawOval(oval, paint);
            oval.set(x + hr * 0.4f, headCy - hr * 2.1f, x + hr * 0.66f, headCy - hr * 0.7f);
            c.drawOval(oval, paint);
        } else {
            c.drawCircle(x - hr * 0.78f, headCy - hr * 0.72f, hr * 0.2f, paint);
            c.drawCircle(x + hr * 0.78f, headCy - hr * 0.72f, hr * 0.2f, paint);
        }
        paint.setColor(shade(0xFF1A1016, 1f));
        float eye = Math.max(dp(1.2f), hr * 0.12f);
        c.drawCircle(x - hr * 0.38f, headCy - hr * 0.12f, eye, paint);
        c.drawCircle(x + hr * 0.38f, headCy - hr * 0.12f, eye, paint);
        c.drawCircle(x, headCy + hr * 0.22f, hr * 0.13f, paint);
        if (kind == 3) {
            // The giant bear wears a red bow.
            paint.setColor(shade(0xFFE0304A, dim));
            float by = headCy + hr * 1.0f;
            tent.rewind();
            tent.moveTo(x, by);
            tent.lineTo(x - hr * 0.6f, by - hr * 0.3f);
            tent.lineTo(x - hr * 0.6f, by + hr * 0.3f);
            tent.close();
            tent.moveTo(x, by);
            tent.lineTo(x + hr * 0.6f, by - hr * 0.3f);
            tent.lineTo(x + hr * 0.6f, by + hr * 0.3f);
            tent.close();
            c.drawPath(tent, paint);
            c.drawCircle(x, by, hr * 0.14f, paint);
        }
    }

    /**
     * The strongman of the moment: singlet in their own colour, handlebar moustache, a
     * sledgehammer, and opinions about losing. Higher rungs are drawn bigger.
     */
    private void drawStrongman(Canvas c, float x, float feet, float padX, float padY) {
        c.save();
        float s = RIVAL_SCALE[Math.max(0, Math.min(RIVAL_SCALE.length - 1, rivalIdx))];
        c.scale(s, s, x, feet);
        drawStrongmanBody(c, x, feet, padX, padY);
        c.restore();
        bold(c, rivalName(), x, feet + dp(22f), 11f,
                RIVAL_SINGLET[Math.max(0, Math.min(RIVALS.length - 1, rivalIdx))],
                Paint.Align.CENTER);
        label(c, "rung " + (rivalIdx + 1) + " of " + RIVALS.length, x, feet + dp(35f), 8.5f, FAINT,
                Paint.Align.CENTER);
    }

    private void drawStrongmanBody(Canvas c, float x, float feet, float padX, float padY) {
        double t = sessionSeconds;
        int singlet = RIVAL_SINGLET[Math.max(0, Math.min(RIVALS.length - 1, rivalIdx))];
        boolean over = phase == Phase.ROUND_END || (phase == Phase.RESULT && mode == Mode.RIVAL);
        boolean heLost = over && (phase == Phase.RESULT ? youWins >= 2 : roundYours);
        boolean flex = over && !heLost;
        float bob = (float) Math.sin(t * 2.2) * dp(1.5f);
        float slump = heLost ? dp(8f) : 0f;
        float headShake = heLost ? (float) Math.sin(t * 14) * dp(3f) : 0f;
        float hip = feet - dp(50f);
        float shoulderY = feet - dp(112f) + bob + slump * 0.5f;
        int skin = 0xFFE0A47A;

        // Legs and boots.
        paint.setColor(0xFF2A2233);
        c.drawRect(x - dp(18f), hip, x - dp(4f), feet, paint);
        c.drawRect(x + dp(4f), hip, x + dp(18f), feet, paint);
        paint.setColor(0xFF120C16);
        c.drawRoundRect(x - dp(23f), feet - dp(8f), x - dp(2f), feet + dp(2f), dp(3f), dp(3f), paint);
        c.drawRoundRect(x + dp(2f), feet - dp(8f), x + dp(23f), feet + dp(2f), dp(3f), dp(3f), paint);
        // Torso.
        paint.setColor(skin);
        tent.rewind();
        tent.moveTo(x - dp(20f), hip);
        tent.lineTo(x + dp(20f), hip);
        tent.lineTo(x + dp(36f), shoulderY);
        tent.lineTo(x - dp(36f), shoulderY);
        tent.close();
        c.drawPath(tent, paint);
        paint.setColor(singlet);
        tent.rewind();
        tent.moveTo(x - dp(20f), hip);
        tent.lineTo(x + dp(20f), hip);
        tent.lineTo(x + dp(24f), shoulderY + dp(16f));
        tent.lineTo(x - dp(24f), shoulderY + dp(16f));
        tent.close();
        c.drawPath(tent, paint);
        paint.setColor(0xFFEDE3D0);
        c.drawRect(x - dp(21f), hip - dp(22f), x + dp(21f), hip - dp(15f), paint);
        c.drawRect(x - dp(22f), hip - dp(38f), x + dp(22f), hip - dp(31f), paint);
        paint.setColor(0xFF120C16);
        c.drawRect(x - dp(21f), hip - dp(6f), x + dp(21f), hip + dp(2f), paint);
        paint.setColor(0xFFF5C518);
        c.drawRect(x - dp(5f), hip - dp(6f), x + dp(5f), hip + dp(2f), paint);
        // Head.
        float hx = x + headShake;
        float hy = shoulderY - dp(22f) + slump;
        paint.setColor(skin);
        c.drawRect(x - dp(7f), shoulderY - dp(8f), x + dp(7f), shoulderY + dp(2f), paint);
        c.drawCircle(hx, hy, dp(17f), paint);
        paint.setColor(singlet); // headband in their own colour, so the rungs are told apart
        c.drawRect(hx - dp(16f), hy - dp(11f), hx + dp(16f), hy - dp(5f), paint);
        paint.setColor(0xFF120C16);
        c.drawCircle(hx - dp(6f), hy - dp(3f), dp(2f), paint);
        c.drawCircle(hx + dp(6f), hy - dp(3f), dp(2f), paint);
        oval.set(hx - dp(13f), hy + dp(4f), hx - dp(1f), hy + dp(9f));
        c.drawOval(oval, paint);
        oval.set(hx + dp(1f), hy + dp(4f), hx + dp(13f), hy + dp(9f));
        c.drawOval(oval, paint);
        c.drawCircle(hx - dp(14f), hy + dp(3f), dp(2.5f), paint);
        c.drawCircle(hx + dp(14f), hy + dp(3f), dp(2.5f), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(11f));
        paint.setColor(skin);
        float slx = x - dp(30f);
        float srx = x + dp(30f);
        float sy = shoulderY + dp(6f);
        if (flex) {
            // Both arms up, biceps out; the hammer leans against his leg.
            float pump = (float) Math.abs(Math.sin(t * 4)) * dp(6f);
            c.drawLine(slx, sy, slx - dp(22f), sy - dp(18f), paint);
            c.drawLine(slx - dp(22f), sy - dp(18f), slx - dp(10f), sy - dp(46f) - pump, paint);
            c.drawLine(srx, sy, srx + dp(22f), sy - dp(18f), paint);
            c.drawLine(srx + dp(22f), sy - dp(18f), srx + dp(10f), sy - dp(46f) - pump, paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(slx - dp(18f), sy - dp(24f), dp(8f), paint);
            c.drawCircle(srx + dp(18f), sy - dp(24f), dp(8f), paint);
            drawHammer(c, x + dp(50f), feet - dp(92f), 80f);
            return;
        }
        // Hammer angle: resting, wound up overhead, slammed onto the pad.
        float rest = (float) Math.toRadians(60) + (float) Math.sin(t * 2.2) * 0.04f;
        float overhead = (float) Math.toRadians(-120);
        float slam = (float) Math.atan2(padY - sy, padX - x);
        float theta = rest;
        if (phase == Phase.RIVAL_TURN) {
            float tt = (float) (sessionSeconds - rivalTurnAt) - 0.8f;
            if (tt >= 0 && tt < 0.9f) {
                float p = tt / 0.9f;
                theta = rest + (overhead - rest) * (p * p * (3 - 2 * p));
            } else if (tt >= 0.9f && tt < 1.08f) {
                theta = overhead + (slam - overhead) * ((tt - 0.9f) / 0.18f);
            } else if (tt >= 1.08f) {
                theta = slam;
            }
        }
        float gx = x + (float) Math.cos(theta) * dp(30f);
        float gy = sy + (float) Math.sin(theta) * dp(30f);
        c.drawLine(slx, sy, gx, gy, paint);
        c.drawLine(srx, sy, gx, gy, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(gx, gy, dp(6.5f), paint);
        drawHammer(c, gx, gy, (float) Math.toDegrees(theta));
    }

    private void drawHammer(Canvas c, float gx, float gy, float degrees) {
        c.save();
        c.rotate(degrees, gx, gy);
        paint.setColor(0xFF8A5A33);
        c.drawRect(gx - dp(8f), gy - dp(2.5f), gx + dp(100f), gy + dp(2.5f), paint);
        paint.setColor(0xFF9AA3B2);
        c.drawRoundRect(gx + dp(88f), gy - dp(17f), gx + dp(110f), gy + dp(17f), dp(3f), dp(3f), paint);
        paint.setColor(0xFF6A7382);
        c.drawRect(gx + dp(88f), gy - dp(17f), gx + dp(92f), gy + dp(17f), paint);
        c.restore();
    }

    /* ---------------- the striker ---------------- */

    /**
     * Smoothed speed of a puck in tower-heights per second. A jump bigger than the easing could
     * make in one frame is a reset to the foot (a new go), not motion, so it leaves no trail.
     */
    private static float trailVelocity(float now, float prev, float vel, float dt) {
        if (dt <= 0f) {
            return vel;
        }
        float step = now - prev;
        float v = Math.abs(step) > 0.25f ? 0f : Math.max(-5f, Math.min(5f, step / dt));
        return vel + (v - vel) * Math.min(1f, 12f * dt);
    }

    /**
     * The tower: a pool of light on the ground, a plinth with the strike pad, brass rails for the
     * bulbs, a tapered painted column lit from the left, the puck's track and a gold crossbar.
     */
    private void drawTowerBody(Canvas c, float cx, float top, float base) {
        float foot = base + dp(18f);
        c.save();
        c.scale(1f, 0.22f, cx, foot);
        Fx.glow(c, cx, foot, dp(170f), celebrate ? 0x70FFD070 : 0x40FFB070);
        c.restore();
        // 3.29: the tower never changes, only the glow at its foot: baked once.
        long k = sceneKey();
        if (!towerLayer.ready(k)) {
            Canvas bc = towerLayer.begin(cx - dp(96f), top - dp(20f), cx + dp(96f), foot + dp(12f));
            if (bc != null) {
                drawTowerStatic(bc, cx, top, base);
                towerLayer.end(k);
            }
        }
        if (towerLayer.bmp != null) {
            blit(c, towerLayer);
        } else {
            drawTowerStatic(c, cx, top, base);
        }
    }

    /** Shadow, brass rails, the column with its chevrons, the track, plinth, pad and crossbar. */
    private void drawTowerStatic(Canvas c, float cx, float top, float base) {
        float foot = base + dp(18f);
        paint.setColor(0x88000000);
        oval.set(cx - dp(92f), foot - dp(7f), cx + dp(92f), foot + dp(8f));
        c.drawOval(oval, paint);
        // Brass rails up both sides; the bulbs are mounted on them.
        paint.setColor(0xFF6A4E22);
        c.drawRect(cx - dp(24.5f), top + dp(2f), cx - dp(19.5f), base, paint);
        c.drawRect(cx + dp(19.5f), top + dp(2f), cx + dp(24.5f), base, paint);
        paint.setColor(0xFFD8B060);
        c.drawRect(cx - dp(24.5f), top + dp(2f), cx - dp(23f), base, paint);
        c.drawRect(cx + dp(19.5f), top + dp(2f), cx + dp(21f), base, paint);
        for (int i = 1; i < 6; i++) {
            float y = top + (base - top) * i / 6f;
            paint.setColor(0xFF4A3418);
            c.drawRect(cx - dp(24f), y - dp(1.5f), cx - dp(13f), y + dp(1.5f), paint);
            c.drawRect(cx + dp(13f), y - dp(1.5f), cx + dp(24f), y + dp(1.5f), paint);
        }
        // Column.
        tent.rewind();
        tent.moveTo(cx - dp(13f), top);
        tent.lineTo(cx + dp(13f), top);
        tent.lineTo(cx + dp(18f), base);
        tent.lineTo(cx - dp(18f), base);
        tent.close();
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(towerShader);
        c.drawPath(tent, shaderPaint);
        shaderPaint.setShader(null);
        // Painted chevrons up the face, faint, so the column reads as a made thing.
        paint.setColor(0x18FFFFFF);
        for (int i = 0; i < 12; i++) {
            float y = top + dp(24f) + (base - top - dp(40f)) * i / 12f;
            tent.rewind();
            tent.moveTo(cx - dp(12f), y + dp(8f));
            tent.lineTo(cx, y);
            tent.lineTo(cx + dp(12f), y + dp(8f));
            tent.lineTo(cx + dp(12f), y + dp(12f));
            tent.lineTo(cx, y + dp(4f));
            tent.lineTo(cx - dp(12f), y + dp(12f));
            tent.close();
            c.drawPath(tent, paint);
        }
        // The track the puck rides in.
        paint.setColor(0xFF0E0918);
        c.drawRect(cx - dp(5f), top + dp(4f), cx + dp(5f), base, paint);
        paint.setColor(0x90C8C0E0);
        c.drawRect(cx - dp(6f), top + dp(4f), cx - dp(4.5f), base, paint);
        c.drawRect(cx + dp(4.5f), top + dp(4f), cx + dp(6f), base, paint);
        // Plinth.
        tent.rewind();
        tent.moveTo(cx - dp(60f), base);
        tent.lineTo(cx + dp(60f), base);
        tent.lineTo(cx + dp(70f), foot);
        tent.lineTo(cx - dp(70f), foot);
        tent.close();
        shaderPaint.setShader(plinthShader);
        c.drawPath(tent, shaderPaint);
        shaderPaint.setShader(null);
        paint.setColor(0xFFA888D8);
        c.drawRect(cx - dp(60f), base, cx + dp(60f), base + dp(1.5f), paint);
        paint.setColor(0x50000000);
        for (int i = -1; i <= 1; i++) {
            c.drawRect(cx + i * dp(32f) - dp(0.5f), base + dp(2f), cx + i * dp(32f) + dp(0.5f), foot, paint);
        }
        // The strike pad the hammer lands on.
        paint.setColor(0xFF2A1E22);
        c.drawRoundRect(cx - dp(60f), base - dp(8f), cx - dp(30f), base + dp(1f), dp(3f), dp(3f), paint);
        paint.setColor(0xFFC62F3A);
        c.drawRoundRect(cx - dp(59f), base - dp(9f), cx - dp(31f), base - dp(5f), dp(2f), dp(2f), paint);
        // Gold crossbar the bell sits on, with lit finials.
        Fx.glow(c, cx - dp(28f), top, dp(14f), 0x66F5C518);
        Fx.glow(c, cx + dp(28f), top, dp(14f), 0x66F5C518);
        paint.setColor(GOLD);
        c.drawRoundRect(cx - dp(28f), top - dp(4f), cx + dp(28f), top + dp(5f), dp(3f), dp(3f), paint);
        paint.setColor(0xFFF0D070);
        c.drawRect(cx - dp(26f), top - dp(4f), cx + dp(26f), top - dp(2.5f), paint);
        c.drawCircle(cx - dp(28f), top, dp(4.5f), paint);
        c.drawCircle(cx + dp(28f), top, dp(4.5f), paint);
    }

    /** A brass bell on the crossbar: it rings with a flash and two shock rings, and swings. */
    private void drawBell(Canvas c, float cx, float top) {
        float lipY = top - dp(6f);
        float mid = lipY - dp(11f);
        double since = sessionSeconds - bellFlashAt;
        boolean flashing = since >= 0 && since < 0.9;
        Fx.glow(c, cx, mid, dp(44f), rang ? 0x99F5C518 : 0x33F5C518);
        if (flashing) {
            float p = (float) (since / 0.9);
            Fx.glow(c, cx, mid, dp(120f), ((int) (0xE0 * (1 - p)) << 24) | 0xFFF2B0);
            paint.setStyle(Paint.Style.STROKE);
            for (int k = 0; k < 2; k++) {
                float pk = p * 1.3f - k * 0.3f;
                if (pk > 0f && pk < 1f) {
                    paint.setStrokeWidth(dp(1f) + dp(4f) * (1f - pk));
                    paint.setColor(((int) (0xD0 * (1f - pk)) << 24) | 0xFFE28A);
                    c.drawCircle(cx, mid, dp(22f) + pk * dp(150f), paint);
                }
            }
            paint.setStyle(Paint.Style.FILL);
        }
        float swing = flashing ? (float) (Math.sin(since * 30) * 14 * (1 - since / 0.9))
                : rang ? (float) Math.sin(sessionSeconds * 6) * 2f : 0f;
        c.save();
        c.translate(cx, lipY);
        c.rotate(swing, 0, -dp(22f));
        shaderPaint.setColor(0xFFFFFFFF);
        shaderPaint.setShader(bellShader);
        c.drawPath(bellPath, shaderPaint);
        shaderPaint.setShader(null);
        if (rang) {
            int a = flashing ? (int) (0x30 + 0x90 * (1 - since / 0.9)) : 0x30;
            paint.setColor((a << 24) | 0xFFF2C0);
            c.drawPath(bellPath, paint);
        }
        paint.setColor(0xFF8A6208);
        c.drawRect(-dp(19f), dp(0.5f), dp(19f), dp(2.5f), paint);
        paint.setColor(0xFFB8890B);
        c.drawCircle(0, -dp(23f), dp(3.5f), paint);
        paint.setColor(0xFF4A3004);
        c.drawCircle(0, dp(3.5f), dp(3f), paint);
        c.restore();
    }

    /**
     * A puck with a lit top and a shadowed underside, and a trail of fading ghosts behind it whose
     * length follows its speed - so a big pull visibly flies up the tower.
     */
    private void drawPuck(Canvas c, float cx, float py, float vel, float span, float half,
                          int body, int light, int glow) {
        float len = Math.min(dp(170f), Math.abs(vel) * span * 0.1f);
        if (len > dp(6f)) {
            float dir = vel > 0 ? 1f : -1f;   // rising leaves the trail below it
            paint.setColor(0x40FFE0E8);
            c.drawRect(cx - dp(2.5f), Math.min(py, py + dir * len), cx + dp(2.5f), Math.max(py, py + dir * len),
                    paint);
            for (int g = 6; g >= 1; g--) {
                float f = g / 6f;
                float yy = py + dir * len * f;
                int a = (int) (0x70 * (1f - f)) + 0x10;
                paint.setColor((a << 24) | (body & 0x00FFFFFF));
                float hw = half * (1f - 0.35f * f);
                c.drawRoundRect(cx - hw, yy - dp(6f), cx + hw, yy + dp(6f), dp(5f), dp(5f), paint);
            }
        }
        Fx.glow(c, cx, py, dp(30f), glow);
        paint.setColor(shade(body, 0.5f));
        c.drawRoundRect(cx - half, py - dp(6.5f), cx + half, py + dp(8f), dp(5f), dp(5f), paint);
        paint.setColor(body);
        c.drawRoundRect(cx - half, py - dp(7f), cx + half, py + dp(5f), dp(5f), dp(5f), paint);
        paint.setColor(light);
        c.drawRoundRect(cx - half + dp(3f), py - dp(6f), cx + half - dp(3f), py - dp(1.5f), dp(3f), dp(3f), paint);
        paint.setColor(0xCCFFFFFF);
        c.drawRoundRect(cx - half * 0.6f, py - dp(5.5f), cx - half * 0.2f, py - dp(3.5f), dp(1f), dp(1f), paint);
    }

    /* ---------------- frame ---------------- */

    private float crowdTarget() {
        switch (phase) {
            case RIVAL_TURN:
                return 0.35f;
            case ROUND_END:
                return roundYours ? 1f : 0.2f;
            case RESULT:
                return success ? 1f : 0.15f;
            default:
                break;
        }
        if (mode == Mode.STEADY) {
            return streak / (float) STEADY_TARGET;
        }
        if (mode == Mode.CALL) {
            return Math.min(1f, callsHit / 5f);
        }
        if (mode == Mode.TEN) {
            float pace = tenCount == 0 ? 0f
                    : (tenScore / (float) tenCount) / Math.max(20f, bell);
            return Math.max(0f, Math.min(1f, (tenCount / (float) TEN_PULLS) * 0.5f + pace * 0.5f));
        }
        float goal = mode == Mode.RIVAL ? Math.max(1, rivalMark) : Math.max(1, bell);
        // Starts filling at half the goal, packed at the goal.
        return Math.max(0f, Math.min(1f, (peak / goal - 0.5f) / 0.5f));
    }

    private void stepPhases() {
        if (phase == Phase.RIVAL_TURN) {
            double tt = sessionSeconds - rivalTurnAt;
            if (!rivalSlammed && tt >= 1.88) {
                rivalSlammed = true;
                rivalPuckTarget = Math.min(1f, rivalMark / scaleMax);
                shake.kick(dp(12f));
                fx.burst(getWidth() * 0.5f - dp(45f), getHeight() * 0.86f, 30, dp(200f), 0.6f, dp(3.5f),
                        0xFF6F8CFF, true);
            }
            if (tt >= 3.8) {
                phase = Phase.READY;
                say("YOUR TURN - beat " + rivalMark + " W in " + RIVAL_STROKES + " strokes", TEXT);
            }
        } else if (phase == Phase.ROUND_END && sessionSeconds - roundEndAt > 3.0) {
            if (youWins >= 2 || rivalWins >= 2) {
                phase = Phase.RESULT;
                resultAt = sessionSeconds;
                success = youWins >= 2;
                if (success) {
                    bests.putFloat("megapull.wins", bests.get("megapull.wins", 0f) + 1f);
                    awardTickets(40 + rivalIdx * 20, getWidth() * 0.5f, getHeight() * 0.45f);
                    launchFireworks(4.0);
                    // Beat the top rung you have and the next strongman comes out of the tent.
                    if (rivalIdx + 1 >= rungUnlocked && rungUnlocked < RIVALS.length) {
                        rungUnlocked++;
                        bests.putFloat("megapull.rung", rungUnlocked);
                        say("UNLOCKED  " + RIVALS[rungUnlocked - 1] + " steps up next",
                                RIVAL_SINGLET[rungUnlocked - 1]);
                    }
                }
            } else {
                rivalRound++;
                startRivalTurn();
            }
        } else if (phase == Phase.RESULT && sessionSeconds - resultAt > REARM_SECONDS) {
            resetGo();
        }
    }

    /* ---------------- 3.29 perf: baked layers and batched dots ---------------- */

    /*
     * The tablet's GPU, not render(), was the wall: every concave path (tents, awning, chevrons,
     * the far skyline) went through a software mask every frame, and the crowd alone was ~600
     * draws. Everything that does not move is now drawn once into a bitmap and blitted; the parts
     * that blink or move are drawn live on top, in their original order. Round lights of one colour
     * and size go out as one drawPoints call, which the GPU batches into a single circle draw.
     */

    /** Bitmaps wider or taller than this are not baked: old mobile GPUs cap textures at 2048. */
    private static final int BAKE_MAX = 2048;

    /** One bitmap-backed layer: its canvas, and where it sits in scene coordinates. */
    private static final class Layer {
        Bitmap bmp;
        Canvas canvas;
        int x;
        int y;
        long key = Long.MIN_VALUE;

        /** Sizes the layer to cover l..r, t..b, cleared; null when it cannot be baked. */
        Canvas begin(float l, float t, float r, float b) {
            int x0 = (int) Math.floor(l);
            int y0 = (int) Math.floor(t);
            int bw = (int) Math.ceil(r) - x0;
            int bh = (int) Math.ceil(b) - y0;
            if (bw <= 0 || bh <= 0 || bw > BAKE_MAX || bh > BAKE_MAX) {
                bmp = null;
                canvas = null;
                key = Long.MIN_VALUE;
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

        void end(long k) {
            canvas.restore();
            bmp.prepareToDraw();
            key = k;
        }

        boolean ready(long k) {
            return bmp != null && key == k;
        }

        void drop() {
            bmp = null;
            canvas = null;
            key = Long.MIN_VALUE;
        }
    }

    /** Draws baked layers: filtered, because the shake moves them by fractions of a pixel. */
    private final Paint blitPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Layer farLayer = new Layer();
    private final Layer rideLayer = new Layer();
    private final Layer[] tentLayer = {new Layer(), new Layer()};
    private final Layer wireLayer = new Layer();
    private final Layer boardLayer = new Layer();
    private final Layer towerLayer = new Layer();
    private final Layer boothLayer = new Layer();
    private final Layer[] plushLayer = {new Layer(), new Layer(), new Layer(), new Layer(),
            new Layer(), new Layer(), new Layer(), new Layer()};
    private final RectF farBounds = new RectF();
    // Labels rebuilt only when their number changes, so a steady frame allocates no strings.
    private final String[] scaleText = new String[11];
    private float scaleTextFor = Float.NaN;
    private String bellText = "";
    private int bellTextKey = Integer.MIN_VALUE;
    private String recordText = "";
    private int recordTextKey = Integer.MIN_VALUE;
    private final String[][] costText = new String[4][2];
    private String ticketText = "";
    private int ticketTextKey = Integer.MIN_VALUE;
    private String ticketCap = "";
    private int ticketCapKey = Integer.MIN_VALUE;
    private final Path beamPath = new Path();

    private static long key(long k, float v) {
        return k * 1000003L ^ Float.floatToIntBits(v);
    }

    private static long key(long k, int v) {
        return k * 1000003L ^ v;
    }

    /** The scene's size as a layer key: every layer here is laid out from the view size. */
    private long sceneKey() {
        return key(key(17L, sceneW), sceneH);
    }

    private void blit(Canvas c, Layer l) {
        c.drawBitmap(l.bmp, l.x, l.y, blitPaint);
    }

    // Dot buckets: x, y pairs, one bucket per colour and size, flushed as one drawPoints.
    private static final int DOT_BUCKETS = 16;
    private final float[][] dotPts = new float[DOT_BUCKETS][128];
    private final int[] dotN = new int[DOT_BUCKETS];

    private void dot(int k, float x, float y) {
        int n = dotN[k];
        if (n + 2 <= dotPts[k].length) {
            dotPts[k][n] = x;
            dotPts[k][n + 1] = y;
            dotN[k] = n + 2;
        }
    }

    /** Every dot in bucket {@code k} as a filled circle of {@code radius}, in one draw; empties it. */
    private void dots(Canvas c, int k, float radius, int color) {
        if (dotN[k] == 0) {
            return;
        }
        Paint.Cap cap = paint.getStrokeCap();
        float sw = paint.getStrokeWidth();
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(radius * 2f);
        paint.setColor(color);
        c.drawPoints(dotPts[k], 0, dotN[k], paint);
        paint.setStrokeCap(cap);
        paint.setStrokeWidth(sw);
        dotN[k] = 0;
    }

    /** Lets the baked layers go with the screen; they are rebuilt on the next visit. */
    private void dropLayers() {
        farLayer.drop();
        rideLayer.drop();
        tentLayer[0].drop();
        tentLayer[1].drop();
        wireLayer.drop();
        boardLayer.drop();
        towerLayer.drop();
        boothLayer.drop();
        for (Layer l : plushLayer) {
            l.drop();
        }
        crowdAtlas.drop();
    }

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        stepPhases();
        shake.step(dt);
        fx.step(dt, dp(400f));
        stepFireworks(dt, w, h);
        stepTickets();
        jarX = w * 0.075f;
        jarY = h * 0.115f;
        for (int i = 0; i < 7; i++) {
            weekShown[i] += (week[i] - weekShown[i]) * Math.min(1f, 2.5f * dt);
        }
        for (int i = 0; i < TEN_PULLS; i++) {
            tenShown[i] += (tenPull[i] - tenShown[i]) * Math.min(1f, 6f * dt);
        }
        if (mode != Mode.STRIKE && mode != Mode.RIVAL
                && (phase == Phase.READY || phase == Phase.PULLING)) {
            // Live: the puck rides this stroke's drive, holds on the judged figure, then drops.
            puckTarget = sessionSeconds < puckHoldUntil ? Math.min(1f, lastStrokeW / scaleMax)
                    : Math.min(1f, windowPeak / scaleMax);
        }
        puck += (puckTarget - puck) * Math.min(1f, 5f * dt);
        rivalPuck += (rivalPuckTarget - rivalPuck) * Math.min(1f, 4f * dt);
        // Drawing only: how fast each puck is moving, for its motion trail.
        puckVel = trailVelocity(puck, puckPrev, puckVel, dt);
        puckPrev = puck;
        rivalPuckVel = trailVelocity(rivalPuck, rivalPuckPrev, rivalPuckVel, dt);
        rivalPuckPrev = rivalPuck;
        crowd += (crowdTarget() - crowd) * Math.min(1f, 1.5f * dt);
        celebrate = rang || (phase == Phase.RESULT && success) || (phase == Phase.ROUND_END && roundYours);

        c.save();
        c.translate(shake.dx, shake.dy);
        ensureScene(w, h);
        shaderPaint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        shaderPaint.setShader(skyShader);
        c.drawRect(-dp(30f), -dp(30f), w + dp(30f), h + dp(30f), shaderPaint);
        shaderPaint.setShader(null);
        drawFairground(c, w, h, dt);
        drawWeekBoard(c, w, h);
        if (mode == Mode.STRIKE) {
            drawPrizes(c, w, h);
        } else if (mode == Mode.RIVAL) {
            drawLadder(c, w, h);
        } else if (mode == Mode.CALL) {
            drawCallBoard(c, w, h);
        } else if (mode == Mode.TEN) {
            drawTenBoard(c, w, h);
        }

        // Tower.
        float cx = w * 0.5f;
        float top = h * 0.12f;
        float base = h * 0.86f;
        drawTowerBody(c, cx, top, base);
        // Bulbs up both edges of the tower: lit behind the puck, chasing once the bell rings.
        // 3.29: batched by colour - four dot draws instead of 48 circles. The glows follow; no
        // glow reaches a neighbouring bulb, so drawing them after every bulb changes nothing.
        int bulbs = 24;
        for (int i = 0; i < bulbs; i++) {
            float f = (i + 0.5f) / bulbs;
            float y = base - (base - top) * f;
            boolean lit = celebrate ? ((int) (sessionSeconds * 12) - i) % 4 == 0 || f <= puck : f <= puck;
            int b = !lit ? 3 : f > 0.85f ? 0 : f > 0.6f ? 1 : 2;
            dot(b, cx - dp(22f), y);
            dot(b, cx + dp(22f), y);
        }
        dots(c, 0, dp(4f), 0xFFFF5A5A);
        dots(c, 1, dp(4f), 0xFFF5C518);
        dots(c, 2, dp(4f), 0xFF6BFFB8);
        dots(c, 3, dp(4f), 0xFF2A2140);
        for (int i = 0; i < bulbs; i++) {
            float f = (i + 0.5f) / bulbs;
            float y = base - (base - top) * f;
            boolean lit = celebrate ? ((int) (sessionSeconds * 12) - i) % 4 == 0 || f <= puck : f <= puck;
            if (lit) {
                int col = f > 0.85f ? 0xFFFF5A5A : f > 0.6f ? 0xFFF5C518 : 0xFF6BFFB8;
                Fx.glow(c, cx - dp(22f), y, dp(12f), (col & 0x00FFFFFF) | 0x66000000);
                Fx.glow(c, cx + dp(22f), y, dp(12f), (col & 0x00FFFFFF) | 0x66000000);
            }
        }
        // Scale marks with watts.
        if (scaleMax != scaleTextFor) {
            scaleTextFor = scaleMax;
            for (int i = 0; i <= 10; i++) {
                scaleText[i] = Math.round(scaleMax * (i / 10f)) + "";
            }
        }
        paint.setColor(0x66FFFFFF);
        for (int i = 0; i <= 10; i++) {
            float f = i / 10f;
            float y = base - (base - top) * f;
            c.drawRect(cx + dp(16f), y - dp(1f), cx + dp(28f), y + dp(1f), paint);
        }
        for (int i = 0; i <= 10; i++) {
            float f = i / 10f;
            float y = base - (base - top) * f;
            label(c, scaleText[i], cx + dp(34f), y + dp(4f), 8.5f, FAINT, Paint.Align.LEFT);
        }
        float bellY = base - (base - top) * Math.min(1f, bell / scaleMax);
        if (mode == Mode.STRIKE || mode == Mode.RIVAL || mode == Mode.TEN) {
            // Prize heights on the left of the tower (the teddy is the bell itself).
            if (mode == Mode.STRIKE) {
                for (int k = 0; k < PRIZE_AT.length; k++) {
                    if (k == 2) {
                        continue;
                    }
                    float y = base - (base - top) * Math.min(1f, PRIZE_AT[k] * bell / scaleMax);
                    paint.setColor(prizeTier > k ? PRIZE_COLOR[k] : shade(PRIZE_COLOR[k], 0.55f));
                    c.drawRect(cx - dp(40f), y - dp(1.5f), cx - dp(16f), y + dp(1.5f), paint);
                    label(c, PRIZE_NAME[k], cx - dp(44f), y + dp(4f), 8.5f,
                            prizeTier > k ? PRIZE_COLOR[k] : FAINT, Paint.Align.RIGHT);
                }
            }
            // Bell line.
            paint.setColor(rang ? 0xFFF5C518 : 0xFFF0B132);
            c.drawRect(cx - dp(40f), bellY - dp(2f), cx + dp(40f), bellY + dp(2f), paint);
            int bk = bell * 2 + (mode == Mode.STRIKE ? 1 : 0);
            if (bk != bellTextKey) {
                bellTextKey = bk;
                bellText = "BELL  " + bell + " W" + (mode == Mode.STRIKE ? "  =  TEDDY" : "");
            }
            label(c, bellText, cx - dp(44f), bellY + dp(4f), 9f, TEXT, Paint.Align.RIGHT);
            // Record line: the best ever pull, so every go is measured against it.
            if (recordAtStart > 0) {
                float recY = base - (base - top) * Math.min(1f, recordAtStart / scaleMax);
                paint.setColor(0xFF35D0BA);
                for (float dx = cx - dp(70f); dx < cx + dp(70f); dx += dp(12f)) {
                    c.drawRect(dx, recY - dp(1.5f), dx + dp(7f), recY + dp(1.5f), paint);
                }
                int rk = Math.round(recordAtStart);
                if (rk != recordTextKey) {
                    recordTextKey = rk;
                    recordText = "RECORD  " + rk + " W";
                }
                label(c, recordText, cx + dp(74f), recY + dp(4f), 9f, 0xFF35D0BA, Paint.Align.LEFT);
            }
        } else if (mode == Mode.STEADY && mark > 0) {
            // The mark band: land inside it five times running.
            drawBand(c, cx, top, base, mark, steadyBand(), 0xFF35D0BA,
                    "MARK  " + mark + " W  ±" + Math.round(steadyBand()));
        } else if (mode == Mode.CALL && called > 0) {
            // The called band: five watts either side, and it is narrow on purpose.
            drawBand(c, cx, top, base, called, CALL_BAND, 0xFFF5C518,
                    "CALLED  " + called + " W  ±" + CALL_BAND);
        }
        // Bruno's mark and puck.
        if (mode == Mode.RIVAL && rivalSlammed) {
            float ry = base - (base - top) * rivalPuck;
            paint.setColor(0xFF6F8CFF);
            for (float dx = cx - dp(70f); dx < cx + dp(70f); dx += dp(12f)) {
                c.drawRect(dx, ry - dp(1.5f), dx + dp(7f), ry + dp(1.5f), paint);
            }
            float ly = ry + dp(4f);
            if (Math.abs(ry - bellY) < dp(14f)) {
                ly += dp(14f);
            }
            label(c, rivalName() + "  " + rivalMark + " W", cx - dp(76f), ly, 9.5f, 0xFF8FA6FF, Paint.Align.RIGHT);
            drawPuck(c, cx, ry, rivalPuckVel, base - top, dp(18f), 0xFF6F8CFF, 0xFFB4C4FF, 0x556F8CFF);
        }
        // The bell flashes the moment the puck you can see reaches it.
        if (!rang) {
            bellFlashed = false;
        } else if (!bellFlashed && puck >= Math.min(1f, bell / scaleMax) - 0.015f) {
            bellFlashed = true;
            bellFlashAt = sessionSeconds;
            fx.burst(cx, top - dp(16f), 24, dp(220f), 0.7f, dp(3f), 0xFFFFFFFF, true);
        }
        double flashSince = sessionSeconds - bellFlashAt;
        if (flashSince >= 0 && flashSince < 0.6 && (mode == Mode.STRIKE || mode == Mode.RIVAL)) {
            int a = (int) (0xC0 * (1 - flashSince / 0.6));
            Fx.glow(c, cx, bellY, dp(70f), (a << 24) | 0xFFE28A);
        }
        drawBell(c, cx, top);
        if (mode == Mode.RIVAL) {
            paint.setColor(0x70000000);
            oval.set(cx - dp(195f), base + dp(10f), cx - dp(105f), base + dp(22f));
            c.drawOval(oval, paint);
            drawStrongman(c, cx - dp(150f), base + dp(16f), cx - dp(45f), base);
        }
        // Puck.
        float py = base - (base - top) * puck;
        drawPuck(c, cx, py, puckVel, base - top, dp(20f), 0xFFFF3B5C, 0xFFFF92A6, 0x66FF3B5C);
        fx.draw(c);
        c.restore();

        // Outside the shake, because the roll they fly into is drawn outside it too - inside, a
        // ticket would land a few pixels off the roll on exactly the frames that shake hardest.
        drawFlyingTickets(c);
        drawTicketRoll(c, w, h);
        drawHud(c, w, h);
    }

    private void drawHud(Canvas c, float w, float h) {
        String big;
        String cap;
        int col;
        float hx = w * 0.22f;
        float hy = h * 0.30f;
        String again = "";
        if (phase == Phase.RESULT) {
            int left = (int) Math.max(0, Math.ceil(REARM_SECONDS - (sessionSeconds - resultAt)));
            again = "  ·  next go in " + left + " s, or tap";
        }
        if (mode == Mode.STRIKE) {
            if (phase == Phase.READY) {
                big = "MEGA PULL";
                cap = STROKES + " strokes, hardest you've got - ring the bell at " + bell + " W";
                col = DIM;
            } else if (phase == Phase.RESULT) {
                big = prizeTier > 0 ? PRIZE_NAME[prizeTier - 1] + "!" : peak + " W";
                cap = (prizeTier > 0 ? "you win it with " + peak + " W"
                        : "no prize - the mini plush was " + Math.round(PRIZE_AT[0] * bell) + " W") + again;
                col = prizeTier > 0 ? PRIZE_COLOR[prizeTier - 1] : DIM;
            } else {
                big = peak + " W";
                cap = strokesLeft + " stroke" + (strokesLeft == 1 ? "" : "s") + " left";
                if (prizeTier < PRIZE_AT.length) {
                    cap += "  ·  next: " + PRIZE_NAME[prizeTier] + " at " + Math.round(PRIZE_AT[prizeTier] * bell) + " W";
                }
                col = peak >= bell ? 0xFFF5C518 : TEXT;
            }
        } else if (mode == Mode.RIVAL) {
            if (phase == Phase.RIVAL_TURN) {
                big = rivalName() + "'S TURN";
                cap = "round " + rivalRound + " - watch his puck";
                col = 0xFF8FA6FF;
            } else if (phase == Phase.READY) {
                big = "YOUR TURN";
                cap = "beat " + rivalMark + " W in " + RIVAL_STROKES + " strokes";
                col = TEXT;
            } else if (phase == Phase.PULLING) {
                big = peak + " W";
                cap = strokesLeft + " stroke" + (strokesLeft == 1 ? "" : "s") + " left  ·  beat " + rivalMark + " W";
                col = peak > rivalMark ? ACCENT : TEXT;
            } else if (phase == Phase.ROUND_END) {
                big = roundYours ? "ROUND YOURS" : rivalName() + " TAKES IT";
                cap = peak + " W against " + rivalMark + " W";
                col = roundYours ? ACCENT : BAD;
            } else {
                big = success ? "YOU BEAT " + rivalName() + "!" : rivalName() + " WINS";
                cap = youWins + " - " + rivalWins + again;
                col = success ? 0xFFF5C518 : DIM;
            }
            bold(c, "YOU  " + youWins + "  -  " + rivalWins + "  " + rivalName(), hx, hy - dp(56f), 14f,
                    TEXT, Paint.Align.CENTER);
            label(c, "best of 3  ·  round " + rivalRound, hx, hy - dp(42f), 9f, FAINT, Paint.Align.CENTER);
        } else if (mode == Mode.CALL) {
            if (phase == Phase.READY) {
                big = called + " W";
                cap = "hit the called number within " + CALL_BAND + " W - " + CALL_LIVES + " lives";
                col = 0xFFF5C518;
            } else if (phase == Phase.RESULT) {
                big = callsHit + (callsHit == 1 ? " CALL HIT" : " CALLS HIT");
                cap = (callLives <= 0 ? "out of lives" : "out of strokes") + again;
                col = callsHit > 0 ? 0xFFF5C518 : DIM;
            } else {
                big = called + " W";
                cap = "last " + lastStrokeW + " W  ·  " + callsHit + " hit  ·  "
                        + (CALL_LIMIT - callStrokes) + " strokes left";
                col = 0xFFF5C518;
            }
            bold(c, "HIT " + callsHit + "   LIVES " + callLives, hx, hy - dp(56f), 14f, TEXT,
                    Paint.Align.CENTER);
            label(c, "stroke " + callStrokes + " of " + CALL_LIMIT, hx, hy - dp(42f), 9f, FAINT,
                    Paint.Align.CENTER);
        } else if (mode == Mode.TEN) {
            float recTen = bests.get("megapull.ten", 0f);
            if (phase == Phase.READY) {
                big = "TEN PULLS";
                cap = "ten strokes, every one counts - the score is the sum";
                col = DIM;
            } else if (phase == Phase.RESULT) {
                big = tenScore + "";
                int drop = Math.round((1f - tenFade()) * 100);
                cap = "ten pulls, " + (tenScore / TEN_PULLS) + " W average"
                        + (drop > 0 ? "  ·  faded " + drop + "%" : "  ·  no fade") + again;
                col = success ? 0xFFF5C518 : TEXT;
            } else {
                big = tenScore + "";
                int projected = tenCount > 0 ? tenScore * TEN_PULLS / tenCount : 0;
                cap = "pull " + (tenCount + 1) + " of " + TEN_PULLS + "  ·  on for " + projected
                        + (recTen > 0 ? "  ·  beat " + Math.round(recTen) : "");
                col = recTen > 0 && projected > recTen ? ACCENT : TEXT;
            }
            bold(c, "TOTAL", hx, hy - dp(56f), 14f, TEXT, Paint.Align.CENTER);
            label(c, recTen > 0 ? "best " + Math.round(recTen) : "no score yet", hx, hy - dp(42f), 9f,
                    FAINT, Paint.Align.CENTER);
        } else {
            if (phase == Phase.READY) {
                big = "STEADY";
                cap = "land " + STEADY_TARGET + " strokes in a row within "
                        + Math.round(STEADY_TOLERANCE * 100) + "% of your first";
                col = DIM;
            } else if (phase == Phase.RESULT) {
                big = success ? "FIVE IN A ROW!" : "best run " + bestStreak;
                cap = (success ? "in " + steadyStrokes + " strokes" : "out of strokes") + again;
                col = success ? 0xFFF5C518 : DIM;
            } else {
                big = lastStrokeW + " W";
                cap = "stroke " + steadyStrokes + " of " + STEADY_LIMIT;
                col = streak >= 3 ? ACCENT : TEXT;
            }
            // Five lamps: one per stroke in the current run.
            float lx = hx - dp(2 * 26f);
            for (int k = 0; k < STEADY_TARGET; k++) {
                boolean on = k < streak;
                float x = lx + k * dp(26f);
                float y = hy - dp(60f);
                if (on) {
                    Fx.glow(c, x, y, dp(20f), 0x6635D0BA);
                }
                paint.setColor(on ? 0xFF6BFFB8 : 0xFF2A2140);
                c.drawCircle(x, y, dp(8f), paint);
            }
        }
        bold(c, big, hx, hy, phase == Phase.READY && mode != Mode.RIVAL ? 26f
                : big.length() > 10 ? 30f : 44f, col, Paint.Align.CENTER);
        bold(c, cap, hx, hy + dp(22f), 10.5f, FAINT, Paint.Align.CENTER);
        String rec = "";
        if (mode == Mode.STEADY) {
            rec = bests.has("megapull.steady") ? "record: five in " + Math.round(bests.get("megapull.steady", 0)) + " strokes" : "";
        } else if (mode == Mode.RIVAL) {
            float wins = bests.get("megapull.wins", 0f);
            rec = "rung " + (rivalIdx + 1) + "/" + RIVALS.length
                    + (wins > 0 ? "  ·  matches won " + Math.round(wins) : "");
        } else if (mode == Mode.CALL) {
            rec = bests.has("megapull.called")
                    ? "record " + Math.round(bests.get("megapull.called", 0)) + " called" : "";
        } else if (mode == Mode.TEN) {
            rec = bests.has("megapull.peak")
                    ? "best single pull " + Math.round(bests.get("megapull.peak", 0)) + " W" : "";
        } else if (bests.has("megapull.peak")) {
            rec = "record " + Math.round(bests.get("megapull.peak", 0)) + " W";
        }
        label(c, rec, hx, hy + dp(40f), 9f, FAINT, Paint.Align.CENTER);

        if (pillsVisible()) {
            float pw = dp(96f);
            float ph = dp(34f);
            float gap = dp(8f);
            float x0 = hx - (pills.length * pw + (pills.length - 1) * gap) / 2f;
            float y0 = hy + dp(56f);
            for (int k = 0; k < pills.length; k++) {
                RectF r = pills[k];
                r.set(x0 + k * (pw + gap), y0, x0 + k * (pw + gap) + pw, y0 + ph);
                boolean sel = MODES[k] == mode;
                paint.setColor(0x55000000);
                c.drawRoundRect(r.left, r.top + dp(3f), r.right, r.bottom + dp(3f), ph / 2f, ph / 2f, paint);
                paint.setColor(sel ? ACCENT : 0xFF423860);
                c.drawRoundRect(r, ph / 2f, ph / 2f, paint);
                // A shadowed bottom edge and a lit top edge, so the pill reads as a raised button.
                paint.setColor(0x48000000);
                c.drawRect(r.left + ph * 0.5f, r.bottom - dp(2.2f), r.right - ph * 0.5f, r.bottom - dp(1f), paint);
                paint.setColor(sel ? 0x80FFFFFF : 0x40FFFFFF);
                c.drawRect(r.left + ph * 0.5f, r.top + dp(1f), r.right - ph * 0.5f, r.top + dp(2.2f), paint);
                bold(c, MODE_NAMES[k], r.centerX(), r.centerY() + dp(4.5f), 11.5f,
                        sel ? 0xFF0A0E14 : TEXT, Paint.Align.CENTER);
            }
        } else if (sessionSeconds < feedbackUntil) {
            bold(c, feedback, hx, hy + dp(70f), 14f, feedbackColor, Paint.Align.CENTER);
        }

        if (sessionSeconds < newBestUntil && ((int) (sessionSeconds * 6) % 2 == 0)) {
            bold(c, "NEW BEST!", w * 0.5f, h * 0.52f, 40f, 0xFF35D0BA, Paint.Align.CENTER);
        }
        // Live watts sit above the bell now: the right of the screen belongs to the prize shelf,
        // the ladder, the barker's sign or the ten-pull board depending on the mode.
        bold(c, (status == null ? 0 : status.watts) + " W", w * 0.5f, h * 0.055f, 26f, ACCENT,
                Paint.Align.CENTER);
        label(c, "NOW", w * 0.5f, h * 0.055f + dp(15f), 9f, FAINT, Paint.Align.CENTER);
    }
}
