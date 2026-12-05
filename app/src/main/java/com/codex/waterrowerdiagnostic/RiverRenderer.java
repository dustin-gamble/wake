package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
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
 *   the course agree. The old ripple rows used a depth "parallax" (0.35-1.2x) the course did not
 *   share, which is part of why the water never read as water going past. Ripples grow and shrink
 *   in place (a living surface) and stretch into streaks the harder you row.</li>
 *   <li><b>Wakes are foam, not lines.</b> Each wake arm is a chain of foam blobs anchored to the
 *   water, so they stream back at the boat's speed, widen and break up into clumps with distance,
 *   and fade. Stern turbulence churns behind the transom and boils harder on the drive.</li>
 *   <li><b>Boats remember their own stroke.</b> drawBoat is called for several boats a frame with no
 *   id, so each is matched to a small slot by colour, length and position. A slot knows whether its
 *   stroke phase is rising (drive) or falling (recovery) - which the phase alone cannot say - so
 *   blades bite only on the drive (they used to be squared and puddling on the recovery too, i.e.
 *   backing down), feather and lift clear of the water on the recovery, splash at the catch, and
 *   leave a pair of spinning puddles behind at every finish that drift astern with the water and
 *   decay.</li>
 *   <li><b>The sculler rows.</b> Drawn in a three-quarter view rising out of the hull: knees come up
 *   at the catch and flatten through the drive, the seat slides, the back swings from forward lean
 *   to layback, elbows flare at the finish - legs, then back, then arms on the drive and the reverse
 *   on the recovery, all from {@code strokePhase}. The bow lifts and the bow wave kicks on the drive.</li>
 * </ul>
 *
 * <p>Contract kept: method signatures, the hull's length and beam for a given {@code length}, the oar
 * geometry (PaceBoatGame replicates it in tipX/tipY for its label no-write zones and splashes), blade
 * direction (bow side at the catch, swept to the stern on the drive), bow pointing +x. The sculler
 * rises at most ~0.23 length above the waterline, inside the oar sweep's own span.
 *
 * <p>Nothing here allocates per frame: gradients are cached, paths are built once in unit space and
 * placed with canvas transforms, and every batch of dashes or foam goes out through preallocated
 * {@code drawLines} / {@code drawPoints} buffers.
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
    private final Path hull = new Path();
    private final Path gunwale = new Path();
    private final RectF rect = new RectF();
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

    RiverRenderer(float density) {
        this.density = density;
        this.ppm = 20f * density;
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeCap(Paint.Cap.ROUND);
        ripplePaint.setColor(Color.parseColor("#2A4A6B"));
        glintPaint.setStyle(Paint.Style.STROKE);
        glintPaint.setStrokeCap(Paint.Cap.ROUND);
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
        drawSwell(c, top, span, width);
        drawRippleField(c, top, span, width, effort);
        drawCatsPaws(c, top, span, width);
        drawRings(c, top, span, width);
        drawGlints(c, top, span, width, effort);
    }

    /**
     * Long, soft swell: broad translucent rolls in perspective, lit on the sky side and shadowed
     * under, anchored to the water so they stream past at the boat's speed.
     */
    private void drawSwell(Canvas c, float top, float span, float width) {
        int rows = 5;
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
     * each anchored to the water. Each one swells and shrinks on its own slow beat, so the surface
     * looks alive at rest, and they stretch into streaks with speed. Four depth buckets, two tones:
     * eight drawLines calls for ~400 dashes.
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
            // Trough first, under and a little below the crest: the side turned from the sky.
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
        ripplePaint.setStrokeWidth(dp(1.6f));
        ripplePaint.setColor(0xFF04121F);
        ripplePaint.setAlpha(130);
        c.drawLines(lines, 0, n, ripplePaint);
        c.save();
        c.translate(0f, -dp(1.4f));
        ripplePaint.setStrokeWidth(dp(1.1f));
        ripplePaint.setColor(0xFFA9D3F2);
        ripplePaint.setAlpha(70);
        c.drawLines(lines, 0, n, ripplePaint);
        c.restore();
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
        glintPaint.setColor(0xFFF2FAFF);
        for (int b = 0; b < 3; b++) {
            if (glintN[b] == 0) {
                continue;
            }
            glintPaint.setStrokeWidth(dp(1.4f) + b * dp(0.5f));
            glintPaint.setAlpha(90 + 70 * b);
            c.drawLines(glintLines[b], 0, glintN[b], glintPaint);
        }
        if (flares > 0) {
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

        buildHull(cx, cy, half, beam);

        // ---- Water level: shadow, wake, puddles, bow wave.
        // Contact shadow on the water, cast away from the sky; it opens up as the bow lifts.
        hullPaint.setColor(0xFF020A12);
        hullPaint.setAlpha(ghost ? 38 : 85);
        c.save();
        c.translate(cx + beam * 0.3f, cy + beam * (0.7f + 0.35f * drivePulse));
        c.scale(half, beam);
        c.drawPath(unitHull, hullPaint);
        c.restore();

        if (!gameDrawsWakes) {
            drawWake(c, slot, cx, cy, length, half, beam, speed, alpha, drivePulse, dist);
            drawPuddles(c, slot, cx, cy, beam, alpha, dist);
            drawBowWave(c, cx, cy, length, half, beam, speed, alpha, drivePulse);
        }

        // ---- Hull, pitched a touch bow-up on the drive about the stern.
        c.save();
        c.rotate(-1.4f * drivePulse, cx - half * 0.8f, cy);
        c.save();
        c.translate(cx, cy);
        c.scale(half, beam);
        hullPaint.setColor(opaque);
        hullPaint.setAlpha(alpha);
        c.drawPath(unitHull, hullPaint);
        shadePaint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        shadePaint.setAlpha(alpha);
        c.drawPath(unitHull, shadePaint);
        // Bow deck, lighter, with its V splash box drawn below.
        hullPaint.setColor(mix(opaque, 0xFFFFFFFF, 0.42f));
        hullPaint.setAlpha(alpha * 200 / 255);
        c.drawPath(unitDeck, hullPaint);
        c.restore();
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
        c.restore();

        // ---- Oar geometry (unchanged: PaceBoatGame.tipX/tipY replicate it). +x toward the bow,
        // blade bow-side at the catch and swept to the stern through the drive. The 0.55 is
        // foreshortening across the boat, applied after normalising (see 3.25.0 history).
        float riggerX = cx - half * 0.05f;
        double angle = Math.toRadians(55 - 95 * s);
        float shaft = length * 0.46f;
        float ux = (float) Math.sin(angle);
        float uy = (float) Math.cos(angle);
        float ulen = (float) Math.hypot(ux, uy);
        ux /= ulen;
        uy /= ulen;
        uy *= 0.55f;
        float inboard = shaft * 0.32f;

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

        // Cockpit opening under the sculler.
        hullPaint.setColor(mix(opaque, 0xFF05080D, 0.62f));
        hullPaint.setAlpha(alpha);
        rect.set(riggerX - beam * 1.75f, cy - beam * 0.5f, riggerX + beam * 1.9f, cy + beam * 0.5f);
        c.drawRoundRect(rect, beam * 0.5f, beam * 0.5f, hullPaint);

        // The far oar (top of the screen) goes under the sculler, the near one over.
        float handleFarX = drawOar(c, -1, cx, cy, riggerX, beam, shaft, inboard, ux, uy, s, inWater,
                square, liftPx, opaque, alpha);
        float handleFarY = oarHandleY;

        // ---- The sculler, in a three-quarter view: x along the boat, z up the screen.
        // Drive: legs, then back, then arms; the recovery reverses it, which these windows do
        // automatically as s runs back down from 1.
        float legs = smooth(s / 0.62f);
        float swing = smooth((s - 0.2f) / 0.65f);
        float arms = smooth((s - 0.6f) / 0.4f);
        float feetX = riggerX - length * 0.17f;
        float hipX = riggerX + length * (0.005f + 0.10f * legs);
        float hipZ = length * 0.012f;
        float legLen = length * 0.145f;
        float halfD = (hipX - feetX) * 0.5f;
        float kneeZ = hipZ + (float) Math.sqrt(Math.max(0f, legLen * legLen - halfD * halfD));
        float kneeX = (hipX + feetX) * 0.5f;
        double lean = Math.toRadians(-25 + 49 * swing);   // + toward the bow: layback
        float torso = length * 0.125f;
        float sinL = (float) Math.sin(lean);
        float cosL = (float) Math.cos(lean);
        float shX = hipX + torso * sinL;
        float shZ = hipZ + torso * cosL;
        float headR = length * 0.042f;
        float headX = hipX + (torso + headR * 1.15f) * sinL;
        float headZ = hipZ + (torso + headR * 1.15f) * cosL;
        int kit = mix(opaque, 0xFFFFFFFF, 0.58f);
        int kitDark = mix(opaque, 0xFF05080D, 0.55f);

        // Legs: knees rising at the catch and flattening through the drive. The far leg goes
        // behind the body, the near one over it, so at the catch the knees sit in front of the chest.
        drawLeg(c, -1, cy, beam, length, hipX, hipZ, kneeX, kneeZ, feetX, alpha);
        // Far arm, behind the torso.
        drawArm(c, -1, shX, cy - shZ, beam, length, handleFarX, handleFarY, arms, alpha);
        // Torso: a dark outline under the singlet so it reads against any hull colour.
        rowerPaint.setColor(kitDark);
        rowerPaint.setAlpha(alpha);
        rowerPaint.setStrokeWidth(length * 0.082f);
        c.drawLine(hipX, cy - hipZ, shX, cy - shZ, rowerPaint);
        rowerPaint.setColor(kit);
        rowerPaint.setAlpha(alpha);
        rowerPaint.setStrokeWidth(length * 0.066f);
        c.drawLine(hipX, cy - hipZ, shX, cy - shZ, rowerPaint);
        // Crew-colour band across the singlet.
        rowerPaint.setColor(opaque);
        rowerPaint.setAlpha(alpha);
        rowerPaint.setStrokeWidth(length * 0.03f);
        c.drawLine(hipX + torso * 0.35f * sinL, cy - hipZ - torso * 0.35f * cosL,
                hipX + torso * 0.62f * sinL, cy - hipZ - torso * 0.62f * cosL, rowerPaint);
        // Head: face, then a cap in the crew colour turned with the lean.
        float hx = headX;
        float hy = cy - headZ;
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
        float leanDeg = (float) Math.toDegrees(lean);
        c.drawArc(rect, 180f + leanDeg, 180f, true, rowerPaint);
        // Peak of the cap, pointing to the stern (the way the sculler faces).
        rowerPaint.setStyle(Paint.Style.STROKE);
        rowerPaint.setStrokeWidth(headR * 0.45f);
        float fx = -cosL;          // facing the stern, turned with the lean
        float fy = -sinL;
        c.drawLine(hx + (fx * 0.5f + sinL * 0.4f) * headR, hy + (fy * 0.5f - cosL * 0.4f) * headR,
                hx + (fx * 1.5f + sinL * 0.25f) * headR, hy + (fy * 1.5f - cosL * 0.25f) * headR, rowerPaint);

        drawLeg(c, 1, cy, beam, length, hipX, hipZ, kneeX, kneeZ, feetX, alpha);
        // The near oar and arm over the body.
        float handleNearX = drawOar(c, 1, cx, cy, riggerX, beam, shaft, inboard, ux, uy, s, inWater,
                square, liftPx, opaque, alpha);
        float handleNearY = oarHandleY;
        drawArm(c, 1, shX, cy - shZ, beam, length, handleNearX, handleNearY, arms, alpha);

        if (!gameDrawsWakes) {
            drawCatchSplash(c, slot, cx, cy, length, beam, alpha, dist);
        }
    }

    /** Set by drawOar: the handle's y, so the arm can reach it. */
    private float oarHandleY;

    /** One oar with its rigger and blade; returns the handle x (y in {@link #oarHandleY}). */
    private float drawOar(Canvas c, int side, float cx, float cy, float riggerX, float beam, float shaft,
                          float inboard, float ux, float uy, float s, boolean inWater, float square,
                          float liftPx, int opaque, int alpha) {
        float pivotY = cy + side * beam * 1.1f;
        float tipX = riggerX + ux * shaft;
        float tipY = pivotY + side * uy * shaft;
        float neckX = riggerX + ux * shaft * 0.72f;
        float neckY = pivotY + side * uy * shaft * 0.72f;
        float handleX = riggerX - ux * inboard;
        float handleY = pivotY - side * uy * inboard;
        oarHandleY = handleY;
        // Rigger: a wishbone from the hull out to the pin.
        oarPaint.setColor(0xFFB8C2CC);
        oarPaint.setAlpha(alpha);
        oarPaint.setStrokeWidth(Math.max(dp(1f), beam * 0.13f));
        c.drawLine(riggerX - beam * 0.55f, cy + side * beam * 0.5f, riggerX, pivotY, oarPaint);
        c.drawLine(riggerX + beam * 0.55f, cy + side * beam * 0.5f, riggerX, pivotY, oarPaint);

        // Blade: a spoon in the crew colour, squared in the water, feathered (edge-on) out of it,
        // and on the recovery lifted clear with its shadow left on the water below.
        float bladeLen = shaft * 0.3f;
        float bw = beam * (0.34f + 0.61f * square);
        float deg = (float) Math.toDegrees(Math.atan2(tipY - neckY, tipX - neckX));
        float rim = Math.max(dp(1f), beam * 0.08f);
        bladePaint.setStyle(Paint.Style.FILL);
        if (liftPx > dp(0.6f)) {
            c.save();
            c.translate(neckX + liftPx * 0.4f, neckY + liftPx * 0.5f);
            c.rotate(deg);
            c.scale(bladeLen, Math.max(bw, beam * 0.5f));
            bladePaint.setColor(0xFF020A12);
            bladePaint.setAlpha(alpha * 70 / 255);
            c.drawPath(unitBlade, bladePaint);
            c.restore();
        }
        // Shaft, handle through the pin out to the (lifted) blade neck.
        oarPaint.setColor(0xFFE8E3D3);
        oarPaint.setAlpha(alpha);
        oarPaint.setStrokeWidth(Math.max(dp(1.5f), beam * 0.2f));
        c.drawLine(handleX, handleY, neckX, neckY - liftPx, oarPaint);
        oarPaint.setColor(0xFF2A333F);
        oarPaint.setAlpha(alpha);
        c.drawPoint(riggerX, pivotY, oarPaint);

        c.save();
        c.translate(neckX, neckY - liftPx);
        c.rotate(deg);
        c.save();
        c.translate(-rim * 0.5f, 0f);
        c.scale(bladeLen + rim * 1.5f, bw + rim * 2f);
        bladePaint.setColor(mix(opaque, 0xFF05080D, 0.6f));
        bladePaint.setAlpha(alpha);
        c.drawPath(unitBlade, bladePaint);
        c.restore();
        c.scale(bladeLen, bw);
        bladePaint.setColor(opaque);
        bladePaint.setAlpha(alpha);
        c.drawPath(unitBlade, bladePaint);
        // A white club band near the tip, and a soft sheen on the sky side.
        bladePaint.setColor(0xFFF4F7FB);
        bladePaint.setAlpha(alpha * 220 / 255);
        c.drawRect(0.68f, -0.45f, 0.8f, 0.45f, bladePaint);
        bladePaint.setColor(0xFFFFFFFF);
        bladePaint.setAlpha(alpha * 70 / 255);
        c.drawRect(0.1f, -0.36f, 0.66f, -0.14f, bladePaint);
        c.restore();

        if (inWater) {
            // The blade buried and pulling: white water heaped round it and a ring spreading.
            float bite = 1f - Math.abs(0.5f - s) * 1.4f;
            wakePaint.setColor(0xFFE6F1FA);
            wakePaint.setAlpha((int) (170 * bite) * alpha / 255);
            wakePaint.setStrokeWidth(beam * 0.6f);
            c.drawLine(tipX - beam * 0.55f, tipY, tipX + beam * 0.35f, tipY, wakePaint);
            float pr = beam * (0.8f + 1.0f * s);
            wakePaint.setStrokeWidth(Math.max(dp(1.2f), beam * 0.13f));
            wakePaint.setAlpha((int) (60 * bite) * alpha / 255);
            c.drawOval(tipX - pr, tipY - pr * 0.4f, tipX + pr, tipY + pr * 0.4f, wakePaint);
        }
        return handleX;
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

    /** Upper arm and forearm from the shoulder to the handle; the elbow flares out at the finish. */
    private void drawArm(Canvas c, int side, float shX, float shY, float beam, float length,
                         float handX, float handY, float arms, int alpha) {
        float sx = shX;
        float sy = shY + side * beam * 0.32f;
        float ex = (sx + handX) * 0.5f + length * 0.025f * arms;
        float ey = (sy + handY) * 0.5f + side * beam * (0.15f + 0.65f * arms) - length * 0.02f * arms;
        rowerPaint.setStyle(Paint.Style.STROKE);
        rowerPaint.setStrokeWidth(length * 0.03f);
        rowerPaint.setColor(side < 0 ? 0xFFB98B5E : 0xFFE2B27E);
        rowerPaint.setAlpha(alpha);
        c.drawLine(sx, sy, ex, ey, rowerPaint);
        c.drawLine(ex, ey, handX, handY, rowerPaint);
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
                c.drawArc(rect, side * clock * 160f + p * 70f, 230f, false, wakePaint);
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
        wakePaint.setColor(0xFFEAF4FB);
        wakePaint.setStrokeWidth(Math.max(dp(1.5f), beam * 0.2f * sp));
        wakePaint.setAlpha((int) (210 * sp) * alpha / 255);
        int n = 0;
        for (int side = -1; side <= 1; side += 2) {
            float ex = bowX - length * (0.09f + 0.08f * sp * kick);
            float ey = cy + side * beam * (1.0f + 0.8f * sp * kick);
            c.drawLine(bowX - length * 0.02f, cy + side * beam * 0.15f, ex, ey, wakePaint);
            dropPts[n++] = ex;
            dropPts[n++] = ey;
        }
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
}
