package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Draws water and boats. Shared by Head Race, Regatta, Race (PaceBoatGame), Collector and Crew Boat.
 *
 * <p>3.27.0 animation pass. Everything that was a fixed decoration now moves with the boat:
 * <ul>
 *   <li><b>Water streams at the boat's true speed.</b> Every surface feature - swell, ripple dashes,
 *   glints, cat's-paw gusts, fish rings - is anchored to the water and scrolls by exactly
 *   {@code metresPerSecond x pixelsPerMetre}, the same rate as the buoys and boards, so the river and
 *   the course agree.</li>
 *   <li><b>Wakes are foam, not lines.</b> A soft fan, two tapered arms, a sparse scatter of flecks
 *   anchored to the water, and churn behind the transom that boils harder on the drive.</li>
 *   <li><b>Boats remember their own stroke.</b> drawBoat is called for several boats a frame with no
 *   id, so each is matched to a small slot by colour, length and position. A slot knows whether its
 *   stroke phase is rising (drive) or falling (recovery), so blades bite only on the drive, feather
 *   and lift clear on the recovery, splash at the catch, and leave spinning puddles at the finish.</li>
 *   <li><b>The sculler rows.</b> Legs, then back, then arms on the drive and the reverse on the
 *   recovery, all from {@code strokePhase}. The bow lifts and the bow wave kicks on the drive.</li>
 * </ul>
 *
 * <p><b>3.29.0 performance pass - same picture, a fraction of the GPU work.</b> Head Race measured
 * 13 fps on the tablet with render() itself at 4 ms: the cost was the RenderThread and the GPU, and
 * almost all of it was here. Skia turns every antialiased {@code drawLines} segment wider than a pixel
 * into its own path, and a sloped round-capped stroke into a CPU-tessellated convex path, so the water
 * alone was ~1,500 ops (~700 of them tessellated swell segments) and each boat ~25 more paths.
 * <ul>
 *   <li><b>Water is baked.</b> Each swell row is one strip texture several waves long; the ripple field
 *   is one seamless texture {@link #ripplePeriod} wide, baked at three stretches (rest, paddling,
 *   rowing) with a short cross-fade between them. Both are blitted at the water's scroll offset, so
 *   they still move at exactly the boat's speed. Cat's paws and glints go out as non-antialiased
 *   hairlines, one GL line batch per pass. About 17 ops instead of ~1,500.</li>
 *   <li><b>Boats are sprites.</b> Per (colour, ghost) one atlas holds the contact shadow, the hull
 *   (fill, shade, deck, splash box, gunwale, outline), the cockpit and riggers, the blade in five
 *   squarings plus its shadow, and the sculler in {@code poses} stroke positions (body, and the near
 *   arm that goes over the near oar). Ghosts are baked with every part at the ghost alpha into a
 *   transparent atlas and drawn opaque, which is exactly the same result as drawing the parts
 *   translucent one by one. Shafts and the blade's bite are drawn from tiny shared masks, so a boat
 *   stays cheap under Race's tilted, squashed camera too. About 15 bitmap draws per boat, no paths.</li>
 *   <li><b>Wakes and puddles</b> come from shared baked sprites (the fan and both arms in one; each
 *   puddle side - hollow, turning arm and lit rim - in one cell of a 24-angle sheet).</li>
 * </ul>
 * Everything is baked on first use (one boat atlas per frame at most, the rest drawn live meanwhile)
 * and re-baked only when a boat's size moves well outside its atlas. If a bitmap cannot be allocated
 * the original live drawing is used, so nothing can go missing.
 *
 * <p>Contract kept: method signatures, the hull's length and beam for a given {@code length}, the oar
 * geometry (PaceBoatGame replicates it in tipX/tipY for its label no-write zones and splashes), blade
 * direction (bow side at the catch, swept to the stern on the drive), bow pointing +x. The sculler
 * rises at most ~0.23 length above the waterline, inside the oar sweep's own span.
 *
 * <p>Nothing here allocates per frame: gradients are cached, paths are built once in unit space and
 * placed with canvas transforms, batches go out through preallocated buffers, and bitmaps are made
 * only when something is baked.
 */
final class RiverRenderer {

    private static final float TWO_PI = (float) (Math.PI * 2);

    /** Far (sky reflected at a grazing angle) to near (looking down into deep water). */
    private static final int[] WATER_COLOURS = {0xFF2C5878, 0xFF1C4160, 0xFF12314C, 0xFF0B2236, 0xFF07172A};
    private static final float[] WATER_STOPS = {0f, 0.09f, 0.36f, 0.72f, 1f};

    private final Paint waterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hullPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hullEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint oarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bladePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wakePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rowerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Baked ARGB sprites: bilinear, colour from the texture, strength from the paint's alpha. */
    private final Paint spritePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Baked ALPHA_8 masks: bilinear, colour and alpha from the paint. */
    private final Paint maskPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Width-0, non-antialiased: a whole drawLines batch goes to the GPU as one line list. */
    private final Paint hairPaint = new Paint();
    private final Path hull = new Path();
    private final Path gunwale = new Path();
    private final RectF rect = new RectF();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    /**
     * Fills drawn in unit space under a canvas translate+scale, so the paths and the shade are
     * built once and never touched again: x is in half-lengths (bow at +1), y in beams.
     */
    private final Path unitHull = new Path();
    private final Path unitDeck = new Path();
    /** Blade in its own unit space: x 0..1 from neck to tip, y -0.5..0.5 across. */
    private final Path unitBlade = new Path();
    /** Wake fan in unit space: x 0 at the stern to -1 at the end of the wake, y in beams. */
    private final Path unitFan = new Path();
    /** Fades the fan out along its length; unit space, built once. */
    private final LinearGradient fanShade;
    /** One wake arm as a thin tapered band, unit space (x 0..-1 along, y in beams), built once. */
    private final Path unitArm = new Path();
    /** Fades an arm from white at the stern to nothing within its length; unit space. */
    private final LinearGradient armShade;
    /** Set by a game that draws its own wakes, puddles and bow wave (Race). */
    private boolean gameDrawsWakes;
    /** Unit-space (y -1..1) shade laid over any hull colour: lit top, dark keel side. */
    private final LinearGradient hullShade;

    private LinearGradient waterShader;
    private float waterShaderTop = Float.NaN;
    private float waterShaderBottom = Float.NaN;
    /** Reused for every batch of dashes; grown only when the view gets wider. */
    private float[] lines = new float[0];
    /** Hairline batches: the dashes repeated one pixel apart, as many rows as the stroke was wide. */
    private float[] hairBuf = new float[0];
    /** Glints in three brightness buckets, so they go out in three calls. */
    private static final int GLINTS = 64;
    private final float[][] glintLines = new float[3][GLINTS * 4];
    private final int[] glintN = new int[3];
    private final float[] flarePts = new float[GLINTS * 2];

    /** Water travel in px. Double so hours of rowing do not quantise the scroll. */
    private double scroll;
    private float clock;
    private float speedSmoothed;
    /** The last pixels-per-metre handed to advance(); puddles and foam drift by it. */
    private float ppm;
    /** Counts advance() calls: a boat slot is used once per frame. */
    private int frame;
    private final float density;
    private final Fx.Particles spray = new Fx.Particles();
    private float sprayAccum;

    /** Rings spreading where a fish rose. Fixed slots, respawned from a hash - no Random. */
    private static final int RINGS = 3;
    private final float[] ringX = new float[RINGS];
    private final float[] ringY = new float[RINGS];
    private final float[] ringAge = new float[RINGS];
    private final float[] ringLife = new float[RINGS];
    private final double[] ringScroll = new double[RINGS];
    private int ringSeed = 17;

    /** Cat's paws: gusts roughening a patch of water, drifting across and dying away. */
    private static final int PAWS = 3;
    private final float[] pawX = new float[PAWS];
    private final float[] pawY = new float[PAWS];
    private final float[] pawAge = new float[PAWS];
    private final float[] pawLife = new float[PAWS];
    private final double[] pawScroll = new double[PAWS];
    private final int[] pawId = new int[PAWS];
    private int pawSeed = 5;

    // ---- Per-boat memory. drawBoat has no id, so boats are matched to slots by colour, length
    // ---- and nearest position, once per frame.
    private static final int SLOTS = 12;
    private static final int PUDS = 3;
    private final int[] slotKey = new int[SLOTS];
    private final boolean[] slotLive = new boolean[SLOTS];
    private final int[] slotFrame = new int[SLOTS];
    private final float[] slotX = new float[SLOTS];
    private final float[] slotY = new float[SLOTS];
    private final float[] slotPrev = new float[SLOTS];
    private final float[] slotClock = new float[SLOTS];
    private final float[] slotStill = new float[SLOTS];
    private final boolean[] slotDrive = new boolean[SLOTS];
    /** Water travelled under this boat, px. Anything left in the water is placed by it. */
    private final double[] slotDist = new double[SLOTS];
    private final float[] splashAge = new float[SLOTS];
    private final float[] splashX = new float[SLOTS];
    private final float[] splashYL = new float[SLOTS];
    private final float[] splashYR = new float[SLOTS];
    private final double[] splashDist = new double[SLOTS];
    private final int[] splashSeed = new int[SLOTS];
    private final float[] pudAge = new float[SLOTS * PUDS];
    private final float[] pudX = new float[SLOTS * PUDS];
    private final float[] pudYL = new float[SLOTS * PUDS];
    private final float[] pudYR = new float[SLOTS * PUDS];
    private final float[] pudStr = new float[SLOTS * PUDS];
    private final double[] pudDist = new double[SLOTS * PUDS];
    private final int[] pudNext = new int[SLOTS];

    /** Wake foam in four distance buckets (near/bright/small .. far/faint/large), x,y pairs. */
    private static final int FOAM = 96;
    private final float[][] foam = new float[4][FOAM * 2];
    private final int[] foamN = new int[4];
    private final float[] dropPts = new float[64];

    // ---- Baked water (3.29.0).
    /** Baked water is half resolution along x: the features are horizontal and soft-ended. */
    private static final float TEX_X = 0.5f;
    private static final int SWELL_ROWS = 5;
    /** Ripple stretch levels: at rest, paddling, rowing (the live field ran 1.0 to 1.9). */
    private static final float[] RIPPLE_STRETCH = {1f, 1.4f, 1.8f};
    private static final float RIPPLE_FADE_S = 0.6f;
    private final Bitmap[] swellTex = new Bitmap[SWELL_ROWS];
    private final float[] swellWave = new float[SWELL_ROWS];
    /** Row line below the water's top, px. */
    private final float[] swellRowY = new float[SWELL_ROWS];
    /** Strip top relative to the row line, px. */
    private final float[] swellTop = new float[SWELL_ROWS];
    /** Strip width on screen, px. */
    private final float[] swellW = new float[SWELL_ROWS];
    private final Bitmap[] rippleTex = new Bitmap[RIPPLE_STRETCH.length];
    /** The ripple texture repeats every this many px of water; a multiple of every row's spacing. */
    private float ripplePeriod;
    private float bakedSpan = -1f;
    private float bakedWidth = -1f;
    private boolean waterBakeFailed;
    private int rippleLevel = -1;
    private int rippleFrom = -1;
    private float rippleFade = 1f;
    private float rippleFadeClock;

    // ---- Shared boat sprites (3.29.0): masks for oar shafts and the blade's bite, the wake, puddles.
    private static final int BAR_W = 64;
    private static final int BAR_H = 8;
    private static final float BAR_CORE_X = 62f;
    private static final float BAR_CORE_Y = 4f;
    private static final int CAP_W = 44;
    private static final int CAP_H = 20;
    private static final float CAP_CORE_X = 40f;
    private static final float CAP_CORE_Y = 16f;
    private static final int WAKE_TW = 256;
    private static final int WAKE_TH = 136;
    private static final float WAKE_Y = 3.2f;
    private static final float[] PUD_Q = {0.5f, 0.9f, 1.5f};
    private static final int PUD_ANGLES = 24;
    private boolean sharedTried;
    private Bitmap barTex;
    private Bitmap capTex;
    private Bitmap wakeTex;
    private Bitmap pudTex;
    private float pudBeam;
    private final int[] pudCellY = new int[PUD_Q.length];
    private final int[] pudCellW = new int[PUD_Q.length];
    private final int[] pudCellH = new int[PUD_Q.length];
    private final float[] pudLx = new float[PUD_Q.length];
    private final float[] pudLy = new float[PUD_Q.length];

    // ---- Per-boat atlases (3.29.0).
    private static final int SETS = 10;
    private static final int C_SHADOW = 0;
    private static final int C_HULL = 1;
    private static final int C_DECK = 2;
    private static final int C_BLADE = 3;
    private static final int BLADE_VARIANTS = 5;
    private static final int C_BSHADOW = C_BLADE + BLADE_VARIANTS;
    private static final int C_POSE = C_BSHADOW + 1;
    private static final int POSES = 28;

    /** One boat's sprites at one size: every cell is drawn at its anchor, scaled by length / ref. */
    private static final class BoatSet {
        int color;
        boolean ghost;
        float ref;
        int poses;
        int lastFrame;
        Bitmap atlas;
        /** x, y, w, h per cell, atlas px. */
        int[] cell;
        /** The cell's top-left relative to its anchor, ref px. */
        float[] local;
    }

    private final BoatSet[] sets = new BoatSet[SETS];
    private int bakesThisFrame;
    private boolean spritesFailed;
    private final RectF bodyB = new RectF();
    private final RectF armB = new RectF();

    // ---- The pose at one stroke phase, relative to the rigger (x) and the waterline (y). Set by pose().
    private float pUx;
    private float pUy;
    private float pShaft;
    private float pInboard;
    private float pArms;
    private float pFeetX;
    private float pHipX;
    private float pHipZ;
    private float pKneeX;
    private float pKneeZ;
    private float pSinL;
    private float pCosL;
    private float pLeanDeg;
    private float pShX;
    private float pShZ;
    private float pHeadR;
    private float pHeadX;
    private float pHeadZ;
    // ---- One arm's joints, set by armJoints().
    private float aSx;
    private float aSy;
    private float aEx;
    private float aEy;
    private float aHx;
    private float aHy;

    RiverRenderer(float density) {
        this.density = density;
        this.ppm = 20f * density;
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeCap(Paint.Cap.ROUND);
        ripplePaint.setColor(Color.parseColor("#2A4A6B"));
        glintPaint.setStyle(Paint.Style.STROKE);
        glintPaint.setStrokeCap(Paint.Cap.ROUND);
        hairPaint.setStyle(Paint.Style.STROKE);
        hairPaint.setStrokeWidth(0f);
        hullPaint.setStyle(Paint.Style.FILL);
        shadePaint.setStyle(Paint.Style.FILL);
        hullEdge.setStyle(Paint.Style.STROKE);
        hullEdge.setStrokeJoin(Paint.Join.ROUND);
        hullEdge.setStrokeWidth(dp(1.5f));
        wakePaint.setStyle(Paint.Style.STROKE);
        wakePaint.setStrokeCap(Paint.Cap.ROUND);
        rowerPaint.setColor(Color.parseColor("#E6EDF7"));
        rowerPaint.setStrokeCap(Paint.Cap.ROUND);
        oarPaint.setStyle(Paint.Style.STROKE);
        oarPaint.setStrokeCap(Paint.Cap.ROUND);
        oarPaint.setColor(Color.parseColor("#E8E3D3"));
        hullShade = new LinearGradient(0, -1, 0, 1,
                new int[]{0x70FFFFFF, 0x26FFFFFF, 0x00FFFFFF, 0x2A000000, 0x8C000000},
                new float[]{0f, 0.22f, 0.48f, 0.68f, 1f}, Shader.TileMode.CLAMP);
        shadePaint.setShader(hullShade);
        unitHull.moveTo(1f, 0f);
        unitHull.quadTo(0.55f, -1f, -0.2f, -1f);
        unitHull.lineTo(-0.8f, -0.6f);
        unitHull.quadTo(-1f, 0f, -0.8f, 0.6f);
        unitHull.lineTo(-0.2f, 1f);
        unitHull.quadTo(0.55f, 1f, 1f, 0f);
        unitHull.close();
        // A soft fan of disturbed water: narrow at the transom, spreading to the wake's arms.
        unitFan.moveTo(0f, -0.5f);
        unitFan.quadTo(-0.5f, -1.6f, -1f, -2.9f);
        unitFan.lineTo(-1f, 2.9f);
        unitFan.quadTo(-0.5f, 1.6f, 0f, 0.5f);
        unitFan.close();
        fanShade = new LinearGradient(0, 0, -1, 0, 0x48BFE3FF, 0x00BFE3FF, Shader.TileMode.CLAMP);
        // The arm: centre runs out from 0.45 to 2.75 beams, half-width 0.12 to 0.38, the outer
        // edge bowed a little so it reads as water pushed aside rather than a ruled line.
        unitArm.moveTo(0f, 0.33f);
        unitArm.quadTo(-0.5f, 1.25f, -1f, 2.37f);
        unitArm.lineTo(-1f, 3.13f);
        unitArm.quadTo(-0.5f, 2.0f, 0f, 0.57f);
        unitArm.close();
        armShade = new LinearGradient(0, 0, -1, 0,
                new int[]{0xB0E6F2FB, 0x48DCEBF7, 0x14DCEBF7, 0x00DCEBF7},
                new float[]{0f, 0.3f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        unitDeck.moveTo(0.97f, 0f);
        unitDeck.quadTo(0.66f, -0.66f, 0.36f, -0.62f);
        unitDeck.lineTo(0.36f, 0.62f);
        unitDeck.quadTo(0.66f, 0.66f, 0.97f, 0f);
        unitDeck.close();
        unitBlade.moveTo(-0.04f, -0.16f);
        unitBlade.quadTo(0.35f, -0.56f, 1f, -0.42f);
        unitBlade.quadTo(1.1f, 0f, 1f, 0.42f);
        unitBlade.quadTo(0.35f, 0.56f, -0.04f, 0.16f);
        unitBlade.close();
        for (int k = 0; k < RINGS; k++) {
            respawnRing(k);
            ringAge[k] = k / (float) RINGS;   // staggered so they do not all bloom at once
        }
        for (int k = 0; k < PAWS; k++) {
            respawnPaw(k);
            pawAge[k] = k / (float) PAWS;
        }
        for (int i = 0; i < SLOTS * PUDS; i++) {
            pudAge[i] = -1f;
        }
        for (int i = 0; i < SLOTS; i++) {
            splashAge[i] = -1f;
        }
    }

    private float dp(float v) {
        return v * density;
    }

    /** A cheap deterministic hash to 0..1, so scenery is stable and nothing calls Random. */
    private static float hash01(int n) {
        int h = n * 0x9E3779B1;
        h ^= h >>> 15;
        h *= 0x85EBCA6B;
        h ^= h >>> 13;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    private static float smooth(float v) {
        v = clamp01(v);
        return v * v * (3f - 2f * v);
    }

    /** {@code v} modulo {@code p} into [0, p), for negative values too. */
    private static double wrap(double v, double p) {
        double m = v % p;
        return m < 0 ? m + p : m;
    }

    /** Linear blend of two opaque colours; {@code t} 0 gives {@code a}. Keeps a's alpha. */
    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return (a & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    private void respawnRing(int k) {
        ringSeed++;
        ringX[k] = -0.05f + 1.1f * hash01(ringSeed * 3 + 1);
        ringY[k] = 0.1f + 0.85f * hash01(ringSeed * 7 + 2);
        ringLife[k] = 2.2f + 1.8f * hash01(ringSeed * 11 + 5);
        ringAge[k] = 0f;
        ringScroll[k] = scroll;
    }

    private void respawnPaw(int k) {
        pawSeed++;
        pawId[k] = pawSeed;
        pawX[k] = 0.05f + 0.9f * hash01(pawSeed * 5 + 3);
        pawY[k] = 0.12f + 0.8f * hash01(pawSeed * 9 + 4);
        pawLife[k] = 4.5f + 3.5f * hash01(pawSeed * 13 + 6);
        pawAge[k] = 0f;
        pawScroll[k] = scroll;
    }

    /** Advances the scrolling water. Call once per frame with the player's speed. */
    void advance(float metresPerSecond, float dt, float pixelsPerMetre) {
        scroll += metresPerSecond * dt * pixelsPerMetre;
        frame++;
        bakesThisFrame = 0;
        if (pixelsPerMetre > 0f) {
            ppm = pixelsPerMetre;
        }
        if (dt > 0f && dt < 1f) {
            clock += dt;
            speedSmoothed += (metresPerSecond - speedSmoothed) * Math.min(1f, dt * 1.5f);
            for (int k = 0; k < RINGS; k++) {
                ringAge[k] += dt / ringLife[k];
                if (ringAge[k] >= 1f) {
                    respawnRing(k);
                }
            }
            for (int k = 0; k < PAWS; k++) {
                pawAge[k] += dt / pawLife[k];
                if (pawAge[k] >= 1f) {
                    respawnPaw(k);
                }
            }
        }
        spray.step(dt, dp(40f));
    }

    /** Throws spray off a bow; call each frame for the player's boat. */
    void bowSpray(float bowX, float waterY, float speed, float dt) {
        if (speed < 1.2f) {
            return;
        }
        sprayAccum += dt * speed * 14f;
        while (sprayAccum >= 1f) {
            sprayAccum -= 1f;
            spray.spawn(bowX, waterY, -dp(20f) - (float) Math.random() * dp(60f) * speed / 4f,
                    -dp(30f) - (float) Math.random() * dp(40f), 0.5f, dp(2.2f), 0xCCBFE3FF, true);
        }
    }

    void drawSpray(Canvas c) {
        spray.draw(c);
    }

    private void ensureLines(int floats) {
        if (lines.length < floats) {
            lines = new float[floats + 64];   // only when the view grows, never per frame
        }
    }

    // =============================================================================================
    // Water
    // =============================================================================================

    void drawWater(Canvas c, float top, float bottom, float width) {
        float span = bottom - top;
        if (span <= 0f || width <= 0f) {
            return;
        }
        if (waterShader == null || top != waterShaderTop || bottom != waterShaderBottom) {
            waterShaderTop = top;
            waterShaderBottom = bottom;
            waterShader = new LinearGradient(0, top, 0, bottom, WATER_COLOURS, WATER_STOPS,
                    Shader.TileMode.CLAMP);
        }
        rect.set(0, top, width, bottom);
        waterPaint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        waterPaint.setShader(waterShader);
        c.drawRect(rect, waterPaint);
        waterPaint.setShader(null);

        float effort = clamp01(speedSmoothed / 4f);
        if (!drawBakedWater(c, top, span, width, effort)) {
            drawSwell(c, top, span, width);
            drawRippleField(c, top, span, width, effort);
        }
        drawCatsPaws(c, top, span, width);
        drawRings(c, top, span, width);
        drawGlints(c, top, span, width, effort);
    }

    /**
     * Swell strips and the ripple texture, blitted at the water's scroll. Returns false (and the
     * caller draws them live) if the textures could not be made.
     */
    private boolean drawBakedWater(Canvas c, float top, float span, float width, float effort) {
        if (waterBakeFailed) {
            return false;
        }
        try {
            if (span != bakedSpan || width != bakedWidth) {
                bakedSpan = span;
                bakedWidth = width;
                for (int i = 0; i < rippleTex.length; i++) {
                    rippleTex[i] = null;
                }
                rippleLevel = -1;
                rippleFrom = -1;
                // An even number of px so the half-resolution texture maps exactly.
                ripplePeriod = Math.round(dp(1024f)) / TEX_X;
                bakeSwell(span, width);
            }
            int want = rippleLevelFor(effort, rippleLevel);
            if (rippleTex[want] == null) {
                rippleTex[want] = bakeRipples(span, RIPPLE_STRETCH[want]);
            }
            if (rippleLevel < 0) {
                rippleLevel = want;
                rippleFade = 1f;
            } else if (want != rippleLevel) {
                // Fade out whichever was more visible, so a change mid-fade does not jump.
                rippleFrom = rippleFade >= 0.5f || rippleFrom < 0 ? rippleLevel : rippleFrom;
                rippleLevel = want;
                rippleFade = 0f;
            }
            float step = clock - rippleFadeClock;
            rippleFadeClock = clock;
            if (rippleFade < 1f && step > 0f && step < 1f) {
                rippleFade = Math.min(1f, rippleFade + step / RIPPLE_FADE_S);
            }
        } catch (OutOfMemoryError | RuntimeException e) {
            waterBakeFailed = true;
            for (int i = 0; i < SWELL_ROWS; i++) {
                swellTex[i] = null;
            }
            for (int i = 0; i < rippleTex.length; i++) {
                rippleTex[i] = null;
            }
            return false;
        }

        // Swell, under the ripples as before.
        for (int row = 0; row < SWELL_ROWS; row++) {
            Bitmap bm = swellTex[row];
            float wave = swellWave[row];
            float x0 = (float) -wrap(scroll - clock * 0.55 * wave / TWO_PI, wave);
            float y = top + swellRowY[row] + swellTop[row];
            dst.set(x0, y, x0 + swellW[row], y + bm.getHeight());
            c.drawBitmap(bm, null, dst, spritePaint);
        }
        float x0 = (float) -wrap(scroll, ripplePeriod);
        Bitmap from = rippleFrom >= 0 ? rippleTex[rippleFrom] : null;
        if (rippleFade < 1f && from != null) {
            tile(c, from, x0, top, width, Math.round(255 * (1f - rippleFade)));
            tile(c, rippleTex[rippleLevel], x0, top, width, Math.round(255 * rippleFade));
        } else {
            tile(c, rippleTex[rippleLevel], x0, top, width, 255);
        }
        return true;
    }

    /** Which ripple stretch to show, with a little hysteresis so it does not flicker at a boundary. */
    private static int rippleLevelFor(float effort, int current) {
        float st = 1f + 0.9f * effort;
        int want = st < 1.2f ? 0 : st < 1.6f ? 1 : 2;
        if (current >= 0 && want != current) {
            float lo = current == 0 ? -9f : current == 1 ? 1.2f : 1.6f;
            float hi = current == 0 ? 1.2f : current == 1 ? 1.6f : 9f;
            if (st > lo - 0.04f && st < hi + 0.04f) {
                return current;
            }
        }
        return want;
    }

    private void tile(Canvas c, Bitmap tex, float x0, float top, float width, int alpha) {
        if (alpha <= 0) {
            return;
        }
        spritePaint.setAlpha(alpha);
        float h = tex.getHeight();
        for (float x = x0; x < width; x += ripplePeriod) {
            dst.set(x, top, x + ripplePeriod, top + h);
            c.drawBitmap(tex, null, dst, spritePaint);
        }
        spritePaint.setAlpha(255);
    }

    /**
     * Each swell row as a strip several waves long: the same segments and two passes as the live
     * swell, laid out in water space so the strip only has to be slid along.
     */
    private void bakeSwell(float span, float width) {
        Canvas bc = new Canvas();
        for (int row = 0; row < SWELL_ROWS; row++) {
            float depth = (row + 0.5f) / SWELL_ROWS;
            float wave = dp(150f) + depth * dp(280f);
            float amp = dp(2f) + depth * dp(5f);
            float step = dp(18f) + depth * dp(10f);
            float thick = dp(5f) + depth * dp(10f);
            float drop = thick * 0.75f + amp * 0.5f;
            int k = (int) Math.ceil((width + wave) / wave);
            int m = Math.max(4, Math.round(wave / step));
            float seg = wave / m;
            float yTop = -amp - thick * 0.5f - 2f;
            float yBot = amp + thick * 0.5f + drop + 2f;
            int tw = (int) Math.ceil(k * wave * TEX_X) + 2;
            int th = (int) Math.ceil(yBot - yTop);
            Bitmap bm = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            bc.setBitmap(bm);
            bc.save();
            bc.scale(TEX_X, 1f);
            bc.translate(0f, -yTop);
            int segs = k * m + 1;
            ensureLines(segs * 4);
            int n = 0;
            for (int i = 0; i < segs; i++) {
                float xa = i * seg;
                float xb = (i + 1) * seg;
                lines[n++] = xa;
                lines[n++] = (float) Math.sin(xa / wave * TWO_PI) * amp;
                lines[n++] = xb;
                lines[n++] = (float) Math.sin(xb / wave * TWO_PI) * amp;
            }
            ripplePaint.setStrokeWidth(thick);
            ripplePaint.setColor(0xFF3E6F98);
            ripplePaint.setAlpha(Math.round(16 + 22 * depth));
            bc.drawLines(lines, 0, n, ripplePaint);
            bc.translate(0f, drop);
            ripplePaint.setColor(0xFF020B15);
            ripplePaint.setAlpha(Math.round(26 + 34 * depth));
            bc.drawLines(lines, 0, n, ripplePaint);
            bc.restore();
            swellTex[row] = bm;
            swellWave[row] = wave;
            swellRowY[row] = span * (float) Math.pow(depth, 1.25);
            swellTop[row] = yTop;
            swellW[row] = tw / TEX_X;
        }
        bc.setBitmap(null);
    }

    /**
     * The ripple field as one seamless texture {@link #ripplePeriod} wide: the live field's rows,
     * buckets, tones and trough offset, with each row's spacing rounded so a whole number of dashes
     * fits the period and the dash hashes wrapping with it. Breathing is frozen at one moment.
     */
    private Bitmap bakeRipples(float span, float stretch) {
        float period = ripplePeriod;
        int tw = Math.round(period * TEX_X);
        int th = Math.max(1, (int) Math.ceil(span));
        Bitmap bm = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(bm);
        bc.scale(TEX_X, 1f);
        final int rows = 14;
        final int buckets = 4;
        int perRow = (int) (period / dp(44f)) + 4;
        ensureLines(((rows + buckets - 1) / buckets) * perRow * 4);
        for (int b = 0; b < buckets; b++) {
            int r0 = b * rows / buckets;
            int r1 = (b + 1) * rows / buckets;
            float dMid = ((r0 + r1) * 0.5f) / rows;
            int n = 0;
            for (int r = r0; r < r1; r++) {
                float depth = (r + 0.5f) / rows;
                float y = span * (0.02f + 0.96f * (float) Math.pow(depth, 1.25));
                int count = Math.max(1, Math.round(period / (dp(44f) + depth * dp(118f))));
                float sp = period / count;
                float baseLen = dp(9f) + depth * dp(42f);
                // idx -1 is the last dash again, so one crossing the seam shows on both sides.
                for (int idx = -1; idx < count; idx++) {
                    int wi = idx < 0 ? count - 1 : idx;
                    int key = wi * 92821 + r * 7919;
                    float h1 = hash01(key);
                    float h2 = hash01(key + 1);
                    float h3 = hash01(key + 2);
                    float life = (float) Math.sin(h3 * TWO_PI);
                    if (life < -0.3f) {
                        continue;
                    }
                    float grow = (life + 0.3f) / 1.3f;
                    float len = baseLen * (0.45f + 0.55f * h2) * (0.25f + 0.75f * grow) * stretch;
                    float x = idx * sp + h1 * sp * 0.7f;
                    float yy = y + (h3 - 0.5f) * sp * 0.1f
                            + (float) Math.sin(wi * 0.7f) * dp(0.6f + 1.4f * depth);
                    lines[n++] = x;
                    lines[n++] = yy;
                    lines[n++] = x + len;
                    lines[n++] = yy;
                }
            }
            if (n == 0) {
                continue;
            }
            float sw = dp(1.3f) + dMid * dp(1.9f);
            bc.save();
            bc.translate(dp(1f), dp(1.5f) + dMid * dp(2.5f));
            ripplePaint.setStrokeWidth(sw * 1.15f);
            ripplePaint.setColor(0xFF020C18);
            ripplePaint.setAlpha(Math.round(70 + 70 * dMid));
            bc.drawLines(lines, 0, n, ripplePaint);
            bc.restore();
            ripplePaint.setStrokeWidth(sw);
            ripplePaint.setColor(0xFF86B9DE);
            ripplePaint.setAlpha(Math.round(55 + 85 * dMid));
            bc.drawLines(lines, 0, n, ripplePaint);
        }
        return bm;
    }

    /**
     * Long, soft swell: broad translucent rolls in perspective, lit on the sky side and shadowed
     * under, anchored to the water so they stream past at the boat's speed. Live fallback.
     */
    private void drawSwell(Canvas c, float top, float span, float width) {
        int rows = SWELL_ROWS;
        for (int row = 0; row < rows; row++) {
            float depth = (row + 0.5f) / rows;
            float y0 = top + span * (float) Math.pow(depth, 1.25);
            float wave = dp(150f) + depth * dp(280f);
            float amp = dp(2f) + depth * dp(5f);
            float phase = (float) ((scroll % (wave * 64.0)) / wave) * TWO_PI - clock * 0.55f;
            float step = dp(18f) + depth * dp(10f);
            int segs = (int) (width / step) + 2;
            ensureLines(segs * 4);
            int n = 0;
            float prevX = 0f;
            float prevY = y0 + (float) Math.sin(-phase) * amp;
            for (int i = 1; i <= segs; i++) {
                float x = i * step;
                float y = y0 + (float) Math.sin(x / wave * TWO_PI + phase) * amp;
                lines[n++] = prevX;
                lines[n++] = prevY;
                lines[n++] = x;
                lines[n++] = y;
                prevX = x;
                prevY = y;
            }
            float thick = dp(5f) + depth * dp(10f);
            ripplePaint.setStrokeWidth(thick);
            ripplePaint.setColor(0xFF3E6F98);
            ripplePaint.setAlpha(Math.round(16 + 22 * depth));
            c.drawLines(lines, 0, n, ripplePaint);
            c.save();
            c.translate(0f, thick * 0.75f + amp * 0.5f);
            ripplePaint.setColor(0xFF020B15);
            ripplePaint.setAlpha(Math.round(26 + 34 * depth));
            c.drawLines(lines, 0, n, ripplePaint);
            c.restore();
        }
    }

    /**
     * The main texture: ripple facets in perspective - a bright crest dash over a dark trough -
     * each anchored to the water, swelling and shrinking on its own slow beat and stretching into
     * streaks with speed. Live fallback for when the baked texture could not be made.
     */
    private void drawRippleField(Canvas c, float top, float span, float width, float effort) {
        final int rows = 14;
        final int buckets = 4;
        float stretch = 1f + 0.9f * effort;
        int perRow = (int) (width / dp(44f)) + 5;
        ensureLines(((rows + buckets - 1) / buckets) * perRow * 4);
        for (int b = 0; b < buckets; b++) {
            int r0 = b * rows / buckets;
            int r1 = (b + 1) * rows / buckets;
            float dMid = ((r0 + r1) * 0.5f) / rows;
            int n = 0;
            for (int r = r0; r < r1; r++) {
                float depth = (r + 0.5f) / rows;
                float y = top + span * (0.02f + 0.96f * (float) Math.pow(depth, 1.25));
                float sp = dp(44f) + depth * dp(118f);
                float baseLen = dp(9f) + depth * dp(42f);
                int first = (int) Math.floor(scroll / sp) - 1;
                int last = Math.min(first + perRow - 1, (int) Math.floor((scroll + width) / sp) + 1);
                for (int idx = first; idx <= last; idx++) {
                    int key = idx * 92821 + r * 7919;
                    float h1 = hash01(key);
                    float h2 = hash01(key + 1);
                    float h3 = hash01(key + 2);
                    float life = (float) Math.sin(clock * (0.45f + 0.9f * h2) + h3 * TWO_PI);
                    if (life < -0.3f) {
                        continue;
                    }
                    float grow = (life + 0.3f) / 1.3f;
                    float len = baseLen * (0.45f + 0.55f * h2) * (0.25f + 0.75f * grow) * stretch;
                    float x = (float) (idx * sp - scroll) + h1 * sp * 0.7f;
                    float yy = y + (h3 - 0.5f) * sp * 0.1f
                            + (float) Math.sin(clock * 1.3f + idx * 0.7f) * dp(0.6f + 1.4f * depth);
                    lines[n++] = x;
                    lines[n++] = yy;
                    lines[n++] = x + len;
                    lines[n++] = yy;
                }
            }
            if (n == 0) {
                continue;
            }
            float sw = dp(1.3f) + dMid * dp(1.9f);
            c.save();
            c.translate(dp(1f), dp(1.5f) + dMid * dp(2.5f));
            ripplePaint.setStrokeWidth(sw * 1.15f);
            ripplePaint.setColor(0xFF020C18);
            ripplePaint.setAlpha(Math.round(70 + 70 * dMid));
            c.drawLines(lines, 0, n, ripplePaint);
            c.restore();
            ripplePaint.setStrokeWidth(sw);
            ripplePaint.setColor(0xFF86B9DE);
            ripplePaint.setAlpha(Math.round(55 + 85 * dMid));
            c.drawLines(lines, 0, n, ripplePaint);
        }
    }

    /**
     * Draws {@code n} floats of horizontal dashes as non-antialiased hairlines, repeated one pixel
     * apart for as many rows as {@code widthPx} was wide, with the alpha carrying the remainder so
     * the coverage matches the antialiased stroke it replaces. One GL line batch for the lot.
     */
    private void hairLines(Canvas c, float[] pts, int n, float yShift, float widthPx, int colour, int alpha) {
        if (n == 0) {
            return;
        }
        int rows = Math.max(1, Math.round(widthPx));
        int a = Math.min(255, Math.round(alpha * widthPx / rows));
        int need = n * rows;
        if (hairBuf.length < need) {
            hairBuf = new float[need + 64];   // only when a batch grows, never per frame
        }
        int o = 0;
        for (int j = 0; j < rows; j++) {
            float dy = yShift + j - (rows - 1) * 0.5f;
            for (int i = 0; i + 3 < n; i += 4) {
                hairBuf[o++] = pts[i];
                hairBuf[o++] = pts[i + 1] + dy;
                hairBuf[o++] = pts[i + 2];
                hairBuf[o++] = pts[i + 3] + dy;
            }
        }
        hairPaint.setColor(colour);
        hairPaint.setAlpha(a);
        c.drawLines(hairBuf, 0, o, hairPaint);
    }

    /** Gusts: a patch of fine dark ripples that blooms, drifts with the wind and dies away. */
    private void drawCatsPaws(Canvas c, float top, float span, float width) {
        ensureLines(PAWS * 16 * 4);
        int n = 0;
        for (int k = 0; k < PAWS; k++) {
            float env = (float) Math.sin(Math.PI * pawAge[k]);
            if (env < 0.05f) {
                continue;
            }
            float depth = pawY[k];
            float cy = top + span * (float) Math.pow(depth, 1.25);
            // Carried with the water, plus the wind pushing it upstream a little.
            float cx = (float) (pawX[k] * width - (scroll - pawScroll[k]))
                    + pawAge[k] * pawLife[k] * dp(22f);
            float rx = dp(60f) + depth * dp(90f);
            float ry = dp(7f) + depth * dp(18f);
            if (cx < -rx * 1.5f || cx > width + rx * 1.5f) {
                continue;
            }
            for (int j = 0; j < 16; j++) {
                int key = pawId[k] * 131 + j * 17;
                float ox = (hash01(key) - 0.5f) * 2f * rx;
                float oy = (hash01(key + 3) - 0.5f) * 2f * ry;
                float fall = 1f - (ox * ox) / (rx * rx) - (oy * oy) / (ry * ry);
                if (fall <= 0f) {
                    continue;
                }
                float len = (dp(4f) + depth * dp(9f)) * env * (0.4f + 0.6f * fall);
                lines[n++] = cx + ox;
                lines[n++] = cy + oy;
                lines[n++] = cx + ox + len;
                lines[n++] = cy + oy;
            }
        }
        if (n == 0) {
            return;
        }
        hairLines(c, lines, n, 0f, dp(1.6f), 0xFF04121F, 130);
        hairLines(c, lines, n, -dp(1.4f), dp(1.1f), 0xFFA9D3F2, 70);
    }

    /** Rings where a fish rose, carried downstream with the water. */
    private void drawRings(Canvas c, float top, float span, float width) {
        ripplePaint.setColor(0xFFBFDDF5);
        for (int k = 0; k < RINGS; k++) {
            float age = ringAge[k];
            float depth = ringY[k];
            float x = (float) (ringX[k] * width - (scroll - ringScroll[k]));
            if (x < -dp(80f) || x > width + dp(80f)) {
                continue;
            }
            float y = top + span * (float) Math.pow(depth, 1.3);
            float scale = 0.45f + 0.8f * depth;
            float r = (dp(5f) + age * dp(34f)) * scale;
            float fade = (1f - age) * (1f - age);
            ripplePaint.setStrokeWidth((dp(1.2f) + depth * dp(1.3f)) * (1f - age * 0.5f));
            ripplePaint.setAlpha(Math.round(fade * (60 + 70 * depth)));
            c.drawOval(x - r, y - r * 0.3f, x + r, y + r * 0.3f, ripplePaint);
        }
    }

    /**
     * Specular glints: the sky caught on the surface, twinkling as the facets turn, anchored to the
     * water. Rowing harder brings out more of them and stretches them. Three brightness buckets.
     */
    private void drawGlints(Canvas c, float top, float span, float width, float effort) {
        int count = Math.min(GLINTS, 26 + Math.round(34 * effort));
        float tile = width + dp(160f);
        glintN[0] = 0;
        glintN[1] = 0;
        glintN[2] = 0;
        int flares = 0;
        for (int i = 0; i < count; i++) {
            float hu = hash01(i * 7 + 3);
            float hv = hash01(i * 13 + 5);
            float hr = hash01(i * 31 + 11);
            float tw = (float) Math.sin(clock * (1.1f + 2.4f * hr) + hu * 40f);
            if (tw <= 0.2f) {
                continue;
            }
            float a = (tw - 0.2f) / 0.8f;
            float depth = 0.03f + 0.94f * (float) Math.pow(hv, 1.3);
            float x = (float) ((hu * tile - scroll) % tile);
            if (x < 0f) {
                x += tile;
            }
            x -= dp(80f);
            float y = top + span * (float) Math.pow(depth, 1.3) + (float) Math.sin(clock * 1.7f + i) * dp(1f);
            float len = (dp(4f) + depth * dp(13f)) * (1f + 1.2f * effort) * (0.5f + 0.5f * a);
            int b = a > 0.7f ? 2 : a > 0.4f ? 1 : 0;
            float[] buf = glintLines[b];
            int n = glintN[b];
            buf[n] = x - len * 0.5f;
            buf[n + 1] = y;
            buf[n + 2] = x + len * 0.5f;
            buf[n + 3] = y;
            glintN[b] = n + 4;
            if (a > 0.85f && depth > 0.3f) {
                flarePts[flares++] = x;
                flarePts[flares++] = y;
            }
        }
        for (int b = 0; b < 3; b++) {
            hairLines(c, glintLines[b], glintN[b], 0f, dp(1.4f) + b * dp(0.5f), 0xFFF2FAFF, 90 + 70 * b);
        }
        if (flares > 0) {
            glintPaint.setColor(0xFFF2FAFF);
            glintPaint.setStrokeWidth(dp(3.6f));
            glintPaint.setAlpha(220);
            c.drawPoints(flarePts, 0, flares, glintPaint);
        }
    }

    // =============================================================================================
    // Boats
    // =============================================================================================

    /**
     * 0 at the catch, 1 at the finish. Games set this from the pulse meter each frame so the oars
     * sweep with the actual drive instead of a free-running animation.
     */
    private float stroke;

    /**
     * For a game that draws its own wake trails, puddles and bow wave (Race): skips this
     * renderer's wake, stern churn, puddles, bow wave and catch splash so they do not double up.
     */
    void setGameDrawsWakes(boolean drawsOwn) {
        gameDrawsWakes = drawsOwn;
    }

    void setStrokePhase(float phase) {
        stroke = Math.max(0f, Math.min(1f, phase));
    }

    private void buildHull(float cx, float cy, float half, float beam) {
        hull.rewind();
        hull.moveTo(cx + half, cy);
        hull.quadTo(cx + half * 0.55f, cy - beam, cx - half * 0.2f, cy - beam);
        hull.lineTo(cx - half * 0.8f, cy - beam * 0.6f);
        hull.quadTo(cx - half, cy, cx - half * 0.8f, cy + beam * 0.6f);
        hull.lineTo(cx - half * 0.2f, cy + beam);
        hull.quadTo(cx + half * 0.55f, cy + beam, cx + half, cy);
        hull.close();
    }

    /** Finds this boat's slot from last frame, or takes a free (or the stalest) one. */
    private int slotFor(int color, float length, boolean ghost, float cx, float cy) {
        int key = (color & 0x00FFFFFF) ^ (Math.round(length) * 0x01000193) ^ (ghost ? 0x5BD1E995 : 0);
        int best = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < SLOTS; i++) {
            if (!slotLive[i] || slotKey[i] != key || slotFrame[i] == frame || clock - slotClock[i] > 1f) {
                continue;
            }
            float d = Math.abs(slotX[i] - cx) + Math.abs(slotY[i] - cy);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best >= 0 && bestD < length * 4f) {
            return best;
        }
        // A new boat: a dead slot, else the one seen longest ago.
        int pick = -1;
        float oldest = Float.MAX_VALUE;
        for (int i = 0; i < SLOTS; i++) {
            if (!slotLive[i]) {
                pick = i;
                break;
            }
            if (slotFrame[i] != frame && slotClock[i] < oldest) {
                oldest = slotClock[i];
                pick = i;
            }
        }
        if (pick < 0) {
            pick = 0;
        }
        slotLive[pick] = true;
        slotKey[pick] = key;
        slotPrev[pick] = stroke;
        slotClock[pick] = clock;
        slotStill[pick] = 0f;
        slotDrive[pick] = false;
        slotDist[pick] = 0.0;
        splashAge[pick] = -1f;
        for (int p = 0; p < PUDS; p++) {
            pudAge[pick * PUDS + p] = -1f;
        }
        return pick;
    }

    /** Oar tip x relative to the hull centre at stroke s - the same geometry drawBoat draws. */
    private static float tipRelX(float s, float length) {
        double a = Math.toRadians(55 - 95 * s);
        return -length * 0.025f + (float) Math.sin(a) * length * 0.46f;
    }

    /** Oar tip y offset outboard of the centreline, before the side sign. */
    private static float tipRelY(float s, float length) {
        double a = Math.toRadians(55 - 95 * s);
        return length * 0.121f + (float) Math.cos(a) * 0.55f * length * 0.46f;
    }

    /**
     * Draws a boat pointing right.
     *
     * @param cx     centre x of the hull
     * @param cy     waterline y
     * @param length hull length in px
     * @param color  hull colour
     * @param speed  m/s, drives wake length and rower lean
     * @param ghost  draw translucent
     */
    void drawBoat(Canvas c, float cx, float cy, float length, int color, float speed,
                  boolean ghost) {
        float half = length / 2f;
        float beam = length * 0.11f;
        int alpha = ghost ? 120 : 255;
        int opaque = color | 0xFF000000;
        float s = stroke;

        // ---- This boat's memory: drive or recovery, catch and finish events, water travelled.
        int slot = slotFor(color, length, ghost, cx, cy);
        float sdt = Math.max(0f, Math.min(0.1f, clock - slotClock[slot]));
        slotClock[slot] = clock;
        slotFrame[slot] = frame;
        slotX[slot] = cx;
        slotY[slot] = cy;
        slotDist[slot] += Math.max(0f, speed) * ppm * sdt;
        float ds = s - slotPrev[slot];
        slotPrev[slot] = s;
        boolean wasDrive = slotDrive[slot];
        if (Math.abs(ds) < 0.0008f) {
            slotStill[slot] += sdt;
        } else {
            slotStill[slot] = 0f;
            // A margin either way, so a little jitter in the phase cannot flip the state (and drop
            // a puddle mid-drive). Real drives move ~0.02 a frame, recoveries ~0.01.
            if (ds > 0.003f) {
                slotDrive[slot] = true;
            } else if (ds < -0.003f) {
                slotDrive[slot] = false;
            }
        }
        boolean rest = slotStill[slot] > 0.6f;
        if (rest) {
            slotDrive[slot] = false;
        }
        boolean drive = slotDrive[slot];
        if (drive && !wasDrive && s < 0.35f) {
            // The catch: both blades go in with a splash, left in the water where they went in.
            splashAge[slot] = 0f;
            splashX[slot] = tipRelX(s, length);
            splashYL[slot] = -tipRelY(s, length);
            splashYR[slot] = tipRelY(s, length);
            splashDist[slot] = slotDist[slot];
            splashSeed[slot] += 7;
        } else if (!drive && wasDrive && s > 0.55f) {
            // The finish: the blades come out and leave their puddles behind.
            int p = slot * PUDS + pudNext[slot];
            pudNext[slot] = (pudNext[slot] + 1) % PUDS;
            pudAge[p] = 0f;
            pudX[p] = tipRelX(s, length);
            pudYL[p] = -tipRelY(s, length);
            pudYR[p] = tipRelY(s, length);
            pudDist[p] = slotDist[slot];
            pudStr[p] = 0.6f + 0.4f * clamp01(speed / 4f);
        }
        for (int p = slot * PUDS; p < slot * PUDS + PUDS; p++) {
            if (pudAge[p] >= 0f) {
                pudAge[p] += sdt;
            }
        }
        if (splashAge[slot] >= 0f) {
            splashAge[slot] += sdt;
            if (splashAge[slot] > 0.6f) {
                splashAge[slot] = -1f;
            }
        }
        float drivePulse = drive ? (float) Math.sin(Math.PI * s) : 0f;
        double dist = slotDist[slot];

        ensureShared();
        BoatSet set = setFor(color, length, ghost);
        float k = set != null ? length / set.ref : 1f;

        // ---- Water level: shadow, wake, puddles, bow wave.
        // Contact shadow on the water, cast away from the sky; it opens up as the bow lifts.
        float shX = cx + beam * 0.3f;
        float shY = cy + beam * (0.7f + 0.35f * drivePulse);
        if (set != null) {
            drawCell(c, set, C_SHADOW, shX, shY, k);
        } else {
            paintShadow(c, shX, shY, half, beam, ghost ? 38 : 85);
        }

        if (!gameDrawsWakes) {
            drawWake(c, slot, cx, cy, length, half, beam, speed, alpha, drivePulse, dist);
            drawPuddles(c, slot, cx, cy, beam, alpha, dist);
            drawBowWave(c, cx, cy, length, half, beam, speed, alpha, drivePulse);
        }

        // ---- Hull, pitched a touch bow-up on the drive about the stern.
        c.save();
        c.rotate(-1.4f * drivePulse, cx - half * 0.8f, cy);
        if (set != null) {
            drawCell(c, set, C_HULL, cx, cy, k);
        } else {
            paintHull(c, cx, cy, half, beam, opaque, alpha);
        }
        c.restore();

        // ---- Oar geometry (unchanged: PaceBoatGame.tipX/tipY replicate it). +x toward the bow,
        // blade bow-side at the catch and swept to the stern through the drive.
        float riggerX = cx - half * 0.05f;
        pose(s, length);

        // Blade state from the slot: buried and square on the drive; on the recovery it feathers
        // straight after the finish, lifts clear, and squares again just before the catch.
        boolean inWater = drive && s > 0.02f && s < 0.985f;
        float square;
        float lift;
        if (inWater) {
            square = 1f;
            lift = 0f;
        } else if (rest) {
            square = 0f;
            lift = 0f;
        } else {
            square = Math.max(clamp01((0.26f - s) / 0.16f), clamp01((s - 0.94f) / 0.05f));
            lift = clamp01((0.985f - s) / 0.1f) * clamp01((s - 0.03f) / 0.12f);
        }
        float liftPx = lift * length * 0.024f;

        // Cockpit opening under the sculler, and both riggers (nothing drawn between them and the
        // near oar reaches their pixels, so drawing the near one here is identical).
        if (set != null) {
            drawCell(c, set, C_DECK, riggerX, cy, k);
        } else {
            paintDeck(c, riggerX, cy, beam, opaque, alpha);
        }

        // The far oar (top of the screen) goes under the sculler, the near one over.
        drawOar(c, set, k, -1, cy, riggerX, beam, s, inWater, square, liftPx, opaque, alpha);
        int pi = set != null ? Math.round(s * (set.poses - 1)) : 0;
        if (set != null) {
            drawCell(c, set, C_POSE + pi, riggerX, cy, k);
        } else {
            paintBody(c, riggerX, cy, length, beam, opaque, alpha);
        }
        drawOar(c, set, k, 1, cy, riggerX, beam, s, inWater, square, liftPx, opaque, alpha);
        if (set != null) {
            drawCell(c, set, C_POSE + set.poses + pi, riggerX, cy, k);
        } else {
            paintArm(c, 1, riggerX, cy, beam, length, alpha);
        }

        if (!gameDrawsWakes) {
            drawCatchSplash(c, slot, cx, cy, length, beam, alpha, dist);
        }
    }

    /**
     * The sculler at stroke {@code s}, in a three-quarter view: x along the boat from the rigger, z up
     * the screen. Drive: legs, then back, then arms; the recovery reverses it, which these windows do
     * automatically as s runs back down from 1. Also the oar direction the arms reach along.
     */
    private void pose(float s, float length) {
        double angle = Math.toRadians(55 - 95 * s);
        float ux = (float) Math.sin(angle);
        float uy = (float) Math.cos(angle);
        float ulen = (float) Math.hypot(ux, uy);
        ux /= ulen;
        uy /= ulen;
        // The 0.55 is foreshortening across the boat, applied after normalising (3.25.0 history).
        pUx = ux;
        pUy = uy * 0.55f;
        pShaft = length * 0.46f;
        pInboard = pShaft * 0.32f;
        float legs = smooth(s / 0.62f);
        float swing = smooth((s - 0.2f) / 0.65f);
        pArms = smooth((s - 0.6f) / 0.4f);
        pFeetX = -length * 0.17f;
        pHipX = length * (0.005f + 0.10f * legs);
        pHipZ = length * 0.012f;
        float legLen = length * 0.145f;
        float halfD = (pHipX - pFeetX) * 0.5f;
        pKneeZ = pHipZ + (float) Math.sqrt(Math.max(0f, legLen * legLen - halfD * halfD));
        pKneeX = (pHipX + pFeetX) * 0.5f;
        double lean = Math.toRadians(-25 + 49 * swing);   // + toward the bow: layback
        pLeanDeg = (float) Math.toDegrees(lean);
        float torso = length * 0.125f;
        pSinL = (float) Math.sin(lean);
        pCosL = (float) Math.cos(lean);
        pShX = pHipX + torso * pSinL;
        pShZ = pHipZ + torso * pCosL;
        pHeadR = length * 0.042f;
        pHeadX = pHipX + (torso + pHeadR * 1.15f) * pSinL;
        pHeadZ = pHipZ + (torso + pHeadR * 1.15f) * pCosL;
    }

    /** Shoulder, elbow and hand of one arm for the current pose; the elbow flares at the finish. */
    private void armJoints(int side, float rx, float cy, float beam, float length) {
        float handX = rx - pUx * pInboard;
        float handY = cy + side * beam * 1.1f - side * pUy * pInboard;
        aSx = rx + pShX;
        aSy = cy - pShZ + side * beam * 0.32f;
        aEx = (aSx + handX) * 0.5f + length * 0.025f * pArms;
        aEy = (aSy + handY) * 0.5f + side * beam * (0.15f + 0.65f * pArms) - length * 0.02f * pArms;
        aHx = handX;
        aHy = handY;
    }

    // ---- The parts, drawn live (fallback) or into an atlas (bake). Each sets every paint it uses.

    private void paintShadow(Canvas c, float x, float y, float half, float beam, int a) {
        hullPaint.setColor(0xFF020A12);
        hullPaint.setAlpha(a);
        c.save();
        c.translate(x, y);
        c.scale(half, beam);
        c.drawPath(unitHull, hullPaint);
        c.restore();
    }

    /** Hull, shade, bow deck, splash box, lit gunwale and outline, unpitched. */
    private void paintHull(Canvas c, float cx, float cy, float half, float beam, int opaque, int alpha) {
        buildHull(cx, cy, half, beam);
        c.save();
        c.translate(cx, cy);
        c.scale(half, beam);
        hullPaint.setColor(opaque);
        hullPaint.setAlpha(alpha);
        c.drawPath(unitHull, hullPaint);
        shadePaint.setShader(hullShade);
        shadePaint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        shadePaint.setAlpha(alpha);
        c.drawPath(unitHull, shadePaint);
        // Bow deck, lighter, with its V splash box drawn below.
        hullPaint.setColor(mix(opaque, 0xFFFFFFFF, 0.42f));
        hullPaint.setAlpha(alpha * 200 / 255);
        c.drawPath(unitDeck, hullPaint);
        c.restore();
        wakePaint.setStyle(Paint.Style.STROKE);
        wakePaint.setColor(mix(opaque, 0xFF000000, 0.55f));
        wakePaint.setAlpha(alpha);
        wakePaint.setStrokeWidth(Math.max(dp(1f), beam * 0.12f));
        c.drawLine(cx + half * 0.34f, cy - beam * 0.6f, cx + half * 0.42f, cy, wakePaint);
        c.drawLine(cx + half * 0.42f, cy, cx + half * 0.34f, cy + beam * 0.6f, wakePaint);
        c.drawLine(cx + half * 0.42f, cy, cx + half * 0.9f, cy, wakePaint);
        // Lit gunwale along the sky side, and a dark outline to separate it from the water.
        gunwale.rewind();
        gunwale.moveTo(cx + half * 0.96f, cy - beam * 0.06f);
        gunwale.quadTo(cx + half * 0.55f, cy - beam * 0.9f, cx - half * 0.2f, cy - beam * 0.9f);
        gunwale.lineTo(cx - half * 0.78f, cy - beam * 0.52f);
        hullEdge.setColor(mix(opaque, 0xFFFFFFFF, 0.7f));
        hullEdge.setAlpha(alpha * 230 / 255);
        hullEdge.setStrokeWidth(Math.max(dp(1.2f), beam * 0.11f));
        c.drawPath(gunwale, hullEdge);
        hullEdge.setColor(mix(opaque, 0xFF05080D, 0.7f));
        hullEdge.setAlpha(alpha);
        hullEdge.setStrokeWidth(dp(1.3f));
        c.drawPath(hull, hullEdge);
    }

    /** Cockpit opening and both riggers (a wishbone from the hull out to each pin). */
    private void paintDeck(Canvas c, float rx, float cy, float beam, int opaque, int alpha) {
        hullPaint.setColor(mix(opaque, 0xFF05080D, 0.62f));
        hullPaint.setAlpha(alpha);
        rect.set(rx - beam * 1.75f, cy - beam * 0.5f, rx + beam * 1.9f, cy + beam * 0.5f);
        c.drawRoundRect(rect, beam * 0.5f, beam * 0.5f, hullPaint);
        oarPaint.setColor(0xFFB8C2CC);
        oarPaint.setAlpha(alpha);
        oarPaint.setStrokeWidth(Math.max(dp(1f), beam * 0.13f));
        for (int side = -1; side <= 1; side += 2) {
            float pivotY = cy + side * beam * 1.1f;
            c.drawLine(rx - beam * 0.55f, cy + side * beam * 0.5f, rx, pivotY, oarPaint);
            c.drawLine(rx + beam * 0.55f, cy + side * beam * 0.5f, rx, pivotY, oarPaint);
        }
    }

    /**
     * The blade in its own frame (already translated to the neck and turned along the shaft): a
     * spoon in the crew colour with a dark rim, a white club band near the tip and a soft sheen.
     */
    private void paintBlade(Canvas c, float bladeLen, float bw, float rim, int opaque, int alpha) {
        bladePaint.setStyle(Paint.Style.FILL);
        c.save();
        c.translate(-rim * 0.5f, 0f);
        c.scale(bladeLen + rim * 1.5f, bw + rim * 2f);
        bladePaint.setColor(mix(opaque, 0xFF05080D, 0.6f));
        bladePaint.setAlpha(alpha);
        c.drawPath(unitBlade, bladePaint);
        c.restore();
        c.save();
        c.scale(bladeLen, bw);
        bladePaint.setColor(opaque);
        bladePaint.setAlpha(alpha);
        c.drawPath(unitBlade, bladePaint);
        bladePaint.setColor(0xFFF4F7FB);
        bladePaint.setAlpha(alpha * 220 / 255);
        c.drawRect(0.68f, -0.45f, 0.8f, 0.45f, bladePaint);
        bladePaint.setColor(0xFFFFFFFF);
        bladePaint.setAlpha(alpha * 70 / 255);
        c.drawRect(0.1f, -0.36f, 0.66f, -0.14f, bladePaint);
        c.restore();
    }

    /** A lifted blade's shadow on the water, in the blade's frame. */
    private void paintBladeShadow(Canvas c, float bladeLen, float bws, int alpha) {
        bladePaint.setStyle(Paint.Style.FILL);
        c.save();
        c.scale(bladeLen, bws);
        bladePaint.setColor(0xFF020A12);
        bladePaint.setAlpha(alpha * 70 / 255);
        c.drawPath(unitBlade, bladePaint);
        c.restore();
    }

    /** Far leg, far arm, torso, head and near leg for the current pose; rx is the rigger. */
    private void paintBody(Canvas c, float rx, float cy, float length, float beam, int opaque, int alpha) {
        float hipX = rx + pHipX;
        float kneeX = rx + pKneeX;
        float feetX = rx + pFeetX;
        float shX = rx + pShX;
        float torso = length * 0.125f;
        int kit = mix(opaque, 0xFFFFFFFF, 0.58f);
        int kitDark = mix(opaque, 0xFF05080D, 0.55f);
        // Legs: knees rising at the catch and flattening through the drive. The far leg goes
        // behind the body, the near one over it, so at the catch the knees sit in front of the chest.
        drawLeg(c, -1, cy, beam, length, hipX, pHipZ, kneeX, pKneeZ, feetX, alpha);
        // Far arm, behind the torso.
        paintArm(c, -1, rx, cy, beam, length, alpha);
        // Torso: a dark outline under the singlet so it reads against any hull colour.
        rowerPaint.setStyle(Paint.Style.STROKE);
        rowerPaint.setColor(kitDark);
        rowerPaint.setAlpha(alpha);
        rowerPaint.setStrokeWidth(length * 0.082f);
        c.drawLine(hipX, cy - pHipZ, shX, cy - pShZ, rowerPaint);
        rowerPaint.setColor(kit);
        rowerPaint.setAlpha(alpha);
        rowerPaint.setStrokeWidth(length * 0.066f);
        c.drawLine(hipX, cy - pHipZ, shX, cy - pShZ, rowerPaint);
        // Crew-colour band across the singlet.
        rowerPaint.setColor(opaque);
        rowerPaint.setAlpha(alpha);
        rowerPaint.setStrokeWidth(length * 0.03f);
        c.drawLine(hipX + torso * 0.35f * pSinL, cy - pHipZ - torso * 0.35f * pCosL,
                hipX + torso * 0.62f * pSinL, cy - pHipZ - torso * 0.62f * pCosL, rowerPaint);
        // Head: face, then a cap in the crew colour turned with the lean.
        float hx = rx + pHeadX;
        float hy = cy - pHeadZ;
        float headR = pHeadR;
        rowerPaint.setStyle(Paint.Style.FILL);
        rowerPaint.setColor(kitDark);
        rowerPaint.setAlpha(alpha);
        c.drawCircle(hx, hy, headR * 1.14f, rowerPaint);
        rowerPaint.setColor(0xFFE8B888);
        rowerPaint.setAlpha(alpha);
        c.drawCircle(hx, hy, headR, rowerPaint);
        rowerPaint.setColor(mix(opaque, 0xFFFFFFFF, 0.25f));
        rowerPaint.setAlpha(alpha);
        rect.set(hx - headR, hy - headR, hx + headR, hy + headR);
        c.drawArc(rect, 180f + pLeanDeg, 180f, true, rowerPaint);
        // Peak of the cap, pointing to the stern (the way the sculler faces).
        rowerPaint.setStyle(Paint.Style.STROKE);
        rowerPaint.setStrokeWidth(headR * 0.45f);
        float fx = -pCosL;          // facing the stern, turned with the lean
        float fy = -pSinL;
        c.drawLine(hx + (fx * 0.5f + pSinL * 0.4f) * headR, hy + (fy * 0.5f - pCosL * 0.4f) * headR,
                hx + (fx * 1.5f + pSinL * 0.25f) * headR, hy + (fy * 1.5f - pCosL * 0.25f) * headR, rowerPaint);
        drawLeg(c, 1, cy, beam, length, hipX, pHipZ, kneeX, pKneeZ, feetX, alpha);
    }

    private void drawLeg(Canvas c, int side, float cy, float beam, float length, float hipX, float hipZ,
                         float kneeX, float kneeZ, float feetX, int alpha) {
        float yo = side * beam * 0.22f;
        rowerPaint.setStyle(Paint.Style.STROKE);
        rowerPaint.setStrokeWidth(length * 0.042f);
        rowerPaint.setColor(side < 0 ? 0xFF141D2B : 0xFF2A3D59);
        rowerPaint.setAlpha(alpha);
        float hy = cy + yo - hipZ;
        float ky = cy + yo - kneeZ;
        float fy = cy + yo - length * 0.01f;
        c.drawLine(hipX, hy, kneeX, ky, rowerPaint);
        c.drawLine(kneeX, ky, feetX, fy, rowerPaint);
    }

    /** Upper arm and forearm from the shoulder to the oar handle, for the current pose. */
    private void paintArm(Canvas c, int side, float rx, float cy, float beam, float length, int alpha) {
        armJoints(side, rx, cy, beam, length);
        rowerPaint.setStyle(Paint.Style.STROKE);
        rowerPaint.setStrokeWidth(length * 0.03f);
        rowerPaint.setColor(side < 0 ? 0xFFB98B5E : 0xFFE2B27E);
        rowerPaint.setAlpha(alpha);
        c.drawLine(aSx, aSy, aEx, aEy, rowerPaint);
        c.drawLine(aEx, aEy, aHx, aHy, rowerPaint);
    }

    /**
     * One oar (its rigger is in the deck): blade shadow when lifted, shaft from the handle through the
     * pin, pin, blade, and the bite in the water on the drive. From the atlas when {@code set} is
     * given, else live.
     */
    private void drawOar(Canvas c, BoatSet set, float k, int side, float cy, float riggerX, float beam,
                         float s, boolean inWater, float square, float liftPx, int opaque, int alpha) {
        float ux = pUx;
        float uy = pUy;
        float shaft = pShaft;
        float inboard = pInboard;
        float pivotY = cy + side * beam * 1.1f;
        float tipX = riggerX + ux * shaft;
        float tipY = pivotY + side * uy * shaft;
        float neckX = riggerX + ux * shaft * 0.72f;
        float neckY = pivotY + side * uy * shaft * 0.72f;
        float handleX = riggerX - ux * inboard;
        float handleY = pivotY - side * uy * inboard;

        // Blade: a spoon in the crew colour, squared in the water, feathered (edge-on) out of it,
        // and on the recovery lifted clear with its shadow left on the water below.
        float bladeLen = shaft * 0.3f;
        float bw = beam * (0.34f + 0.61f * square);
        float deg = (float) Math.toDegrees(Math.atan2(tipY - neckY, tipX - neckX));
        float rim = Math.max(dp(1f), beam * 0.08f);
        if (liftPx > dp(0.6f)) {
            c.save();
            c.translate(neckX + liftPx * 0.4f, neckY + liftPx * 0.5f);
            c.rotate(deg);
            if (set != null) {
                c.scale(k, k * Math.max(bw, beam * 0.5f) / (beam * 0.5f));
                drawCell(c, set, C_BSHADOW, 0f, 0f, 1f);
            } else {
                paintBladeShadow(c, bladeLen, Math.max(bw, beam * 0.5f), alpha);
            }
            c.restore();
        }
        // Shaft, handle through the pin out to the (lifted) blade neck.
        float shaftW = Math.max(dp(1.5f), beam * 0.2f);
        if (set != null && barTex != null) {
            drawBar(c, handleX, handleY, neckX, neckY - liftPx, shaftW, 0xFFE8E3D3, alpha);
        } else {
            oarPaint.setColor(0xFFE8E3D3);
            oarPaint.setAlpha(alpha);
            oarPaint.setStrokeWidth(shaftW);
            c.drawLine(handleX, handleY, neckX, neckY - liftPx, oarPaint);
        }
        oarPaint.setColor(0xFF2A333F);
        oarPaint.setAlpha(alpha);
        oarPaint.setStrokeWidth(shaftW);
        c.drawPoint(riggerX, pivotY, oarPaint);

        c.save();
        c.translate(neckX, neckY - liftPx);
        c.rotate(deg);
        if (set != null) {
            int v = Math.round(square * (BLADE_VARIANTS - 1));
            float sqV = v / (float) (BLADE_VARIANTS - 1);
            c.scale(k, k * (0.34f + 0.61f * square) / (0.34f + 0.61f * sqV));
            drawCell(c, set, C_BLADE + v, 0f, 0f, 1f);
        } else {
            paintBlade(c, bladeLen, bw, rim, opaque, alpha);
        }
        c.restore();

        if (inWater) {
            // The blade buried and pulling: white water heaped round it and a ring spreading.
            float bite = 1f - Math.abs(0.5f - s) * 1.4f;
            wakePaint.setStyle(Paint.Style.STROKE);
            wakePaint.setColor(0xFFE6F1FA);
            wakePaint.setAlpha((int) (170 * bite) * alpha / 255);
            if (set != null && capTex != null) {
                // The same round-ended band as the stroked line, from a mask: cheap under any camera.
                float hw = beam * 0.3f;
                maskPaint.setColor(0xFFE6F1FA);
                maskPaint.setAlpha((int) (170 * bite) * alpha / 255);
                drawCapsule(c, tipX - beam * 0.55f - hw, tipY - hw, tipX + beam * 0.35f + hw, tipY + hw);
            } else {
                wakePaint.setStrokeWidth(beam * 0.6f);
                c.drawLine(tipX - beam * 0.55f, tipY, tipX + beam * 0.35f, tipY, wakePaint);
            }
            float pr = beam * (0.8f + 1.0f * s);
            wakePaint.setStrokeWidth(Math.max(dp(1.2f), beam * 0.13f));
            wakePaint.setAlpha((int) (60 * bite) * alpha / 255);
            c.drawOval(tipX - pr, tipY - pr * 0.4f, tipX + pr, tipY + pr * 0.4f, wakePaint);
        }
    }

    /**
     * The wake, round 2. Foam is irregular, so nothing here is a row of equal dots:
     * <ul>
     *   <li>a soft fan of disturbed water;</li>
     *   <li>each arm one thin tapered band, white at the stern and gone well before its end;</li>
     *   <li>a sparse scatter of flecks on the arms - mixed sizes, uneven spacing, some clumped,
     *   some missing - anchored to the water so they stream back at the boat's speed;</li>
     *   <li>bright churn only right behind the transom, fading fast.</li>
     * </ul>
     * Length goes with speed squared, so an easy boat leaves a visibly shorter wake.
     */
    private void drawWake(Canvas c, int slot, float cx, float cy, float length, float half, float beam,
                          float speed, int alpha, float drivePulse, double dist) {
        float wakeLen = Math.min(length * 1.35f, dp(8f) + speed * speed * dp(6f));
        if (wakeLen <= dp(10f)) {
            return;
        }
        float strength = Math.min(1f, speed / 4f);
        float sternX = cx - half * 0.7f;
        if (wakeTex != null) {
            // Fan and both arms baked together in unit space; one stretched blit.
            float sx = (WAKE_TW - 4) / 1f;
            float sy = (WAKE_TH - 4) / (2f * WAKE_Y);
            float uy = WAKE_Y + 2f / sy;
            dst.set(sternX + (-1f - 2f / sx) * wakeLen, cy - uy * beam,
                    sternX + (2f / sx) * wakeLen, cy + uy * beam);
            spritePaint.setAlpha(Math.round(strength * alpha));
            c.drawBitmap(wakeTex, null, dst, spritePaint);
            spritePaint.setAlpha(255);
        } else {
            c.save();
            c.translate(sternX, cy);
            c.scale(wakeLen, beam);
            shadePaint.setShader(fanShade);
            shadePaint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
            shadePaint.setAlpha((int) (strength * 140) * alpha / 255);
            c.drawPath(unitFan, shadePaint);
            // The two arms: the same band, mirrored by the sign of the y scale.
            shadePaint.setShader(armShade);
            shadePaint.setColor(0xFFFFFFFF);
            shadePaint.setAlpha((int) (strength * 210) * alpha / 255);
            c.drawPath(unitArm, shadePaint);
            c.scale(1f, -1f);
            c.drawPath(unitArm, shadePaint);
            shadePaint.setShader(hullShade);
            c.restore();
        }

        // Flecks: candidate slots along each arm, anchored to the water; a hash decides whether
        // a slot has foam at all, how big, how far off the line, and whether it is a clump.
        foamN[0] = 0;
        foamN[1] = 0;
        foamN[2] = 0;
        foamN[3] = 0;
        int slots = 13;
        float spacing = wakeLen / slots;
        double travel = dist / spacing;
        long base = (long) Math.floor(travel);
        float fr = (float) (travel - base);
        for (int i = 0; i < slots; i++) {
            float f = (i + fr) / slots;
            int id = (int) (i - base) + slot * 1009;
            for (int side = -1; side <= 1; side += 2) {
                int key = id * 2 + (side > 0 ? 1 : 0);
                float h0 = hash01(key * 7919 + 3);
                if (h0 < 0.48f) {
                    continue;                                   // a gap in the foam
                }
                float h1 = hash01(key * 104729 + 5);
                float h2 = hash01(key * 1299709 + 7);
                float h3 = hash01(key * 15485863 + 9);
                float ff = clamp01(f + (h1 - 0.5f) / slots * 1.3f);
                float x = sternX - ff * wakeLen;
                float y = cy + side * beam * (0.45f + 2.3f * ff + (h2 - 0.5f) * (0.25f + 0.9f * ff));
                int bucket = (ff < 0.42f ? 0 : 2) + (h3 > 0.62f ? 1 : 0);
                addFoamTo(bucket, x, y);
                if (h0 > 0.86f) {
                    // A clump: two more close by, a little behind.
                    addFoamTo(bucket ^ 1, x - spacing * 0.3f, y + side * beam * 0.22f);
                    addFoamTo(bucket, x - spacing * 0.55f, y - side * beam * 0.15f);
                }
            }
        }
        wakePaint.setStyle(Paint.Style.STROKE);
        wakePaint.setColor(0xFFDCEBF7);
        for (int b = 0; b < 4; b++) {
            if (foamN[b] == 0) {
                continue;
            }
            boolean far = b >= 2;
            boolean large = (b & 1) == 1;
            wakePaint.setStrokeWidth(beam * (large ? 0.42f : 0.2f) * (far ? 1.3f : 1f));
            int a = far ? (large ? 30 : 48) : (large ? 80 : 115);
            wakePaint.setAlpha((int) (strength * a) * alpha / 255);
            c.drawPoints(foam[b], 0, foamN[b], wakePaint);
        }

        // Stern churn: white water boiling right behind the transom, uneven blobs, gone fast.
        int boil = 6;
        float tl = length * (0.2f + 0.12f * drivePulse) * (0.5f + 0.5f * strength);
        float sp2 = tl / boil;
        double t2 = dist / sp2;
        long b2 = (long) Math.floor(t2);
        float fr2 = (float) (t2 - b2);
        wakePaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < boil; i++) {
            float f = (i + fr2) / boil;
            int id = (int) (i - b2) + slot * 31;
            float h = hash01(id * 7907 + 1);
            float y = cy + (float) Math.sin(clock * 6f + id * 1.7f) * beam * 0.3f * f + (h - 0.5f) * beam * 0.3f;
            float r = beam * (0.18f + 0.26f * h) * (1f - 0.35f * f);
            float fade = (1f - f) * (1f - f);
            wakePaint.setColor(f < 0.3f ? 0xFFFFFFFF : 0xFFE2EEF8);
            wakePaint.setAlpha((int) (strength * (190 + 40 * drivePulse) * fade) * alpha / 255);
            c.drawCircle(sternX + beam * 0.2f - f * tl, y, r, wakePaint);
        }
        wakePaint.setStyle(Paint.Style.STROKE);
    }

    private void addFoamTo(int b, float x, float y) {
        int n = foamN[b];
        if (n + 2 > FOAM * 2) {
            return;
        }
        foam[b][n] = x;
        foam[b][n + 1] = y;
        foamN[b] = n + 2;
    }

    /** The puddles each finish leaves: a dark turning hollow with one faint lit edge. */
    private void drawPuddles(Canvas c, int slot, float cx, float cy, float beam, int alpha, double dist) {
        for (int p = 0; p < PUDS; p++) {
            int k = slot * PUDS + p;
            if (pudAge[k] < 0f) {
                continue;
            }
            float life = pudAge[k] / 5.5f;
            if (life >= 1f) {
                pudAge[k] = -1f;
                continue;
            }
            float x = (float) (cx + pudX[k] - (dist - pudDist[k]));
            float r = beam * (0.6f + 1.4f * (float) Math.sqrt(life)) * pudStr[k];
            float fade = 1f - life;
            for (int side = -1; side <= 1; side += 2) {
                float y = cy + (side < 0 ? pudYL[k] : pudYR[k]);
                float turn = side * clock * 160f + p * 70f;
                if (pudTex != null) {
                    // Hollow, turning arm and lit rim from the sheet: nearest size and angle.
                    float q = r / beam;
                    int v = q < 0.67f ? 0 : q < 1.16f ? 1 : 2;
                    int j = (int) Math.round(wrap(turn, 360.0) / (360.0 / PUD_ANGLES)) % PUD_ANGLES;
                    float sc = r / (PUD_Q[v] * pudBeam);
                    int w = pudCellW[v];
                    int h = pudCellH[v];
                    src.set(j * w, pudCellY[v], j * w + w, pudCellY[v] + h);
                    dst.set(x + pudLx[v] * sc, y + pudLy[v] * sc, x + (pudLx[v] + w) * sc, y + (pudLy[v] + h) * sc);
                    spritePaint.setAlpha(Math.round(fade * alpha));
                    c.drawBitmap(pudTex, src, dst, spritePaint);
                    spritePaint.setAlpha(255);
                    continue;
                }
                // A dark hollow where the blade turned the water over...
                wakePaint.setStyle(Paint.Style.FILL);
                wakePaint.setColor(0xFF04111E);
                wakePaint.setAlpha((int) (135 * fade) * alpha / 255);
                c.drawOval(x - r * 0.9f, y - r * 0.38f, x + r * 0.9f, y + r * 0.38f, wakePaint);
                // ...turning: a darker spiral arm inside it, opposite ways on the two sides...
                wakePaint.setStyle(Paint.Style.STROKE);
                wakePaint.setStrokeWidth(Math.max(dp(1.6f), beam * 0.2f));
                wakePaint.setColor(0xFF010810);
                wakePaint.setAlpha((int) (150 * fade) * alpha / 255);
                rect.set(x - r * 0.55f, y - r * 0.24f, x + r * 0.55f, y + r * 0.24f);
                c.drawArc(rect, turn, 230f, false, wakePaint);
                // ...and one faint lit edge where it meets the surface.
                wakePaint.setStrokeWidth(Math.max(dp(1f), beam * 0.1f));
                wakePaint.setColor(0xFFDCEBF7);
                wakePaint.setAlpha((int) (55 * fade) * alpha / 255);
                c.drawOval(x - r, y - r * 0.42f, x + r, y + r * 0.42f, wakePaint);
            }
        }
        wakePaint.setStyle(Paint.Style.STROKE);
    }

    /** A moustache of white water off the stem: wider and higher with speed, kicked on the drive. */
    private void drawBowWave(Canvas c, float cx, float cy, float length, float half, float beam, float speed,
                             int alpha, float drivePulse) {
        float sp = clamp01(speed / 4f);
        if (sp < 0.1f) {
            return;
        }
        float kick = 0.7f + 0.7f * drivePulse;
        float bowX = cx + half * 0.97f;
        wakePaint.setStyle(Paint.Style.STROKE);
        wakePaint.setColor(0xFFEAF4FB);
        wakePaint.setStrokeWidth(Math.max(dp(1.5f), beam * 0.2f * sp));
        wakePaint.setAlpha((int) (210 * sp) * alpha / 255);
        // Butt caps: the inner end is under the hull and the outer under the drop, and a butt-capped
        // line is a cheap rect where a round cap is a tessellated path.
        wakePaint.setStrokeCap(Paint.Cap.BUTT);
        int n = 0;
        for (int side = -1; side <= 1; side += 2) {
            float ex = bowX - length * (0.09f + 0.08f * sp * kick);
            float ey = cy + side * beam * (1.0f + 0.8f * sp * kick);
            c.drawLine(bowX - length * 0.02f, cy + side * beam * 0.15f, ex, ey, wakePaint);
            dropPts[n++] = ex;
            dropPts[n++] = ey;
        }
        wakePaint.setStrokeCap(Paint.Cap.ROUND);
        wakePaint.setStrokeWidth(beam * (0.35f + 0.25f * sp * kick));
        wakePaint.setAlpha((int) (150 * sp) * alpha / 255);
        c.drawPoints(dropPts, 0, n, wakePaint);
    }

    /** White water thrown up as the blades go in: droplets on arcs and a ring, left in the water. */
    private void drawCatchSplash(Canvas c, int slot, float cx, float cy, float length, float beam, int alpha,
                                 double dist) {
        float age = splashAge[slot];
        if (age < 0f) {
            return;
        }
        float u = clamp01(age / 0.6f);
        float x0 = (float) (cx + splashX[slot] - (dist - splashDist[slot]));
        int n = 0;
        for (int side = -1; side <= 1; side += 2) {
            float y0 = cy + (side < 0 ? splashYL[slot] : splashYR[slot]);
            for (int j = 0; j < 8; j++) {
                int key = splashSeed[slot] * 131 + j * 17 + side * 5 + slot * 7919;
                float dx = (hash01(key) - 0.5f) * 2f;
                float dy = (hash01(key + 1) - 0.5f) * 2f;
                float hz = 0.5f + 0.5f * hash01(key + 2);
                dropPts[n++] = x0 + dx * length * 0.07f * u;
                dropPts[n++] = y0 + dy * beam * 1.1f * u - 4f * u * (1f - u) * length * 0.06f * hz;
            }
        }
        float fade = 1f - u;
        wakePaint.setStyle(Paint.Style.STROKE);
        wakePaint.setColor(0xFFF4FAFF);
        wakePaint.setStrokeWidth(Math.max(dp(2f), beam * 0.22f) * (1f - 0.4f * u));
        wakePaint.setAlpha((int) (240 * fade) * alpha / 255);
        c.drawPoints(dropPts, 0, n, wakePaint);
        float r = beam * (0.5f + 1.6f * u);
        wakePaint.setStrokeWidth(Math.max(dp(1.4f), beam * 0.15f));
        wakePaint.setAlpha((int) (100 * fade) * alpha / 255);
        for (int side = -1; side <= 1; side += 2) {
            float y0 = cy + (side < 0 ? splashYL[slot] : splashYR[slot]);
            c.drawOval(x0 - r, y0 - r * 0.4f, x0 + r, y0 + r * 0.4f, wakePaint);
        }
    }

    // =============================================================================================
    // Sprites (3.29.0)
    // =============================================================================================

    /** One atlas cell at its anchor, scaled by {@code k}. */
    private void drawCell(Canvas c, BoatSet set, int cell, float ax, float ay, float k) {
        int o = cell * 4;
        int cx = set.cell[o];
        int cy = set.cell[o + 1];
        int w = set.cell[o + 2];
        int h = set.cell[o + 3];
        float lx = set.local[cell * 2];
        float ly = set.local[cell * 2 + 1];
        src.set(cx, cy, cx + w, cy + h);
        dst.set(ax + lx * k, ay + ly * k, ax + (lx + w) * k, ay + (ly + h) * k);
        c.drawBitmap(set.atlas, src, dst, spritePaint);
    }

    /** A straight bar of {@code width} from one point to another, from the shared mask. */
    private void drawBar(Canvas c, float x0, float y0, float x1, float y1, float width, int colour, int alpha) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.5f) {
            return;
        }
        maskPaint.setColor(colour);
        maskPaint.setAlpha(alpha);
        c.save();
        c.translate(x0, y0);
        c.rotate((float) Math.toDegrees(Math.atan2(dy, dx)));
        float ex = len / BAR_CORE_X;
        float hh = width * 0.5f * (BAR_H / BAR_CORE_Y);
        dst.set(-ex, -hh, len + ex, hh);
        c.drawBitmap(barTex, null, dst, maskPaint);
        c.restore();
    }

    /** The round-ended band from the shared mask, its core filling the given box; colour from maskPaint. */
    private void drawCapsule(Canvas c, float x0, float y0, float x1, float y1) {
        float ex = (x1 - x0) * ((CAP_W - CAP_CORE_X) * 0.5f) / CAP_CORE_X;
        float ey = (y1 - y0) * ((CAP_H - CAP_CORE_Y) * 0.5f) / CAP_CORE_Y;
        dst.set(x0 - ex, y0 - ey, x1 + ex, y1 + ey);
        c.drawBitmap(capTex, null, dst, maskPaint);
    }

    /** Bakes the small shared sprites once. On failure each part falls back to live drawing. */
    private void ensureShared() {
        if (sharedTried) {
            return;
        }
        sharedTried = true;
        try {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            // Shaft mask: a hard-edged core, so bilinear filtering gives exactly a one-texel AA ramp.
            Bitmap bar = Bitmap.createBitmap(BAR_W, BAR_H, Bitmap.Config.ALPHA_8);
            Canvas bc = new Canvas(bar);
            Paint solid = new Paint();
            solid.setColor(0xFFFFFFFF);
            bc.drawRect(1f, 2f, BAR_W - 1f, BAR_H - 2f, solid);
            barTex = bar;

            Bitmap cap = Bitmap.createBitmap(CAP_W, CAP_H, Bitmap.Config.ALPHA_8);
            bc.setBitmap(cap);
            p.setColor(0xFFFFFFFF);
            float cpx = (CAP_W - CAP_CORE_X) * 0.5f;
            float cpy = (CAP_H - CAP_CORE_Y) * 0.5f;
            bc.drawRoundRect(cpx, cpy, CAP_W - cpx, CAP_H - cpy, CAP_CORE_Y * 0.5f, CAP_CORE_Y * 0.5f, p);
            capTex = cap;

            // Wake: the fan at 140 and both arms at 210, as drawWake laid them, in unit space.
            Bitmap wake = Bitmap.createBitmap(WAKE_TW, WAKE_TH, Bitmap.Config.ARGB_8888);
            bc.setBitmap(wake);
            float sx = (WAKE_TW - 4) / 1f;
            float sy = (WAKE_TH - 4) / (2f * WAKE_Y);
            bc.save();
            bc.translate(2f + sx, 2f + WAKE_Y * sy);
            bc.scale(sx, sy);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
            p.setShader(fanShade);
            p.setAlpha(140);
            bc.drawPath(unitFan, p);
            p.setShader(armShade);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(210);
            bc.drawPath(unitArm, p);
            bc.scale(1f, -1f);
            bc.drawPath(unitArm, p);
            bc.restore();
            p.setShader(null);
            wakeTex = wake;

            pudTex = bakePuddles(bc, p);
            bc.setBitmap(null);
        } catch (OutOfMemoryError | RuntimeException e) {
            barTex = null;
            capTex = null;
            wakeTex = null;
            pudTex = null;
        }
    }

    /**
     * The puddle sheet: three sizes (the arm and rim widths are fixed against the beam, so they read
     * thicker on a small puddle) by 24 turns of the arm, each cell the hollow, the turning arm and the
     * lit rim exactly as drawPuddles drew them at full strength.
     */
    private Bitmap bakePuddles(Canvas bc, Paint p) {
        pudBeam = dp(17f);
        float wa = Math.max(dp(1.6f), pudBeam * 0.2f);
        float wr = Math.max(dp(1f), pudBeam * 0.1f);
        int width = 0;
        int y = 0;
        for (int v = 0; v < PUD_Q.length; v++) {
            float r = PUD_Q[v] * pudBeam;
            pudLx[v] = -(r + wr * 0.5f + 3f);
            pudLy[v] = -(r * 0.42f + wr * 0.5f + 3f);
            pudCellW[v] = (int) Math.ceil(-2f * pudLx[v]);
            pudCellH[v] = (int) Math.ceil(-2f * pudLy[v]);
            pudCellY[v] = y;
            y += pudCellH[v];
            width = Math.max(width, pudCellW[v] * PUD_ANGLES);
        }
        Bitmap bm = Bitmap.createBitmap(width, y, Bitmap.Config.ARGB_8888);
        bc.setBitmap(bm);
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int v = 0; v < PUD_Q.length; v++) {
            float r = PUD_Q[v] * pudBeam;
            for (int j = 0; j < PUD_ANGLES; j++) {
                float x = j * pudCellW[v] - pudLx[v];
                float yc = pudCellY[v] - pudLy[v];
                bc.save();
                bc.clipRect(j * pudCellW[v], pudCellY[v], (j + 1) * pudCellW[v], pudCellY[v] + pudCellH[v]);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF04111E);
                p.setAlpha(135);
                bc.drawOval(x - r * 0.9f, yc - r * 0.38f, x + r * 0.9f, yc + r * 0.38f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(wa);
                p.setColor(0xFF010810);
                p.setAlpha(150);
                rect.set(x - r * 0.55f, yc - r * 0.24f, x + r * 0.55f, yc + r * 0.24f);
                bc.drawArc(rect, j * (360f / PUD_ANGLES), 230f, false, p);
                p.setStrokeWidth(wr);
                p.setColor(0xFFDCEBF7);
                p.setAlpha(55);
                bc.drawOval(x - r, yc - r * 0.42f, x + r, yc + r * 0.42f, p);
                bc.restore();
            }
        }
        return bm;
    }

    /**
     * This boat's atlas, baked now if it has none or its size has moved well outside the one it has.
     * At most one bake a frame; a boat that has to wait is drawn from its old atlas, scaled, or live.
     */
    private BoatSet setFor(int color, float length, boolean ghost) {
        if (spritesFailed || length < dp(24f)) {
            return null;
        }
        int found = -1;
        int free = -1;
        int lru = -1;
        for (int i = 0; i < SETS; i++) {
            BoatSet s = sets[i];
            if (s == null) {
                if (free < 0) {
                    free = i;
                }
                continue;
            }
            if (s.color == color && s.ghost == ghost) {
                found = i;
                break;
            }
            if (s.lastFrame != frame && (lru < 0 || s.lastFrame < sets[lru].lastFrame)) {
                lru = i;
            }
        }
        float cap = dp(300f);
        BoatSet have = found >= 0 ? sets[found] : null;
        if (have != null) {
            boolean fits = (length >= have.ref * 0.72f && length <= have.ref * 1.1f)
                    || (have.ref >= cap && length > have.ref);
            if (fits || bakesThisFrame > 0) {
                have.lastFrame = frame;
                return have;
            }
        } else if (bakesThisFrame > 0) {
            return null;
        }
        int at = found >= 0 ? found : free >= 0 ? free : lru;
        if (at < 0) {
            return null;   // every atlas is in use this frame: draw live
        }
        float ref = have == null || length < have.ref ? Math.min(cap, length) : Math.min(cap, length * 1.08f);
        bakesThisFrame++;
        try {
            BoatSet s = bakeSet(color, ghost, ref);
            s.lastFrame = frame;
            sets[at] = s;
            return s;
        } catch (OutOfMemoryError | RuntimeException e) {
            spritesFailed = true;
            for (int i = 0; i < SETS; i++) {
                sets[i] = null;
            }
            return null;
        }
    }

    private static void setLocal(BoatSet s, int cell, float x0, float y0, float x1, float y1) {
        s.local[cell * 2] = x0;
        s.local[cell * 2 + 1] = y0;
        s.cell[cell * 4 + 2] = Math.max(1, (int) Math.ceil(x1 - x0));
        s.cell[cell * 4 + 3] = Math.max(1, (int) Math.ceil(y1 - y0));
    }

    private static void grow(RectF b, float x, float y, float r) {
        b.left = Math.min(b.left, x - r);
        b.top = Math.min(b.top, y - r);
        b.right = Math.max(b.right, x + r);
        b.bottom = Math.max(b.bottom, y + r);
    }

    /** Bounds of the body cell and the near-arm cell over every baked pose, rigger-relative. */
    private void poseBounds(float length, float beam, int poses) {
        bodyB.set(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
        armB.set(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
        float lw = length * 0.042f * 0.5f;
        float tw = length * 0.082f * 0.5f;
        float aw = length * 0.03f * 0.5f;
        for (int i = 0; i < poses; i++) {
            pose(i / (poses - 1f), length);
            for (int side = -1; side <= 1; side += 2) {
                float yo = side * beam * 0.22f;
                grow(bodyB, pHipX, yo - pHipZ, lw);
                grow(bodyB, pKneeX, yo - pKneeZ, lw);
                grow(bodyB, pFeetX, yo - length * 0.01f, lw);
            }
            grow(bodyB, pHipX, -pHipZ, tw);
            grow(bodyB, pShX, -pShZ, tw);
            float hx = pHeadX;
            float hy = -pHeadZ;
            float hr = pHeadR;
            grow(bodyB, hx, hy, hr * 1.14f);
            grow(bodyB, hx + (-pCosL * 1.5f + pSinL * 0.25f) * hr, hy + (-pSinL * 1.5f - pCosL * 0.25f) * hr,
                    hr * 0.225f);
            armJoints(-1, 0f, 0f, beam, length);
            grow(bodyB, aSx, aSy, aw);
            grow(bodyB, aEx, aEy, aw);
            grow(bodyB, aHx, aHy, aw);
            armJoints(1, 0f, 0f, beam, length);
            grow(armB, aSx, aSy, aw);
            grow(armB, aEx, aEy, aw);
            grow(armB, aHx, aHy, aw);
        }
    }

    /**
     * Bakes one boat's atlas at length {@code ref}: every part drawn by the same code as the live
     * path, at the ghost alpha if a ghost, into its own padded, clipped cell.
     */
    private BoatSet bakeSet(int color, boolean ghost, float ref) {
        BoatSet s = new BoatSet();
        s.color = color;
        s.ghost = ghost;
        s.ref = ref;
        s.poses = POSES;
        int cells = C_POSE + 2 * POSES;
        s.cell = new int[cells * 4];
        s.local = new float[cells * 2];
        float half = ref / 2f;
        float beam = ref * 0.11f;
        int alpha = ghost ? 120 : 255;
        int opaque = color | 0xFF000000;
        float pad = 3f;

        setLocal(s, C_SHADOW, -half - pad, -beam - pad, half + pad, beam + pad);
        float edge = Math.max(dp(1.3f), Math.max(dp(1.2f), beam * 0.11f)) + pad;
        setLocal(s, C_HULL, -half - edge, -beam - edge, half + edge, beam + edge);
        float rw = Math.max(dp(1f), beam * 0.13f);
        setLocal(s, C_DECK, -beam * 1.75f - rw - pad, -beam * 1.1f - rw - pad,
                beam * 1.9f + rw + pad, beam * 1.1f + rw + pad);
        float bladeLen = ref * 0.46f * 0.3f;
        float rim = Math.max(dp(1f), beam * 0.08f);
        for (int v = 0; v < BLADE_VARIANTS; v++) {
            float bw = beam * (0.34f + 0.61f * v / (BLADE_VARIANTS - 1f));
            float l2 = bladeLen + rim * 1.5f;
            float w2 = bw + rim * 2f;
            setLocal(s, C_BLADE + v, -rim * 0.5f - 0.05f * l2 - pad, -0.48f * w2 - pad,
                    -rim * 0.5f + 1.07f * l2 + pad, 0.48f * w2 + pad);
        }
        setLocal(s, C_BSHADOW, -0.05f * bladeLen - pad, -0.24f * beam - pad, 1.07f * bladeLen + pad, 0.24f * beam + pad);
        poseBounds(ref, beam, POSES);
        for (int i = 0; i < POSES; i++) {
            setLocal(s, C_POSE + i, bodyB.left - pad, bodyB.top - pad, bodyB.right + pad, bodyB.bottom + pad);
            setLocal(s, C_POSE + POSES + i, armB.left - pad, armB.top - pad, armB.right + pad, armB.bottom + pad);
        }

        // Shelf-pack into a roughly square atlas.
        long area = 0;
        int widest = 0;
        for (int i = 0; i < cells; i++) {
            area += (long) s.cell[i * 4 + 2] * s.cell[i * 4 + 3];
            widest = Math.max(widest, s.cell[i * 4 + 2]);
        }
        int maxW = Math.max(widest, (int) Math.ceil(Math.sqrt(area) * 1.15));
        int x = 0;
        int y = 0;
        int shelf = 0;
        int atlasW = 0;
        for (int i = 0; i < cells; i++) {
            int w = s.cell[i * 4 + 2];
            int h = s.cell[i * 4 + 3];
            if (x > 0 && x + w > maxW) {
                y += shelf;
                x = 0;
                shelf = 0;
            }
            s.cell[i * 4] = x;
            s.cell[i * 4 + 1] = y;
            x += w;
            shelf = Math.max(shelf, h);
            atlasW = Math.max(atlasW, x);
        }
        int atlasH = y + shelf;
        Bitmap atlas = Bitmap.createBitmap(atlasW, atlasH, Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(atlas);

        beginCell(bc, s, C_SHADOW);
        paintShadow(bc, 0f, 0f, half, beam, ghost ? 38 : 85);
        bc.restore();
        beginCell(bc, s, C_HULL);
        paintHull(bc, 0f, 0f, half, beam, opaque, alpha);
        bc.restore();
        beginCell(bc, s, C_DECK);
        paintDeck(bc, 0f, 0f, beam, opaque, alpha);
        bc.restore();
        for (int v = 0; v < BLADE_VARIANTS; v++) {
            beginCell(bc, s, C_BLADE + v);
            paintBlade(bc, bladeLen, beam * (0.34f + 0.61f * v / (BLADE_VARIANTS - 1f)), rim, opaque, alpha);
            bc.restore();
        }
        beginCell(bc, s, C_BSHADOW);
        paintBladeShadow(bc, bladeLen, beam * 0.5f, alpha);
        bc.restore();
        for (int i = 0; i < POSES; i++) {
            pose(i / (POSES - 1f), ref);
            beginCell(bc, s, C_POSE + i);
            paintBody(bc, 0f, 0f, ref, beam, opaque, alpha);
            bc.restore();
            beginCell(bc, s, C_POSE + POSES + i);
            paintArm(bc, 1, 0f, 0f, beam, ref, alpha);
            bc.restore();
        }
        bc.setBitmap(null);
        s.atlas = atlas;
        return s;
    }

    /** Clips the bake canvas to a cell and puts that cell's anchor at the origin. */
    private static void beginCell(Canvas bc, BoatSet s, int cell) {
        int o = cell * 4;
        bc.save();
        bc.clipRect(s.cell[o], s.cell[o + 1], s.cell[o] + s.cell[o + 2], s.cell[o + 1] + s.cell[o + 3]);
        bc.translate(s.cell[o] - s.local[cell * 2], s.cell[o + 1] - s.local[cell * 2 + 1]);
    }
}
