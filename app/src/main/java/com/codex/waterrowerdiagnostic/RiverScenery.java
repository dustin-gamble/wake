package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Race-course dressing shared by the river games: a far bank with trees and a crowd, lane buoys,
 * distance boards and a finish line. Everything scrolls with the player's metres, so passing
 * scenery is itself a speed readout. Allocates nothing per frame.
 *
 * <p>3.25.0 graphics pass: the bank recedes. Hazy hills at the back barely move, a softer treeline
 * in front of them, then the near trees with a trunk and a lit canopy, striped marquees, a sunlit
 * grass bank and a crowd of people rather than coloured bars - legs, shirts, heads, the odd boater
 * hat and umbrella - with a back row fading into the haze. The bank's reflection lies in the water
 * just below the waterline. Each far layer is one path fill, so the depth costs only a few draws.
 *
 * <p>3.27.0 animation pass. Three tree layers at three parallax rates (distant line, a mid row of
 * rounded crowns, the near trees) and every crown sways in the wind. The crowd is bigger and drawn
 * from a sprite atlas built once - a dozen people in three poses (arms down, one arm waving, both
 * up), plain and hazed - so ~100 people are ~100 bitmap blits of one texture, which the renderer
 * batches, instead of ~500 primitive draws. When {@code cheer} is up they jump, pump their arms and
 * a Mexican wave runs along the bank; when it is quiet someone still waves now and then. Flags
 * flutter as cloth (two travelling curves), boathouses stand between the marquees, the bank's
 * reflection is broken into wobbling bands, buoys bob, sway and ring the water, boards rock on their
 * posts, and a shimmer runs down the finish line.
 */
final class RiverScenery {

    private static final int[] SHIRTS = {0xFFF0655D, 0xFFF0B132, 0xFF6F8CFF, 0xFFFFFFFF, 0xFF35D0BA, 0xFFB48CFF};
    private static final int[] TROUSERS = {0xFF243042, 0xFF34507A, 0xFF3B3B3B, 0xFFCFC6B0};
    /** The colour the far layers fade toward: the haze between you and the bank. */
    private static final int HAZE = 0xFF7F97AE;

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path ridge = new Path();
    /** Grass bank and the reflection band, rebuilt only when the bank moves on screen. */
    private LinearGradient grassShader;
    private LinearGradient reflectShader;
    private LinearGradient ridgeShader;
    private float shaderBottom = Float.NaN;
    private float shaderTop = Float.NaN;
    /** Reused for the chop rows; grown only when the view gets wider. */
    private float[] lines = new float[0];

    /** Skin tones for the crowd. */
    private static final int[] SKINS = {0xFFF1C27D, 0xFF8D5524, 0xFFE0AC69, 0xFFC68642, 0xFFF5D3B3};
    private static final int[] HAIR = {0xFF2B1D14, 0xFF6B4A2B, 0xFFD9B56A, 0xFF1A1A1A};
    /** Crowd atlas: VARIANTS people x POSES poses per row; row 0 plain, row 1 hazed (back row). */
    private static final int VARIANTS = 12;
    private static final int POSES = 3;
    private Bitmap atlas;
    private int cellW;
    private int cellH;
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** The last scene time a caller gave us, for drawBoard which is not given one. */
    private double lastTime;

    RiverScenery(float density) {
        this.density = density;
    }

    private float dp(float v) {
        return v * density;
    }

    /** Linear blend of two colours; {@code t} 0 gives {@code a}. Keeps a's alpha. */
    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return (a & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    private static int withAlpha(int argb, int alpha) {
        return (argb & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    /** Builds the crowd atlas once. One bitmap, a few KB; never touched again. */
    private void ensureAtlas() {
        if (atlas != null) {
            return;
        }
        cellW = (int) Math.ceil(dp(18f));
        cellH = (int) Math.ceil(dp(36f));
        atlas = Bitmap.createBitmap(cellW * VARIANTS * POSES, cellH * 2, Bitmap.Config.ARGB_8888);
        Canvas ac = new Canvas(atlas);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int row = 0; row < 2; row++) {
            for (int v = 0; v < VARIANTS; v++) {
                for (int pose = 0; pose < POSES; pose++) {
                    int col = v * POSES + pose;
                    drawPerson(ac, p, col * cellW + cellW * 0.5f, row * cellH + cellH - dp(1f), v, pose, row == 1);
                }
            }
        }
    }

    private static int haze(int argb, boolean hazed) {
        return hazed ? mix(argb, HAZE, 0.42f) : argb;
    }

    /** One spectator standing at (bx, by), drawn into the atlas. Sizes in dp. */
    private void drawPerson(Canvas c, Paint p, float bx, float by, int v, int pose, boolean hazed) {
        int skin = haze(SKINS[(v * 7 + 3) % SKINS.length], hazed);
        int shirt = haze(SHIRTS[v % SHIRTS.length], hazed);
        int trousers = haze(TROUSERS[(v / 3) % TROUSERS.length], hazed);
        int hair = haze(HAIR[(v * 5 + 1) % HAIR.length], hazed);
        p.setStyle(Paint.Style.FILL);
        // Legs, a gap between them.
        p.setColor(trousers);
        c.drawRect(bx - dp(3.3f), by - dp(11.5f), bx - dp(0.5f), by, p);
        c.drawRect(bx + dp(0.5f), by - dp(11.5f), bx + dp(3.3f), by, p);
        // Arms behind the torso when raised, so the shoulders read.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(dp(2.5f));
        for (int side = -1; side <= 1; side += 2) {
            boolean up = pose == 2 || (pose == 1 && side > 0);
            float sx = bx + side * dp(4.1f);
            float sy = by - dp(20.5f);
            float hx = bx + side * (up ? dp(7.2f) : dp(5.6f));
            float hy = up ? by - dp(31.5f) : by - dp(11.5f);
            p.setColor(shirt);
            c.drawLine(sx, sy, (sx + hx) * 0.5f, (sy + hy) * 0.5f, p);
            p.setColor(skin);
            c.drawLine((sx + hx) * 0.5f, (sy + hy) * 0.5f, hx, hy, p);
        }
        p.setStyle(Paint.Style.FILL);
        // Torso with rounded shoulders, lit on the left.
        p.setColor(shirt);
        c.drawRoundRect(bx - dp(4.7f), by - dp(22.5f), bx + dp(4.7f), by - dp(10.5f), dp(2.8f), dp(2.8f), p);
        p.setColor(mix(shirt, 0xFFFFFFFF, 0.3f));
        c.drawRect(bx - dp(3.6f), by - dp(21.5f), bx - dp(1.8f), by - dp(12f), p);
        p.setColor(mix(shirt, 0xFF000000, 0.25f));
        c.drawRect(bx + dp(2.2f), by - dp(21.5f), bx + dp(4f), by - dp(12f), p);
        // Head and hair or a hat.
        float hy = by - dp(26.4f);
        float hr = dp(3.9f);
        p.setColor(skin);
        c.drawCircle(bx, hy, hr, p);
        int hat = v % 4;
        if (hat == 1) {
            p.setColor(haze(0xFFE8D08A, hazed));       // straw boater
            c.drawOval(bx - dp(6.2f), hy - dp(4.2f), bx + dp(6.2f), hy - dp(1.8f), p);
            c.drawRect(bx - dp(3.7f), hy - dp(7.4f), bx + dp(3.7f), hy - dp(3f), p);
            p.setColor(haze(0xFF7A2E2E, hazed));
            c.drawRect(bx - dp(3.7f), hy - dp(4.4f), bx + dp(3.7f), hy - dp(3.2f), p);
        } else if (hat == 3) {
            p.setColor(mix(shirt, 0xFF000000, 0.2f));  // a cap in the team colour
            c.drawArc(bx - hr, hy - hr - dp(0.6f), bx + hr, hy + hr - dp(0.6f), 180f, 180f, true, p);
            c.drawRect(bx - dp(0.5f), hy - dp(1.6f), bx + dp(6f), hy - dp(0.4f), p);
        } else {
            p.setColor(hair);
            c.drawArc(bx - hr - dp(0.3f), hy - hr - dp(0.6f), bx + hr + dp(0.3f), hy + hr - dp(0.2f), 180f, 180f, true, p);
        }
    }

    /** Blits one atlas person with its feet at (x, feetY). */
    private void blitPerson(Canvas c, int v, int pose, boolean hazed, float x, float feetY, float scale) {
        int col = v * POSES + pose;
        int row = hazed ? 1 : 0;
        src.set(col * cellW, row * cellH, col * cellW + cellW, row * cellH + cellH);
        float hw = cellW * 0.5f * scale;
        float bottom = feetY + dp(1f) * scale;
        dst.set(x - hw, bottom - cellH * scale, x + hw, bottom);
        c.drawBitmap(atlas, src, dst, bmpPaint);
    }

    /**
     * A flag as cloth: the leading edge on the pole, two curves travelling down the fly so it
     * ripples rather than hinges.
     */
    private void flag(Canvas c, float x, float y, float len, float hgt, double time, float ph, int colour) {
        float w1 = (float) Math.sin(time * 6.5 + ph) * hgt * 0.26f;
        float w2 = (float) Math.sin(time * 6.5 + ph - 1.5) * hgt * 0.42f;
        path.rewind();
        path.moveTo(x, y);
        path.quadTo(x + len * 0.5f, y + w1, x + len, y + hgt * 0.1f + w2);
        path.lineTo(x + len * 0.97f, y + hgt * 0.9f + w2);
        path.quadTo(x + len * 0.5f, y + hgt + w1, x, y + hgt);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        c.drawPath(path, paint);
        // The fold in shadow where the cloth turns away.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1f), len * 0.12f));
        paint.setColor(withAlpha(dim(colour), 0x90));
        float fx = x + len * (0.55f + 0.1f * (float) Math.sin(time * 6.5 + ph - 0.7));
        c.drawLine(fx, y + w1 * 0.9f + hgt * 0.08f, fx, y + hgt + w1 * 0.9f - hgt * 0.08f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * Life on the water itself, shared by every river game. The hulls already carry their own wake from RiverRenderer, so this
     * adds none: what the middle of the course was missing is surface texture and something moving
     * that is not a competitor. Chop at eight depths, drifting foam, and a pair of ducks working
     * down the course - all scrolling with your metres.
     */
    void drawWaterLife(Canvas c, float w, float waterTop, float waterBottom, double you,
                               float ppm, double time) {
        lastTime = time;
        float span = waterBottom - waterTop;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        // Chop: short strokes laid out in perspective - rows close up and shrink toward the far
        // bank, open out and thicken toward you, and nearer rows scroll faster. One drawLines per row.
        for (int row = 0; row < 8; row++) {
            float f = row / 7f;
            float depth = 0.3f + 0.7f * f;
            float y = waterTop + span * (0.04f + 0.92f * (float) Math.pow(f, 1.3));
            float step = dp(90f) + dp(70f) * depth;
            // At the course's own rate, so the chop agrees with the buoys and RiverRenderer's water.
            float off = (float) ((you * ppm) % step);
            int count = (int) ((w + step) / step) + 2;
            if (lines.length < count * 8) {
                lines = new float[count * 8 + 64];   // only when the view grows, never per frame
            }
            int n = 0;
            long world = (long) Math.floor((you * ppm) / step);
            for (float x = -off; x < w + step; x += step, world++) {
                if (n + 8 > lines.length) {
                    break;
                }
                float bob = (float) Math.sin(time * 1.5 + world * 1.37 + row) * dp(1f + 1.5f * depth);
                lines[n++] = x;
                lines[n++] = y + bob;
                lines[n++] = x + dp(30f) * depth;
                lines[n++] = y + bob;
                float x2 = x + step * 0.42f;
                float y2 = y + bob + dp(6f) * depth;
                lines[n++] = x2;
                lines[n++] = y2;
                lines[n++] = x2 + dp(20f) * depth;
                lines[n++] = y2;
            }
            paint.setStrokeWidth(dp(1.2f) + depth * dp(0.8f));
            paint.setColor((Math.round(20 + 30 * depth) << 24) | 0x00BFE3FF);
            c.drawLines(lines, 0, n, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        // Foam and drift carried down the course.
        float driftStep = dp(260f);
        float driftOff = (float) ((you * ppm) % driftStep);   // it floats: the water's own rate
        for (int k = -1; k < (int) (w / driftStep) + 2; k++) {
            float x = k * driftStep - driftOff;
            float y = waterTop + span * (0.2f + ((k * 5081) & 3) * 0.2f);
            paint.setColor(0x26DCEBF7);
            c.drawOval(x, y, x + dp(34f), y + dp(7f), paint);
            c.drawOval(x + dp(40f), y + dp(9f), x + dp(58f), y + dp(14f), paint);
        }
        // Two ducks in the clear strip above the first lane, bobbing as they paddle, each pushing
        // a little V of ripples behind it. Mallards: a green-headed drake leading a brown hen.
        float duckStep = dp(520f);
        float duckOff = (float) ((you * ppm * 0.95) % duckStep);
        for (int k = -1; k < (int) (w / duckStep) + 2; k++) {
            float dx = k * duckStep - duckOff + dp(60f);
            for (int n = 0; n < 2; n++) {
                float x = dx + n * dp(26f);
                float y = waterTop + span * 0.035f + (float) Math.sin(time * 2.1 + k + n) * dp(1.8f);
                boolean drake = n == 0;
                // Now and then one up-ends to feed: head under, tail in the air.
                boolean dabble = Math.sin(time * 0.45 + k * 2.1 + n * 1.3) > 0.9;
                // The V of ripples, trailing behind (the ducks swim right, against the stream).
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.2f));
                paint.setColor(0x40DCEBF7);
                c.drawLine(x + dp(2f), y + dp(7f), x - dp(14f), y + dp(3f), paint);
                c.drawLine(x + dp(2f), y + dp(8f), x - dp(14f), y + dp(12f), paint);
                // A paddling ring spreading behind it.
                float ring = (float) ((time * 0.8 + k * 0.31 + n * 0.5) % 1.0);
                float rr = dp(6f) + ring * dp(12f);
                paint.setColor(((int) (30 * (1f - ring)) << 24) | 0x00DCEBF7);
                c.drawOval(x + dp(6f) - rr, y + dp(8f) - rr * 0.3f, x + dp(6f) + rr, y + dp(8f) + rr * 0.3f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x33DCEBF7);
                c.drawOval(x - dp(5f), y + dp(6f), x + dp(15f), y + dp(10f), paint);   // its ripple
                if (dabble) {
                    // Tail up, body tipped, head and bill under the water.
                    paint.setColor(drake ? 0xFF8C8478 : 0xFF7A5A3C);
                    c.drawOval(x + dp(2f), y + dp(2f), x + dp(15f), y + dp(9f), paint);
                    path.rewind();
                    path.moveTo(x + dp(2f), y + dp(5f));
                    path.lineTo(x - dp(2f), y - dp(4f));
                    path.lineTo(x + dp(7f), y + dp(3f));
                    path.close();
                    paint.setColor(drake ? 0xFF3B3B3B : 0xFF6B4D33);
                    c.drawPath(path, paint);
                    continue;
                }
                paint.setColor(drake ? 0xFF8C8478 : 0xFF7A5A3C);
                c.drawOval(x, y, x + dp(15f), y + dp(8f), paint);          // body
                paint.setColor(drake ? 0xFF6B3B2A : 0xFF9A7650);
                c.drawOval(x + dp(8f), y + dp(1f), x + dp(15f), y + dp(7f), paint);   // breast
                float nod = (float) Math.max(0.0, Math.sin(time * 2.6 + k + n * 2.0)) * dp(1.5f);
                paint.setColor(drake ? 0xFF2F7A45 : 0xFF7A5A3C);
                c.drawOval(x + dp(10f), y - dp(6f) + nod, x + dp(17f), y + dp(2f) + nod, paint);  // head
                paint.setColor(0xFFF0B132);
                c.drawRect(x + dp(16f), y - dp(3f) + nod, x + dp(19f), y - dp(1.5f) + nod, paint); // bill
                paint.setColor(0x66FFFFFF);
                c.drawCircle(x + dp(5f), y + dp(2f), dp(1.6f), paint);                 // sheen on the back
            }
        }
    }

    /** Half-brightness, for shading: depth without a second palette. */
    private static int dim(int argb) {
        return 0xFF000000 | ((argb >>> 1) & 0x007F7F7F);
    }

    private static int hash(int k) {
        return ((k * 73) ^ (k >> 2) ^ (k * 1367)) & 0x7FFFFFFF;   // never negative, so safe as an index
    }

    private void ensureShaders(float top, float bottom) {
        if (grassShader != null && bottom == shaderBottom && top == shaderTop) {
            return;
        }
        shaderBottom = bottom;
        shaderTop = top;
        // Misty hills: darker along the ridge, paler toward their feet where the haze lies.
        ridgeShader = new LinearGradient(0, top - dp(18f), 0, bottom - dp(14f),
                0xFF4A657E, 0xFF6C869B, Shader.TileMode.CLAMP);
        grassShader = new LinearGradient(0, bottom - dp(12f), 0, bottom,
                new int[]{0xFF6AAA5E, 0xFF44813F, 0xFF2A5530}, new float[]{0f, 0.35f, 1f},
                Shader.TileMode.CLAMP);
        reflectShader = new LinearGradient(0, bottom, 0, bottom + dp(24f),
                0x80081A14, 0x00081A14, Shader.TileMode.CLAMP);
    }

    /**
     * The far bank between {@code top} and {@code bottom}: trees at a slow parallax, then a crowd
     * that jumps when {@code cheer} (0..1) is up, with flags on poles.
     *
     * <p>Tree tops and the far hills rise up to dp(20) above {@code top} so they finish in a round
     * canopy instead of being sliced flat by the band's edge, and the bank's reflection is laid
     * on the water for dp(24) below {@code bottom}. Every caller draws water (or ground) there
     * first and its own course on top afterwards.
     */
    void drawBank(Canvas c, float w, float top, float bottom, double metres, float ppm, double time, float cheer) {
        lastTime = time;
        ensureShaders(top, bottom);
        ensureAtlas();
        c.save();
        c.clipRect(0, top - dp(20f), w, bottom);
        paint.setStyle(Paint.Style.FILL);

        // 1. Far hills, deep in the haze. Opaque, and never lower than the top of the band, so
        //    they are the band's backdrop: callers paint their sky only down to {@code top}, and
        //    the gaps between the old trees showed the bare background there as a black stripe.
        float ridgeStep = dp(20f);
        double ridgeScroll = metres * ppm * 0.06;
        ridge.rewind();
        ridge.moveTo(-ridgeStep, bottom);
        for (float x = -ridgeStep; x <= w + ridgeStep; x += ridgeStep) {
            double wx = x + ridgeScroll;
            float hgt = dp(8f) + dp(5f) * (float) Math.sin(wx * 0.0041) + dp(3f) * (float) Math.sin(wx * 0.0113 + 1.3);
            ridge.lineTo(x, top + dp(1f) - hgt);
        }
        ridge.lineTo(w + ridgeStep, bottom);
        ridge.close();
        paint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        paint.setShader(ridgeShader);
        c.drawPath(ridge, paint);
        paint.setShader(null);

        // 2. A distant treeline, softer and bluer than the near one: scalloped crowns in one path.
        float lineGap = dp(26f);
        double lineScroll = metres * ppm * 0.18;
        float lineOff = (float) (lineScroll % lineGap);
        float lineBase = bottom - dp(16f);
        ridge.rewind();
        ridge.moveTo(-lineOff - lineGap, bottom);
        ridge.lineTo(-lineOff - lineGap, lineBase);
        for (float x = -lineOff - lineGap; x < w + lineGap; x += lineGap) {
            int k = (int) Math.floor((x + lineScroll) / lineGap + 0.5);
            float crown = dp(10f) + (hash(k * 5 + 3) % 5) * dp(3f);
            ridge.quadTo(x + lineGap * 0.5f, lineBase - crown * 2f, x + lineGap, lineBase);
        }
        ridge.lineTo(w + lineGap * 2f, bottom);
        ridge.close();
        paint.setColor(withAlpha(mix(0xFF2E5A4C, HAZE, 0.32f), 0xC8));
        c.drawPath(ridge, paint);

        // 2b. A middle row of rounded crowns at its own rate, swaying slowly: the third depth.
        float midGap = dp(36f);
        double midScroll = metres * ppm * 0.26;
        float midOff = (float) (midScroll % midGap);
        float midBase = bottom - dp(13f);
        ridge.rewind();
        ridge.moveTo(-midOff - midGap, bottom);
        ridge.lineTo(-midOff - midGap, midBase);
        for (float x = -midOff - midGap; x < w + midGap; x += midGap) {
            int k = (int) Math.floor((x + midScroll) / midGap + 0.5);
            float crown = dp(9f) + (hash(k * 11 + 5) % 4) * dp(3.5f);
            float sway = (float) Math.sin(time * 0.9 + k * 1.1) * dp(1.6f);
            ridge.cubicTo(x + midGap * 0.02f + sway, midBase - crown * 1.9f,
                    x + midGap * 0.98f + sway, midBase - crown * 1.9f, x + midGap, midBase);
        }
        ridge.lineTo(w + midGap * 2f, bottom);
        ridge.close();
        paint.setColor(withAlpha(mix(0xFF27553D, HAZE, 0.2f), 0xEE));
        c.drawPath(ridge, paint);

        // 3. Near trees: a trunk, a dark canopy, a lit crown up toward the sky and a highlight,
        //    the crown swaying more than the base. Every fifth is a poplar, tall and narrow.
        float treeGap = dp(58f);
        double treeScroll = metres * ppm * 0.35;
        float off = (float) (treeScroll % treeGap);
        for (float x = -off - treeGap; x < w + treeGap; x += treeGap) {
            int k = (int) Math.floor((x + treeScroll) / treeGap + 0.5);
            float r = dp(15f) + (Math.abs(k * 7) % 3) * dp(5f);
            boolean odd = (k & 1) == 0;
            int leaf = odd ? 0xFF24523A : 0xFF2F6B45;
            float sway = (float) (Math.sin(time * 1.15 + k * 0.9) + 0.4 * Math.sin(time * 2.7 + k * 2.3)) * dp(1.6f);
            if (Math.abs(k) % 5 == 2) {
                float px = x + dp(6f);
                float tall = r * 2.1f;
                float base = bottom - dp(11f);
                path.rewind();
                path.moveTo(px - r * 0.42f, base);
                path.quadTo(px - r * 0.5f + sway * 0.6f, base - tall * 0.6f, px + sway * 1.5f, base - tall);
                path.quadTo(px + r * 0.5f + sway * 0.6f, base - tall * 0.6f, px + r * 0.42f, base);
                path.close();
                paint.setColor(mix(leaf, 0xFF0A1A12, 0.35f));
                c.drawPath(path, paint);
                path.rewind();
                path.moveTo(px - r * 0.36f, base - dp(2f));
                path.quadTo(px - r * 0.42f + sway * 0.6f, base - tall * 0.6f, px + sway * 1.5f, base - tall + dp(2f));
                path.lineTo(px - r * 0.05f, base - dp(2f));
                path.close();
                paint.setColor(mix(leaf, 0xFF8BC37A, 0.28f));
                c.drawPath(path, paint);
                continue;
            }
            float cy = bottom - dp(14f) - r * 0.6f;
            paint.setColor(0xFF4A3524);
            c.drawRect(x - dp(2f), cy, x + dp(2f), bottom - dp(9f), paint);
            paint.setColor(mix(leaf, 0xFF0A1A12, 0.4f));
            c.drawCircle(x + r * 0.1f + sway * 0.6f, cy + r * 0.08f, r, paint);
            c.drawCircle(x + r * 0.72f + sway * 0.4f, bottom - dp(10f) - r * 0.3f, r * 0.7f, paint);
            paint.setColor(leaf);
            c.drawCircle(x - r * 0.1f + sway * 0.85f, cy - r * 0.12f, r * 0.82f, paint);
            paint.setColor(mix(leaf, 0xFF9BD17E, 0.3f));
            c.drawCircle(x - r * 0.3f + sway * 1.1f, cy - r * 0.42f, r * 0.4f, paint);
        }

        // 4. Marquees: striped regatta tents, and in some of the gaps a club boathouse.
        float tentGap = dp(430f);
        double tentScroll = metres * ppm * 0.55;
        float toff = (float) (tentScroll % tentGap);
        for (float x = -toff - tentGap; x < w + tentGap; x += tentGap) {
            int k = (int) Math.floor((x + tentScroll) / tentGap + 0.5);
            float tx = x + (hash(k) % 7 - 3) * dp(12f);
            if (hash(k * 3 + 1) % 3 == 0) {
                if (hash(k * 5 + 2) % 2 == 0) {
                    drawBoathouse(c, tx, bottom, time, k);
                }
                continue;
            }
            float half = dp(18f) + (hash(k * 11) % 3) * dp(3f);
            float eave = bottom - dp(30f);
            float peak = bottom - dp(43f);
            int stripe = SHIRTS[hash(k * 7 + 2) % SHIRTS.length];
            if (stripe == 0xFFFFFFFF) {
                stripe = 0xFF35D0BA;
            }
            paint.setColor(0xFFDDE3E8);
            c.drawRect(tx - half + dp(2f), eave, tx + half - dp(2f), bottom - dp(11f), paint);
            paint.setColor(0xFFB9C2CB);
            c.drawRect(tx, eave, tx + half - dp(2f), bottom - dp(11f), paint);   // shaded side
            paint.setColor(0xFF2A3038);
            c.drawRect(tx - dp(5f), eave + dp(5f), tx + dp(5f), bottom - dp(11f), paint); // doorway
            path.rewind();
            path.moveTo(tx - half - dp(3f), eave);
            path.lineTo(tx, peak);
            path.lineTo(tx, eave);
            path.close();
            paint.setColor(stripe);
            c.drawPath(path, paint);
            path.rewind();
            path.moveTo(tx, peak);
            path.lineTo(tx + half + dp(3f), eave);
            path.lineTo(tx, eave);
            path.close();
            paint.setColor(0xFFF4F6F8);
            c.drawPath(path, paint);
            // Scalloped valance along the eave, lifting in the breeze.
            paint.setColor(stripe);
            float lift = (float) Math.sin(time * 3.1 + k) * dp(0.8f);
            for (float vx = tx - half; vx < tx + half; vx += dp(6f)) {
                c.drawCircle(vx + dp(3f), eave + dp(0.5f) + lift, dp(3f), paint);
            }
            c.drawRect(tx - dp(0.8f), peak - dp(9f), tx + dp(0.8f), peak, paint);
            flag(c, tx + dp(0.8f), peak - dp(9f), dp(11f), dp(5.5f), time, k * 1.7f, stripe);
        }

        // 5. The grass bank, lit along its top edge, with a dark lip at the waterline.
        paint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        paint.setShader(grassShader);
        c.drawRect(0, bottom - dp(12f), w, bottom, paint);
        paint.setShader(null);
        paint.setColor(0xFF1B3A22);
        c.drawRect(0, bottom - dp(1.5f), w, bottom, paint);

        // 6. The crowd, from the atlas: a hazed back row, then the front row. Irregular gaps and
        //    per-person jitter keep it a crowd rather than a fence. Loud: everyone jumps, most pump
        //    their arms, and a Mexican wave runs along the bank. Quiet: the odd person waves.
        float fanGap = dp(22f);
        double fanScroll = metres * ppm * 0.8;
        float foff = (float) (fanScroll % fanGap);
        float ground = bottom - dp(4f);
        paint.setColor(0x38000000);
        c.drawRect(0, ground - dp(1.5f), w, ground + dp(1.5f), paint);
        float waveX = Float.NaN;
        if (cheer > 0.5f) {
            waveX = (float) ((time * dp(420f)) % (w + dp(600f))) - dp(300f);
        }
        for (int pass = 0; pass < 2; pass++) {
            boolean back = pass == 0;
            for (float x = -foff - fanGap * 2f; x < w + fanGap; x += fanGap) {
                int k = (int) Math.floor((x + fanScroll) / fanGap + 0.5);
                int h = hash(k);
                if (h % 7 < 2) {
                    continue;       // an irregular gap in the line - people do not stand evenly
                }
                if (back && h % 3 == 1) {
                    continue;
                }
                int kk = back ? k * 3 + 1 : k;
                float fx = x + ((h % 5) - 2) * dp(2.2f) + (back ? dp(10f) : 0f);
                float jump = cheer * (float) Math.abs(Math.sin(time * 7 + kk * 1.7)) * dp(back ? 4f : 6f);
                int pose = 0;
                if (cheer > 0.35f && (h % 5) < 3) {
                    pose = Math.sin(time * 6.5 + kk * 1.3) > 0 ? 2 : 1;
                } else if (Math.sin(time * 0.8 + kk * 2.7) > 0.985f - 0.1f * cheer) {
                    pose = 1;
                }
                if (waveX == waveX) {
                    float bump = 1f - Math.abs(fx - waveX) / dp(110f);
                    if (bump > 0f) {
                        jump += bump * dp(9f) * cheer;
                        if (bump > 0.35f) {
                            pose = 2;
                        }
                    }
                }
                int v = ((h >> 3) + (back ? 5 : 0)) % VARIANTS;
                float scale = back ? 0.64f : 0.84f;
                float feet = back ? ground - dp(5f) - jump : ground - jump;
                blitPerson(c, v, pose, back, fx, feet, scale);
            }
        }
        // Props over the front row: flags on poles and the odd parasol.
        for (float x = -foff - fanGap * 2f; x < w + fanGap; x += fanGap) {
            int k = (int) Math.floor((x + fanScroll) / fanGap + 0.5);
            int h = hash(k);
            if (h % 7 < 2) {
                continue;
            }
            float fx = x + ((h % 5) - 2) * dp(2.2f);
            if (Math.abs(k) % 9 == 4) {
                float jump = cheer * (float) Math.abs(Math.sin(time * 7 + k * 1.7)) * dp(6f);
                // Waved harder when the crowd is loud.
                float swing = (float) Math.sin(time * (2.0 + 5.0 * cheer) + k) * dp(2f + 3f * cheer);
                paint.setColor(0xFF9AA5B1);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.4f));
                c.drawLine(fx + dp(4f), ground - dp(14f) - jump, fx + dp(4f) + swing, ground - dp(44f) - jump, paint);
                paint.setStyle(Paint.Style.FILL);
                flag(c, fx + dp(4f) + swing, ground - dp(44f) - jump, dp(18f), dp(10f), time * (1.0 + cheer), k,
                        SHIRTS[(Math.abs(k) + 2) % SHIRTS.length]);
            } else if (Math.abs(k) % 13 == 6) {
                // A parasol over someone who came prepared, turning in their hand.
                paint.setColor(0xFF6B4A2B);
                c.drawRect(fx - dp(0.7f), ground - dp(36f), fx + dp(0.7f), ground - dp(14f), paint);
                int canopy = SHIRTS[(Math.abs(k) + 4) % SHIRTS.length];
                float tilt = (float) Math.sin(time * 0.9 + k) * dp(1.5f);
                paint.setColor(canopy);
                c.drawArc(fx - dp(12f) + tilt, ground - dp(43f), fx + dp(12f) + tilt, ground - dp(29f), 180f, 180f, true, paint);
                paint.setColor(mix(canopy, 0xFFFFFFFF, 0.45f));
                float spin = (float) ((time * 0.6 + k) % 1.0) * dp(8f) - dp(4f);
                c.drawArc(fx - dp(4f) + tilt + spin, ground - dp(43f), fx + dp(4f) + tilt + spin, ground - dp(29f),
                        180f, 180f, true, paint);
            }
        }
        c.restore();

        // 7. The bank's reflection in the water: a dark band fading out, a bright line where the
        // shallows catch the sky, the trees broken into wobbling bands by the ripples, and the
        // crowd's colours as short streaks.
        c.save();
        c.clipRect(0, bottom, w, bottom + dp(24f));
        paint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        paint.setShader(reflectShader);
        c.drawRect(0, bottom, w, bottom + dp(24f), paint);
        paint.setShader(null);
        paint.setColor(0x2ED6EAF7);
        c.drawRect(0, bottom, w, bottom + dp(1.3f), paint);
        int trees = (int) ((w + 2f * treeGap) / treeGap) + 2;
        if (lines.length < trees * 4) {
            lines = new float[trees * 4 + 64];   // only when the view grows, never per frame
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int band = 0; band < 3; band++) {
            int n = 0;
            float y = bottom + dp(3.5f + 5.5f * band);
            for (float x = -off - treeGap; x < w + treeGap && n + 4 <= lines.length; x += treeGap) {
                int k = (int) Math.floor((x + treeScroll) / treeGap + 0.5);
                float r = dp(15f) + (Math.abs(k * 7) % 3) * dp(5f);
                float wob = (float) Math.sin(time * 1.8 + k * 1.3 + band * 1.1) * dp(1.5f + 1.3f * band);
                float half = r * (0.95f - 0.25f * band);
                lines[n++] = x - half + wob;
                lines[n++] = y;
                lines[n++] = x + half + wob;
                lines[n++] = y;
            }
            paint.setStrokeWidth(dp(3.6f - 0.6f * band));
            paint.setColor(withAlpha(0xFF173A28, 78 - 20 * band));
            c.drawLines(lines, 0, n, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        for (float x = -foff - fanGap * 2f; x < w + fanGap; x += fanGap) {
            int k = (int) Math.floor((x + fanScroll) / fanGap + 0.5);
            int h = hash(k);
            if (h % 7 < 2 || (k % 3) != 0) {
                continue;
            }
            float fx = x + ((h % 5) - 2) * dp(2.2f) + (float) Math.sin(time * 3 + k) * dp(1.2f);
            float len = dp(4f) + (h % 4) * dp(2f);
            paint.setColor(withAlpha(SHIRTS[Math.abs(k) % SHIRTS.length], 0x2C));
            c.drawRect(fx - dp(1.6f), bottom + dp(2f), fx + dp(1.6f), bottom + dp(2f) + len, paint);
        }
        c.restore();
    }

    /** A club boathouse: cream walls, a dark green gabled roof, open bays with hulls racked inside. */
    private void drawBoathouse(Canvas c, float tx, float bottom, double time, int k) {
        float half = dp(30f);
        float base = bottom - dp(11f);
        float eave = bottom - dp(31f);
        float peak = bottom - dp(44f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFDCD2BE);
        c.drawRect(tx - half, eave, tx + half, base, paint);
        paint.setColor(0xFFBCB09A);
        c.drawRect(tx + half * 0.35f, eave, tx + half, base, paint);
        // Two open bays with boats on the racks.
        paint.setColor(0xFF22262C);
        c.drawRect(tx - half + dp(5f), eave + dp(6f), tx - dp(3f), base, paint);
        c.drawRect(tx + dp(3f), eave + dp(6f), tx + half - dp(5f), base, paint);
        paint.setColor(0xFFE9EEF2);
        c.drawRect(tx - half + dp(6f), eave + dp(10f), tx - dp(4f), eave + dp(11.5f), paint);
        c.drawRect(tx + dp(4f), eave + dp(14f), tx + half - dp(6f), eave + dp(15.5f), paint);
        paint.setColor(0xFFF5C518);
        c.drawRect(tx - half + dp(6f), eave + dp(15f), tx - dp(4f), eave + dp(16.5f), paint);
        // Roof.
        path.rewind();
        path.moveTo(tx - half - dp(4f), eave + dp(1f));
        path.lineTo(tx, peak);
        path.lineTo(tx + half + dp(4f), eave + dp(1f));
        path.close();
        paint.setColor(0xFF2F5546);
        c.drawPath(path, paint);
        path.rewind();
        path.moveTo(tx, peak);
        path.lineTo(tx + half + dp(4f), eave + dp(1f));
        path.lineTo(tx, eave + dp(1f));
        path.close();
        paint.setColor(0xFF22423A);
        c.drawPath(path, paint);
        // Club flag on the ridge.
        paint.setColor(0xFFB8C2CC);
        c.drawRect(tx - dp(0.7f), peak - dp(12f), tx + dp(0.7f), peak, paint);
        flag(c, tx + dp(0.7f), peak - dp(12f), dp(13f), dp(7f), time, k * 2.3f, SHIRTS[hash(k * 13) % SHIRTS.length]);
    }

    /** A line of red and white buoys every {@code spacingM} metres, bobbing. */
    void drawBuoys(Canvas c, float w, float y, double metres, float ppm, double time, float spacingM) {
        lastTime = time;
        float gapPx = spacingM * ppm;
        if (gapPx < dp(12f)) {
            return;
        }
        double scroll = metres * ppm;
        float off = (float) (scroll % gapPx);
        for (float x = -off - gapPx; x < w + gapPx; x += gapPx) {
            int k = (int) Math.floor((x + scroll) / gapPx + 0.5);
            float bob = (float) Math.sin(time * 3 + k) * dp(2.2f);
            float sway = (float) Math.sin(time * 2.1 + k * 1.7) * dp(0.9f);
            boolean red = (k & 1) == 0;
            // A ring of water spreading from it as it bobs.
            float ring = (float) ((time * 0.55 + (k & 7) * 0.37) % 1.0);
            float rr = dp(6f) + ring * dp(10f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.2f));
            paint.setColor(((int) (28 * (1f - ring)) << 24) | 0x00DCEBF7);
            c.drawOval(x - rr, y + dp(3f) - rr * 0.32f, x + rr, y + dp(3f) + rr * 0.32f, paint);
            paint.setStyle(Paint.Style.FILL);
            // Shadow and the little ring of water it sits in, and its colour in the water below.
            paint.setColor(0x40000000);
            c.drawOval(x - dp(6.5f), y + dp(1.5f), x + dp(6.5f), y + dp(5.5f), paint);
            paint.setColor(red ? 0x40F0655D : 0x40F4F4F4);
            c.drawRect(x - dp(2.2f) - sway, y + dp(4.5f), x + dp(2.2f) - sway, y + dp(9.5f) - bob * 0.5f, paint);
            // A ball: shadowed body, a lit cap toward the sky, and a glint.
            float bx = x + sway;
            float by = y + bob;
            paint.setColor(red ? 0xFFA8362F : 0xFFA9B4BF);
            c.drawCircle(bx, by, dp(4.4f), paint);
            paint.setColor(red ? 0xFFF0655D : 0xFFF4F4F4);
            c.drawCircle(bx - dp(0.7f), by - dp(0.8f), dp(3.4f), paint);
            paint.setColor(0xB0FFFFFF);
            c.drawCircle(bx - dp(1.5f), by - dp(1.6f), dp(1.3f), paint);
        }
    }

    /** A floating board reading {@code text} at screen x, standing on the far bank line. */
    void drawBoard(Canvas c, float x, float waterTop, String text, Paint textPaint) {
        paint.setStyle(Paint.Style.FILL);
        float half = Math.max(dp(26f), textPaint.measureText(text) / 2f + dp(8f));
        // Its post stands in the water: a ring spreads round the foot, and the board rocks gently
        // on it with the swell.
        float ph = x * 0.013f + text.length() * 0.9f;
        float ring = (float) ((lastTime * 0.5 + ph * 0.1) % 1.0);
        if (ring < 0f) {
            ring += 1f;
        }
        float rr = dp(7f) + ring * dp(12f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(((int) (30 * (1f - ring)) << 24) | 0x00DCEBF7);
        c.drawOval(x - rr, waterTop + dp(10f) - rr * 0.3f, x + rr, waterTop + dp(10f) + rr * 0.3f, paint);
        paint.setStyle(Paint.Style.FILL);
        // Post with a lit edge, and its shadow on the water.
        paint.setColor(0x40000000);
        c.drawOval(x - dp(6f), waterTop + dp(8f), x + dp(6f), waterTop + dp(12f), paint);
        c.save();
        c.rotate((float) Math.sin(lastTime * 1.3 + ph) * 1.8f, x, waterTop + dp(10f));
        paint.setColor(0xFF6B4A2B);
        c.drawRect(x - dp(1.5f), waterTop - dp(6f), x + dp(1.5f), waterTop + dp(10f), paint);
        paint.setColor(0xFF9A7350);
        c.drawRect(x - dp(1.5f), waterTop - dp(6f), x - dp(0.4f), waterTop + dp(10f), paint);
        // Board: a drop shadow, the yellow face, a darker lower band and a lit top edge.
        paint.setColor(0x50000000);
        c.drawRoundRect(x - half + dp(2f), waterTop - dp(26f), x + half + dp(2f), waterTop - dp(4f), dp(4f), dp(4f), paint);
        paint.setColor(0xFFF5C518);
        c.drawRoundRect(x - half, waterTop - dp(28f), x + half, waterTop - dp(6f), dp(4f), dp(4f), paint);
        paint.setColor(0xFFD9A80E);
        c.drawRoundRect(x - half, waterTop - dp(12f), x + half, waterTop - dp(6f), dp(4f), dp(4f), paint);
        paint.setColor(0xFFFFE27A);
        c.drawRect(x - half + dp(4f), waterTop - dp(27f), x + half - dp(4f), waterTop - dp(25.5f), paint);
        paint.setColor(0xFF111111);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        c.drawRoundRect(x - half, waterTop - dp(28f), x + half, waterTop - dp(6f), dp(4f), dp(4f), paint);
        paint.setStyle(Paint.Style.FILL);
        int old = textPaint.getColor();
        Paint.Align align = textPaint.getTextAlign();
        textPaint.setColor(0xFF111111);
        textPaint.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, x, waterTop - dp(12f), textPaint);
        textPaint.setColor(old);
        textPaint.setTextAlign(align);
        c.restore();
    }

    /** A chequered finish line across the water at screen x, with a banner post each side. */
    void drawFinishLine(Canvas c, float x, float top, float bottom, double time) {
        lastTime = time;
        float cell = dp(8f);
        paint.setStyle(Paint.Style.FILL);
        // A faint bright wash either side, so the line reads as a line from the seat.
        paint.setColor(0x18FFFFFF);
        c.drawRect(x - cell - dp(6f), top, x + cell + dp(6f), bottom, paint);
        int row = 0;
        for (float y = top; y < bottom; y += cell, row++) {
            for (int col = 0; col < 2; col++) {
                paint.setColor(((row + col) & 1) == 0 ? 0xEEFFFFFF : 0xEE111111);
                c.drawRect(x - cell + col * cell, y, x + col * cell, Math.min(bottom, y + cell), paint);
            }
        }
        // A shimmer of light running down the line, so it catches the eye from the seat.
        float run = (float) ((time * 0.45) % 1.0);
        float sy = top + run * (bottom - top + dp(60f)) - dp(30f);
        paint.setColor(0x46FFFFFF);
        c.drawRect(x - cell - dp(3f), Math.max(top, sy - dp(18f)), x + cell + dp(3f), Math.min(bottom, sy + dp(18f)), paint);
        paint.setColor(0x5AFFFFFF);
        c.drawRect(x - cell - dp(3f), Math.max(top, sy - dp(5f)), x + cell + dp(3f), Math.min(bottom, sy + dp(5f)), paint);
        // Pole with a lit edge, a gold finial, and a red flag rippling as cloth.
        paint.setColor(0xFF9AA3AD);
        c.drawRect(x - dp(2f), top - dp(46f), x + dp(2f), top, paint);
        paint.setColor(0xFFF4F6F8);
        c.drawRect(x - dp(2f), top - dp(46f), x - dp(0.6f), top, paint);
        paint.setColor(0xFFF0B132);
        c.drawCircle(x, top - dp(47f), dp(2.6f), paint);
        flag(c, x + dp(2f), top - dp(46f), dp(36f), dp(15f), time, 0f, 0xFFF0655D);
    }
}
