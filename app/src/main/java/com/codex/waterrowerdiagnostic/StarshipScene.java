package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * One chapter's scene in STARSHIP. The campaign (clock, narration, decisions, challenges, doors)
 * lives in {@link StarshipGame}; a scene only builds its art, simulates its set pieces and draws.
 *
 * <p>The rules every scene keeps, because the tablet's GPU is the bottleneck: static layers are
 * built once into bitmaps in {@link #build()} and blitted; nothing is allocated in {@link #step} or
 * {@link #draw}; a gradient shader always gets {@code setColor(0xFFFFFFFF)} first (CLAUDE.md, "a shader
 * draws at the paint's alpha"); and the motion that matters is big - the hero acts on the drive.
 */
abstract class StarshipScene {

    final StarshipGame g;
    int w;
    int h;
    /** Scale: 1 at the tablet's 830 px game height. */
    float u = 1f;
    private boolean built;

    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final RectF rf = new RectF();
    final Rect src = new Rect();
    final Path path = new Path();
    final java.util.Random rnd = new java.util.Random(5);

    StarshipScene(StarshipGame g) {
        this.g = g;
        sp.setStyle(Paint.Style.STROKE);
        sp.setStrokeCap(Paint.Cap.ROUND);
        sp.setStrokeJoin(Paint.Join.ROUND);
    }

    final void ensure(int width, int height) {
        if (built && width == w && height == h) {
            return;
        }
        w = width;
        h = height;
        u = Math.max(0.5f, Math.min(w / 1896f, h / 830f));
        build();
        built = true;
    }

    final void releaseAll() {
        built = false;
        release();
    }

    /** Builds the bitmaps for the current size. */
    abstract void build();

    /** Drops the bitmaps; the scene is rebuilt with {@link #ensure} before it is drawn again. */
    abstract void release();

    /** Resets the simulation for a chapter entered (or resumed) at {@code prog} of the way through. */
    abstract void enter(float prog);

    /** Advances the set pieces. {@code prog} is the chapter's rowing progress, 0..1. */
    abstract void step(float dt, float prog);

    abstract void draw(Canvas c);

    /** The scene's own meters, top right, drawn only while the chapter is in play. */
    void drawHud(Canvas c) {
    }

    /** Bottom of the scene HUD, so the challenge panel can sit under it. */
    float hudBottom() {
        return g.bandHeight() + 8 * u;
    }

    /** Left edge of the scene HUD, top right; callouts keep clear of it. */
    float hudLeft() {
        return w - 14 * u - 440 * u;
    }

    /** Drawn over the scene while it resolves at the chapter's end, {@code t} 0..1. */
    void drawResolve(Canvas c, float t) {
    }

    /** A stroke landed: {@code k} is its power over the rower's typical. */
    void onStroke(double watts, double k) {
    }

    /** The catch, from the paddle's real acceleration: the drive has just begun. */
    void onCatch() {
    }

    /**
     * Mid-drive: the moment the hero ACTS - a gun fires, a pulse goes out, a zap lands. {@code k} is
     * this stroke's power over the rower's typical (live from the paddle, about 0.4..2), so a big
     * pull looks big. Fires once per stroke, with or without pulses (the counter is the fallback).
     */
    void onFire(float k) {
    }

    /**
     * The afterburner, 0..1.3: a drive with nothing to shoot goes to the engines instead of the guns
     * (the rower: "rather than shooting if no enemies, have it boost in propulsion"). It is how the
     * scene LOOKS - plume, lunge, the world rushing past - and it never feeds the score.
     */
    float boost;

    /** Lights the afterburner; (x, y) is the exhaust, where the shock ring and sparks come from. */
    final void afterburn(float k, float x, float y, float popX, float popY) {
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            android.util.Log.d("WAKE-SHOT", "boost k " + Math.round(k * 100) / 100.0);
        }
        float kk = Math.min(1.8f, k);
        boost = Math.min(1.3f, Math.max(boost, 0.5f + 0.5f * kk));
        g.shake.kick((3f + 4f * kk) * u);
        g.ring(x, y, (70f + 60f * kk) * u, 0.4f, 1f, 0xFF8FD8FF);
        g.sparks(x, y, 6 + (int) (5 * kk), 460f * u, 0xFFBFE8FF);
        g.pop("BOOST", popX, popY, 0xFF8FD8FF, kk >= 1.25f ? 36f : 28f);
    }

    /** About 1.2 s from a typical pull: most of the way to the next stroke at 25 spm. */
    final void stepBoost(float dt) {
        boost = Math.max(0f, boost - dt * 0.8f);
    }

    /** A challenge the scene started has been settled. */
    void onEvent(int id, boolean ok) {
    }

    /** Live 0..1.5 reading for a CUSTOM challenge; 1 or more is "making it". */
    float customLive(int id) {
        return 1f;
    }

    boolean customOk(int id) {
        return true;
    }

    int decisions() {
        return 1;
    }

    float decisionAt(int i) {
        return 0.45f;
    }

    /** A leg decision was made; play its set piece. */
    void onDecision(int i, boolean bold) {
    }

    /* ================================================================ helpers ===== */

    static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    static float smooth(float v) {
        v = clamp01(v);
        return v * v * (3f - 2f * v);
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static float hash(int k) {
        int x = k * 0x27d4eb2d;
        x ^= x >>> 15;
        x *= 0x2c1b3c6d;
        x ^= x >>> 12;
        return (x & 0xFFFFFF) / (float) 0x1000000;
    }

    /** Draws {@code bmp} so its top-left is at (x, y), scaled by {@code s}. */
    final void blit(Canvas c, Bitmap bmp, float x, float y, float s) {
        if (bmp == null) {
            return;
        }
        rf.set(x, y, x + bmp.getWidth() * s, y + bmp.getHeight() * s);
        c.drawBitmap(bmp, null, rf, bp);
    }

    /** Draws a horizontally tiling strip scrolled by {@code offset} pixels, top at {@code y}. */
    final void tile(Canvas c, Bitmap bmp, float offset, float y) {
        if (bmp == null) {
            return;
        }
        int bw = bmp.getWidth();
        float x = -(((offset % bw) + bw) % bw);
        while (x < w) {
            c.drawBitmap(bmp, x, y, bp);
            x += bw;
        }
    }

    private static final LightingColorFilter[] DIM = new LightingColorFilter[17];

    /** A cached filter that multiplies a bitmap by grey level {@code step}/16. */
    static LightingColorFilter dim(int step) {
        step = Math.max(0, Math.min(16, step));
        if (DIM[step] == null) {
            int v = Math.min(255, step * 16);
            DIM[step] = new LightingColorFilter(0xFF000000 | (v << 16) | (v << 8) | v, 0);
        }
        return DIM[step];
    }

    /**
     * A flame: three nested ovals (orange, yellow, white core) along -x from (x, y), drawn in the
     * current canvas transform. Three cheap draws instead of a gradient path.
     */
    final void flame(Canvas c, float x, float y, float len, float thick, int outer, int inner) {
        if (len < 2f) {
            return;
        }
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setColor(outer);
        rf.set(x - len, y - thick, x + thick * 0.4f, y + thick);
        c.drawOval(rf, p);
        p.setColor(inner);
        rf.set(x - len * 0.62f, y - thick * 0.6f, x + thick * 0.3f, y + thick * 0.6f);
        c.drawOval(rf, p);
        p.setColor(0xFFFFFFFF);
        rf.set(x - len * 0.3f, y - thick * 0.3f, x + thick * 0.2f, y + thick * 0.3f);
        c.drawOval(rf, p);
    }

    /**
     * A beam: a fat coloured line with a white-hot core, from (x0, y0) to (x1, y1). Two draws.
     */
    final void beam(Canvas c, float x0, float y0, float x1, float y1, float width, int colour) {
        sp.setShader(null);
        sp.setStyle(Paint.Style.STROKE);
        sp.setColor(colour);
        sp.setStrokeWidth(width);
        c.drawLine(x0, y0, x1, y1, sp);
        sp.setColor(0xFFFFFFFF);
        sp.setStrokeWidth(Math.max(1.5f, width * 0.36f));
        c.drawLine(x0, y0, x1, y1, sp);
    }

    /**
     * Writes a jagged lightning bolt from (x0, y0) to (x1, y1) into {@code buf} as line segments for
     * {@link Canvas#drawLines}, starting at {@code n}; returns the new count. {@code seed} re-rolls the
     * jag, so a bolt that is re-seeded a dozen times a second crackles without allocating.
     */
    static int lightning(float[] buf, int n, float x0, float y0, float x1, float y1, int segs, float amp, int seed) {
        float px = x0;
        float py = y0;
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float nx = len > 0 ? -dy / len : 0;
        float ny = len > 0 ? dx / len : 0;
        for (int i = 1; i <= segs && n + 4 <= buf.length; i++) {
            float t = i / (float) segs;
            float off = i == segs ? 0f : (hash(seed * 31 + i * 7) - 0.5f) * 2f * amp * (float) Math.sin(t * Math.PI);
            float qx = x0 + dx * t + nx * off;
            float qy = y0 + dy * t + ny * off;
            buf[n++] = px;
            buf[n++] = py;
            buf[n++] = qx;
            buf[n++] = qy;
            px = qx;
            py = qy;
        }
        return n;
    }

    /** Stars for a backdrop bitmap: mostly faint, a few bright with a cross. */
    static void stars(Canvas c, int w, int h, float yMax, int n, int seed) {
        java.util.Random r = new java.util.Random(seed);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < n; i++) {
            float x = r.nextFloat() * w;
            float y = r.nextFloat() * yMax;
            float big = r.nextFloat();
            int a = 60 + r.nextInt(150);
            int tint = r.nextInt(5) == 0 ? 0xFFD8E0FF : r.nextInt(6) == 0 ? 0xFFFFE4C8 : 0xFFFFFFFF;
            f.setColor((tint & 0x00FFFFFF) | (a << 24));
            float rad = big > 0.97f ? 2.2f : big > 0.85f ? 1.4f : 0.9f;
            c.drawCircle(x, y, rad, f);
            if (big > 0.985f) {
                f.setStrokeWidth(1f);
                f.setColor(0x80FFFFFF);
                c.drawLine(x - 7, y, x + 7, y, f);
                c.drawLine(x, y - 7, x, y + 7, f);
            }
        }
    }

    /* ================================================================ the hero, rowing ===== */

    /**
     * The hero on a rowing frame, side view: legs, then back, then arms on the drive, and the
     * reverse on the recovery, all from {@code phase} (0 catch .. 1 finish). {@code dir} is the way
     * the rower faces (+1 right, -1 left): the feet are on that side. {@code s} is the sitting height
     * in pixels; the figure is drawn about 1.1 s tall from seat to helmet top. Returns nothing; sets
     * {@link #handX}/{@link #handY} so a scene can hang a cable off the handle.
     */
    float handX;
    float handY;
    float seatXOut;

    final void drawRower(Canvas c, float footX, float seatY, float s, float phase, int dir,
                         int suit, int suitDark, int accent) {
        float legs = smooth(phase / 0.6f);
        float swing = smooth((phase - 0.2f) / 0.65f);
        float arms = smooth((phase - 0.58f) / 0.42f);
        // Seat travel: hip close to the feet at the catch, legs long at the finish.
        float hipDist = s * (0.30f + 0.33f * legs);
        float hipX = footX - dir * hipDist;
        float hipY = seatY - s * 0.06f;
        float footY = seatY - s * 0.10f;
        seatXOut = hipX;
        float thigh = s * 0.34f;
        float shin = s * 0.33f;
        // Knee: two-bone solve, knee up.
        float dx = footX - hipX;
        float dy = footY - hipY;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        d = Math.max(Math.abs(thigh - shin) + 1f, Math.min(thigh + shin - 0.5f, d));
        float a = (thigh * thigh - shin * shin + d * d) / (2f * d);
        float hh = (float) Math.sqrt(Math.max(0f, thigh * thigh - a * a));
        float mx = hipX + dx * a / d;
        float my = hipY + dy * a / d;
        // Perpendicular pointing up.
        float px = -dy / d;
        float py = dx / d;
        if (py > 0) {
            px = -px;
            py = -py;
        }
        float kneeX = mx + px * hh;
        float kneeY = my + py * hh;
        // Torso: leaning toward the feet at the catch, past vertical at the finish.
        double lean = Math.toRadians(-28 + 50 * swing);   // positive leans away from the feet
        float torso = s * 0.46f;
        float shX = hipX - dir * (float) Math.sin(lean) * torso;
        float shY = hipY - (float) Math.cos(lean) * torso;
        float headR = s * 0.105f;
        float headX = hipX - dir * (float) Math.sin(lean) * (torso + headR * 1.15f);
        float headY = hipY - (float) Math.cos(lean) * (torso + headR * 1.15f);
        // Handle: out over the shins at the catch, drawn into the ribs at the finish.
        float catchX = footX - dir * s * 0.12f;
        float catchY = footY - s * 0.30f;
        float finX = shX + dir * s * 0.14f;
        float finY = shY + s * 0.22f;
        float drive = clamp01(0.55f * legs + 0.2f * swing + 0.25f * arms);
        handX = lerp(catchX, finX, drive);
        handY = lerp(catchY, finY, drive);
        // Elbow: bends out and down as the arms draw in.
        float ex = (shX + handX) * 0.5f + dir * s * 0.02f * (1f - arms);
        float ey = (shY + handY) * 0.5f + s * (0.04f + 0.12f * arms);

        sp.setShader(null);
        sp.setStyle(Paint.Style.STROKE);
        // Far leg and arm, darker, behind.
        limb(c, hipX, hipY, kneeX - dir * s * 0.03f, kneeY + s * 0.01f, footX - dir * s * 0.03f, footY, s * 0.12f, suitDark);
        limb(c, shX, shY, ex - dir * s * 0.02f, ey, handX - dir * s * 0.02f, handY, s * 0.085f, suitDark);
        // Torso: armour over a dark undersuit.
        sp.setColor(0xFF15181C);
        sp.setStrokeWidth(s * 0.24f);
        c.drawLine(hipX, hipY, shX, shY, sp);
        sp.setColor(suit);
        sp.setStrokeWidth(s * 0.20f);
        c.drawLine(hipX, hipY, shX, shY, sp);
        sp.setColor(accent);
        sp.setStrokeWidth(s * 0.07f);
        c.drawLine(lerp(hipX, shX, 0.45f), lerp(hipY, shY, 0.45f), lerp(hipX, shX, 0.62f), lerp(hipY, shY, 0.62f), sp);
        // Helmet with a visor facing the feet.
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF15181C);
        c.drawCircle(headX, headY, headR * 1.12f, p);
        p.setColor(suit);
        c.drawCircle(headX, headY, headR, p);
        p.setColor(0xFF0E1620);
        float vx = headX + dir * headR * 0.42f;
        rf.set(vx - headR * 0.55f, headY - headR * 0.30f, vx + headR * 0.55f, headY + headR * 0.32f);
        c.drawRoundRect(rf, headR * 0.25f, headR * 0.25f, p);
        p.setColor(0xB06FE8F0);
        rf.set(vx - headR * 0.30f + dir * headR * 0.1f, headY - headR * 0.2f, vx + headR * 0.30f + dir * headR * 0.1f, headY - headR * 0.06f);
        c.drawRoundRect(rf, headR * 0.1f, headR * 0.1f, p);
        // Near leg and arm, over the body.
        limb(c, hipX, hipY, kneeX, kneeY, footX, footY, s * 0.13f, suit);
        limb(c, shX, shY, ex, ey, handX, handY, s * 0.09f, suit);
        // Boots and the handle.
        p.setColor(0xFF20242A);
        rf.set(footX - s * 0.07f, footY - s * 0.05f, footX + s * 0.07f, footY + s * 0.05f);
        c.drawRoundRect(rf, s * 0.03f, s * 0.03f, p);
        sp.setColor(0xFF2A2E34);
        sp.setStrokeWidth(s * 0.05f);
        c.drawLine(handX, handY - s * 0.07f, handX, handY + s * 0.07f, sp);
    }

    private void limb(Canvas c, float x0, float y0, float x1, float y1, float x2, float y2, float width, int colour) {
        sp.setColor(0xFF15181C);
        sp.setStrokeWidth(width * 1.25f);
        c.drawLine(x0, y0, x1, y1, sp);
        c.drawLine(x1, y1, x2, y2, sp);
        sp.setColor(colour);
        sp.setStrokeWidth(width);
        c.drawLine(x0, y0, x1, y1, sp);
        c.drawLine(x1, y1, x2, y2, sp);
    }
}
