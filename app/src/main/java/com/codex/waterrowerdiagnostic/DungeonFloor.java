package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * One floor of FLOORFALL - one chapter of the campaign. A floor owns its scene: the cached
 * backdrop bitmap, its world, its hero pose and its story beats. The game owns the clock, the
 * narration, the decisions, the HUD and the transitions, and calls in here.
 *
 * <p>GPU rules, because the tablet's GPU is the bottleneck (46 ms frames in Zombie Run against a
 * 2 ms render): the far scenery is painted ONCE into {@link #back} and blitted; the per-frame scene
 * is rects, circles, round-capped lines and a few tiny paths. No saveLayer, no blur, no shadow
 * layers, no xfermodes, no full-screen gradient per frame.
 */
abstract class DungeonFloor {

    final DungeonGame g;
    final int index;
    int w;
    int h;
    /** Scene unit: 1 at the tablet's 830 px game height. */
    float u = 1f;
    Bitmap back;

    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint bmp = new Paint();
    final RectF rf = new RectF();
    final Path path = new Path();

    DungeonFloor(DungeonGame g, int index) {
        this.g = g;
        this.index = index;
        ln.setStyle(Paint.Style.STROKE);
        ln.setStrokeCap(Paint.Cap.ROUND);
        ln.setStrokeJoin(Paint.Join.ROUND);
        bmp.setFilterBitmap(false);
    }

    /** Called every frame; rebuilds the cached layers only when the size changes. */
    final void size(int width, int height) {
        if (width == w && height == h && back != null) {
            return;
        }
        w = width;
        h = height;
        u = h / 830f;
        release();
        onSize();
        back = Bitmap.createBitmap(Math.max(1, backWidth()), Math.max(1, backHeight()), Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(back);
        paintBackdrop(bc, back.getWidth(), back.getHeight());
        buildExtra();
    }

    int backWidth() {
        return w;
    }

    int backHeight() {
        return h;
    }

    /** Lay out sizes before the backdrop is painted. */
    void onSize() {
    }

    /** Any other cached bitmaps. */
    void buildExtra() {
    }

    void release() {
        if (back != null) {
            back.recycle();
            back = null;
        }
        releaseExtra();
    }

    void releaseExtra() {
    }

    abstract void paintBackdrop(Canvas bc, int bw, int bh);

    /** Enter the floor at {@code sec} rowing seconds in (0 for a fresh floor, more on resume). */
    abstract void enter(double sec);

    /** World update. {@code dt} is zero during hit-stop. {@code sec} is the floor's rowing clock. */
    abstract void step(float dt, double sec);

    /** The whole scene, back to front, hero included. No HUD. */
    abstract void draw(Canvas c);

    /** The swing reached its hitting point on a drive. {@code power} is the stroke's power over usual. */
    void onSwing(float power) {
    }

    /** The catch: the stroke phase has just started rising. */
    void onCatch() {
    }

    /** A stroke was measured (watts in the monitor's units). */
    void onStrokeLanded(double watts, float rel) {
    }

    // ---- decisions (one per floor) ----

    double decisionAt() {
        return 0.5;
    }

    abstract String decisionTitle();

    abstract String boldLabel();

    abstract String boldHint();

    abstract String safeLabel();

    abstract String safeHint();

    void onDecisionStart() {
    }

    void onDecision(boolean bold) {
    }

    /** What HOSTILE talks about when nothing else is happening. */
    int ambientCategory() {
        return DungeonLines.AMBIENT;
    }

    /** Multiplies the live viewer count - the ratings war overrides it. */
    float viewerFactor() {
        return 1f;
    }

    /** Metres of gap, for the {G} token. */
    float gapMetres() {
        return 0f;
    }

    /** Where the floor wants the hero for transitions (feet). */
    float heroX() {
        return w * 0.3f;
    }

    // ---- shared drawing helpers ----

    /** A horizontally repeating bitmap scrolled by {@code offset} pixels (positive scrolls left). */
    void tile(Canvas c, Bitmap b, float offset, float y) {
        int bw = b.getWidth();
        float x = -(((offset % bw) + bw) % bw);
        c.drawBitmap(b, x, y, bmp);
        if (x + bw < w) {
            c.drawBitmap(b, x + bw, y, bmp);
        }
    }

    /** Vertical gradient fill into a bitmap canvas - only ever used while building a backdrop. */
    void gradient(Canvas bc, float l, float t, float r, float b, int top, int bottom) {
        Paint gp = new Paint();
        gp.setDither(true);
        gp.setShader(new LinearGradient(0, t, 0, b, top, bottom, Shader.TileMode.CLAMP));
        bc.drawRect(l, t, r, b, gp);
    }

    void rect(Canvas c, float l, float t, float r, float b, int colour) {
        p.setColor(colour);
        c.drawRect(l, t, r, b, p);
    }

    void rrect(Canvas c, float l, float t, float r, float b, float rad, int colour) {
        p.setColor(colour);
        rf.set(l, t, r, b);
        c.drawRoundRect(rf, rad, rad, p);
    }

    void circle(Canvas c, float x, float y, float rad, int colour) {
        p.setColor(colour);
        c.drawCircle(x, y, rad, p);
    }

    void oval(Canvas c, float l, float t, float r, float b, int colour) {
        p.setColor(colour);
        rf.set(l, t, r, b);
        c.drawOval(rf, p);
    }

    void line(Canvas c, float x1, float y1, float x2, float y2, float width, int colour) {
        ln.setColor(colour);
        ln.setStrokeWidth(width);
        c.drawLine(x1, y1, x2, y2, ln);
    }

    /** Deterministic noise in [0,1) for scenery placement. */
    static float hash(int k) {
        int x = k * 0x27d4eb2d;
        x ^= x >>> 15;
        x *= 0x2c1b3c6d;
        x ^= x >>> 12;
        return (x & 0xFFFFFF) / (float) 0x1000000;
    }

    static float clamp01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    static float smooth(float t) {
        t = clamp01(t);
        return t * t * (3 - 2 * t);
    }
}
