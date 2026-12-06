package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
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

    /*
     * 3.29.0, the tablet's GPU. On Android 9's renderer (Skia on GL) a big antialiased concave path
     * is drawn by rasterising its mask on the CPU and uploading it as a texture, every frame it
     * changes - and the bank rebuilt three screen-wide silhouettes (hills, treeline, mid row) every
     * frame, plus two paths per poplar, two per marquee and one per flag, and drew ~36 trees as
     * five shapes each. Five games share this bank (Head Race, Regatta, Race, Collector and Tug of
     * War's far side), so it is now baked once per game:
     *  - the three silhouettes are repeating strips scrolled at their old parallax, drawn by the
     *    very formulas that drew them live (the hills' two waves are rounded to fit one period:
     *    4 and 11 cycles in 6,129 px, the second wave 0.2% longer than before);
     *  - each tree, marquee, valance and boathouse is a sprite; trees still sway, by skewing the
     *    sprite about its foot, and the valances still lift;
     *  - flags are a 24-pose flipbook of the same cloth shape, the pose picked from the same phase.
     * Drawn per frame: ~10 strip tiles, ~36 tree sprites, ~12 marquee sprites, ~12 flags (two
     * blits each), the crowd as before - and no path at all. Bitmaps, at density 1: hills 466 KB,
     * treeline and mid row 200 KB, trees 120 KB, marquees 250 KB, flags 150 KB, crowd 190 KB.
     */
    /** Textures wider than this are split; old mobile GPUs cap textures at 2048 px or so. */
    private static final int STRIP_MAX_PX = 2048;
    /** The far hills' period in px: 4 cycles of the long wave (0.0041/px), 11 of the short. */
    private static final int RIDGE_PERIOD = 6129;
    /** Scallops in one period of the distant treeline, and crowns in the mid row. */
    private static final int LINE_N = 96;
    private static final int MID_N = 64;
    private static final int L_RIDGE = 0;
    private static final int L_LINE = 1;
    private static final int L_MID = 2;
    private static final int LINE_COLOUR = (mix(0xFF2E5A4C, HAZE, 0.32f) & 0x00FFFFFF) | 0xC8000000;
    private static final int MID_COLOUR = (mix(0xFF27553D, HAZE, 0.2f) & 0x00FFFFFF) | 0xEE000000;

    /** One repeating band of baked scenery: chunks side by side make one period. */
    private static final class Strip {
        Bitmap[] chunks;
        float period;
        float chunkW;
        float top;
        float height;
        boolean alphaOnly;
    }

    private Strip ridgeStrip;
    private Strip lineStrip;
    private Strip midStrip;
    private float ridgeBandH = Float.NaN;
    /** Draws the alpha-only bakes (strips, flags) in the colour set on it. */
    private final Paint maskPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF stripDst = new RectF();
    /* Near trees: 6 round (size x leaf colour) and 6 poplars, boxes about the sway pivot. */
    private Bitmap treeAtlas;
    private final Rect[] treeSrc = new Rect[12];
    private final float[] treeBox = new float[12 * 4];
    /* Marquees: body and valance for 3 widths x 6 stripe colours, then the boathouse. */
    private Bitmap tentAtlas;
    private final Rect[] tentSrc = new Rect[3 * 6 * 2 + 1];
    private final float[] tentBox = new float[(3 * 6 * 2 + 1) * 4];
    /* Flags: cloth and fold for each of 24 poses at the four sizes used. */
    private static final int FLAG_FRAMES = 24;
    private static final int FLAG_TENT = 0;
    private static final int FLAG_HOUSE = 1;
    private static final int FLAG_FAN = 2;
    private static final int FLAG_FINISH = 3;
    private static final float[] FLAG_LEN = {11f, 13f, 18f, 36f};
    private static final float[] FLAG_HGT = {5.5f, 7f, 10f, 15f};
    private Bitmap flagAtlas;
    private final Rect[] flagSrc = new Rect[4 * FLAG_FRAMES * 2];
    private final float[] flagBox = new float[4 * 4];
    /* The finish line's chequer, one textured rect instead of a hundred small ones. */
    private Paint checkerPaint;
    private BitmapShader checkerShader;
    private float checkerScale = 1f;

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
     * ripples rather than hinges. Both curves and the fold are set by one phase,
     * {@code theta = time x 6.5 + ph}, so the cloth is a flipbook of baked poses (3.29.0): the
     * shape below is drawn once per pose, and a frame only picks the nearest one.
     */
    private void flag(Canvas c, float x, float y, int size, double theta, int colour) {
        ensureFlags();
        double turns = theta / (2.0 * Math.PI);
        int f = (int) Math.round((turns - Math.floor(turns)) * FLAG_FRAMES) % FLAG_FRAMES;
        int cell = (size * FLAG_FRAMES + f) * 2;
        dst.set(x + flagBox[size * 4], y + flagBox[size * 4 + 1], x + flagBox[size * 4 + 2], y + flagBox[size * 4 + 3]);
        maskPaint.setColor(colour);
        c.drawBitmap(flagAtlas, flagSrc[cell], dst, maskPaint);
        // The fold in shadow where the cloth turns away.
        maskPaint.setColor(withAlpha(dim(colour), 0x90));
        c.drawBitmap(flagAtlas, flagSrc[cell + 1], dst, maskPaint);
    }

    /** The cloth of one flag pose at (0, 0), as the live flag drew it up to 3.28. */
    private static void paintFlagCloth(Canvas cv, Path pth, Paint p, float len, float hgt, double theta) {
        float w1 = (float) Math.sin(theta) * hgt * 0.26f;
        float w2 = (float) Math.sin(theta - 1.5) * hgt * 0.42f;
        pth.rewind();
        pth.moveTo(0f, 0f);
        pth.quadTo(len * 0.5f, w1, len, hgt * 0.1f + w2);
        pth.lineTo(len * 0.97f, hgt * 0.9f + w2);
        pth.quadTo(len * 0.5f, hgt + w1, 0f, hgt);
        pth.close();
        p.setStyle(Paint.Style.FILL);
        cv.drawPath(pth, p);
    }

    /** The fold line of one flag pose at (0, 0). */
    private void paintFlagFold(Canvas cv, Paint p, float len, float hgt, double theta) {
        float w1 = (float) Math.sin(theta) * hgt * 0.26f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(dp(1f), len * 0.12f));
        float fx = len * (0.55f + 0.1f * (float) Math.sin(theta - 0.7));
        cv.drawLine(fx, w1 * 0.9f + hgt * 0.08f, fx, hgt + w1 * 0.9f - hgt * 0.08f, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Bakes the flag flipbook once: ALPHA_8, coloured at draw time. */
    private void ensureFlags() {
        if (flagAtlas != null) {
            return;
        }
        int[] cw = new int[4 * FLAG_FRAMES * 2];
        int[] ch = new int[cw.length];
        for (int s = 0; s < 4; s++) {
            float len = dp(FLAG_LEN[s]);
            float hgt = dp(FLAG_HGT[s]);
            float sw = Math.max(dp(1f), len * 0.12f) * 0.5f;
            // Cloth stays within -0.32h..1.32h, the fold within -0.16h..1.16h plus its cap.
            flagBox[s * 4] = -2f;
            flagBox[s * 4 + 1] = (float) Math.floor(-hgt * 0.32f - sw) - 2f;
            flagBox[s * 4 + 2] = (float) Math.ceil(len) + 2f;
            flagBox[s * 4 + 3] = (float) Math.ceil(hgt * 1.32f + sw) + 2f;
            for (int i = 0; i < FLAG_FRAMES * 2; i++) {
                cw[s * FLAG_FRAMES * 2 + i] = (int) (flagBox[s * 4 + 2] - flagBox[s * 4]);
                ch[s * FLAG_FRAMES * 2 + i] = (int) (flagBox[s * 4 + 3] - flagBox[s * 4 + 1]);
            }
        }
        int[] xs = new int[cw.length];
        int[] ys = new int[cw.length];
        int[] size = pack(cw, ch, xs, ys);
        Bitmap b = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ALPHA_8);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF000000);
        Path pth = new Path();
        for (int s = 0; s < 4; s++) {
            float len = dp(FLAG_LEN[s]);
            float hgt = dp(FLAG_HGT[s]);
            for (int f = 0; f < FLAG_FRAMES; f++) {
                double theta = 2.0 * Math.PI * f / FLAG_FRAMES;
                for (int layer = 0; layer < 2; layer++) {
                    int i = (s * FLAG_FRAMES + f) * 2 + layer;
                    flagSrc[i] = new Rect(xs[i], ys[i], xs[i] + cw[i], ys[i] + ch[i]);
                    cv.save();
                    cv.clipRect(flagSrc[i]);
                    cv.translate(xs[i] - flagBox[s * 4], ys[i] - flagBox[s * 4 + 1]);
                    if (layer == 0) {
                        paintFlagCloth(cv, pth, p, len, hgt, theta);
                    } else {
                        paintFlagFold(cv, p, len, hgt, theta);
                    }
                    cv.restore();
                }
            }
        }
        b.prepareToDraw();
        flagAtlas = b;
    }

    /**
     * Shelf-packs cells into rows no wider than {@link #STRIP_MAX_PX}, one pixel apart so filtered
     * sampling never bleeds a neighbour in. Fills xs/ys; returns the atlas {width, height}.
     */
    private static int[] pack(int[] cw, int[] ch, int[] xs, int[] ys) {
        int x = 0;
        int y = 0;
        int rowH = 0;
        int maxW = 1;
        for (int i = 0; i < cw.length; i++) {
            if (x > 0 && x + cw[i] > STRIP_MAX_PX) {
                x = 0;
                y += rowH + 1;
                rowH = 0;
            }
            xs[i] = x;
            ys[i] = y;
            x += cw[i] + 1;
            rowH = Math.max(rowH, ch[i]);
            maxW = Math.max(maxW, x);
        }
        return new int[]{maxW, Math.max(1, y + rowH)};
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
        // 3.29.0: square ends, not round. An antialiased line is drawn one segment at a time, and a
        // round-capped one is first turned into a filled outline and tessellated - ~300 of them a
        // frame here. A square-capped one is a plain rectangle to the GPU. On dashes 1-2 px thick
        // at 10-20% alpha the ends cannot be told apart.
        paint.setStrokeCap(Paint.Cap.SQUARE);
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

    /* ---------- 3.29.0: the baked bank (see the note on STRIP_MAX_PX) ---------- */

    /** {@code j} mod {@code n}, never negative. */
    private static int wrap(int j, int n) {
        int m = j % n;
        return m < 0 ? m + n : m;
    }

    /** Bakes what the bank draws from bitmaps. Once per game; the hills again only if the band's height changes. */
    private void ensureBank(float bandH) {
        Paint p = null;
        if (lineStrip == null) {
            p = new Paint(Paint.ANTI_ALIAS_FLAG);
            lineStrip = bakeStrip(L_LINE, LINE_N * dp(26f), -dp(40f), dp(40f) + 1f, true, 0f, p);
            midStrip = bakeStrip(L_MID, MID_N * dp(36f), -dp(43f), dp(43f) + 1f, true, 0f, p);
            bakeTrees(p);
            bakeTents(p);
        }
        if (ridgeStrip == null || bandH != ridgeBandH) {
            if (p == null) {
                p = new Paint(Paint.ANTI_ALIAS_FLAG);
            }
            ridgeBandH = bandH;
            // Rows from the highest hilltop (16 dp above the band) to 2 dp below the band's top;
            // under that the hills are solid, and a gradient rect fills them to the waterline.
            ridgeStrip = bakeStrip(L_RIDGE, RIDGE_PERIOD, -dp(17f), dp(19f), false, bandH, p);
        }
    }

    /** One period of a layer in bitmaps no wider than {@link #STRIP_MAX_PX}; y is relative to the layer's anchor line. */
    private Strip bakeStrip(int layer, float period, float top, float height, boolean alphaOnly, float bandH, Paint p) {
        Strip st = new Strip();
        st.period = period;
        st.top = top;
        st.height = height;
        st.alphaOnly = alphaOnly;
        int totalPx = (int) Math.ceil(period);
        int n = Math.max(1, (totalPx + STRIP_MAX_PX - 1) / STRIP_MAX_PX);
        st.chunkW = period / n;
        int bw = Math.max(1, (int) Math.ceil(st.chunkW));
        int bh = Math.max(1, (int) Math.ceil(height));
        st.chunks = new Bitmap[n];
        for (int i = 0; i < n; i++) {
            Bitmap b = Bitmap.createBitmap(bw, bh, alphaOnly ? Bitmap.Config.ALPHA_8 : Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            // Exactly one chunk's width onto exactly the bitmap, so the tiles meet without a seam.
            cv.scale(bw / st.chunkW, bh / height);
            cv.translate(-i * st.chunkW, -top);
            paintLayer(cv, layer, period, bandH, p);
            b.prepareToDraw();
            st.chunks[i] = b;
        }
        return st;
    }

    /**
     * One period of a far layer, by the formulas that drew it live, with each hash-driven crown
     * taken modulo the layer's repeat. Items just outside the period are drawn too, so a crown
     * crossing a tile's edge is whole on both sides of the seam. Alpha layers are drawn in opaque
     * black: only their coverage is kept, the colour comes at draw time.
     */
    private void paintLayer(Canvas cv, int layer, float period, float bandH, Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        Path out = new Path();
        if (layer == L_RIDGE) {
            // Misty hills: the two waves fitted to the period, vertices about 20 dp apart.
            double f1 = 2.0 * Math.PI * 4.0 / period;
            double f2 = 2.0 * Math.PI * 11.0 / period;
            int n = Math.max(1, Math.round(period / dp(20f)));
            float step = period / n;
            out.moveTo(-step, dp(4f));
            for (int i = -1; i <= n + 1; i++) {
                double u = i * step;
                float hgt = dp(8f) + dp(5f) * (float) Math.sin(u * f1) + dp(3f) * (float) Math.sin(u * f2 + 1.3);
                out.lineTo((float) u, dp(1f) - hgt);
            }
            out.lineTo((n + 1) * step, dp(4f));
            out.close();
            p.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
            p.setShader(new LinearGradient(0, -dp(18f), 0, bandH - dp(14f),
                    0xFF4A657E, 0xFF6C869B, Shader.TileMode.CLAMP));
            cv.drawPath(out, p);
            p.setShader(null);
        } else if (layer == L_LINE) {
            // A distant treeline: scalloped crowns, y relative to the bank's foot.
            float gap = dp(26f);
            float base = -dp(16f);
            out.moveTo(-gap, dp(2f));
            out.lineTo(-gap, base);
            for (int j = -1; j <= LINE_N; j++) {
                int k = wrap(j, LINE_N);
                float x = j * gap;
                float crown = dp(10f) + (hash(k * 5 + 3) % 5) * dp(3f);
                out.quadTo(x + gap * 0.5f, base - crown * 2f, x + gap, base);
            }
            out.lineTo((LINE_N + 1) * gap, dp(2f));
            out.close();
            p.setColor(0xFF000000);
            cv.drawPath(out, p);
        } else {
            // The middle row of rounded crowns, upright (it leans as a whole at draw time).
            float gap = dp(36f);
            float base = -dp(13f);
            out.moveTo(-gap, dp(2f));
            out.lineTo(-gap, base);
            for (int j = -1; j <= MID_N; j++) {
                int k = wrap(j, MID_N);
                float x = j * gap;
                float crown = dp(9f) + (hash(k * 11 + 5) % 4) * dp(3.5f);
                out.cubicTo(x + gap * 0.02f, base - crown * 1.9f, x + gap * 0.98f, base - crown * 1.9f, x + gap, base);
            }
            out.lineTo((MID_N + 1) * gap, dp(2f));
            out.close();
            p.setColor(0xFF000000);
            cv.drawPath(out, p);
        }
    }

    /**
     * Scrolls a baked layer by the same offset arithmetic the live layer used. Tiles are drawn edge
     * to edge with a filtered, non-antialiased paint, so no seam can blend in.
     */
    private void drawStrip(Canvas c, Strip st, double offsetPx, float anchorY, int colour, float left, float right) {
        if (st == null) {
            return;
        }
        float off = (float) (offsetPx % st.period);
        if (off < 0f) {
            off += st.period;
        }
        float x0 = -off;   // world position u sits at screen x = u - offset, as the live layers had it
        while (x0 > left) {
            x0 -= st.period;
        }
        Paint bp = st.alphaOnly ? maskPaint : bmpPaint;
        if (st.alphaOnly) {
            maskPaint.setColor(colour);
        }
        float top = anchorY + st.top;
        float bottom = top + st.height;
        for (; x0 < right; x0 += st.period) {
            for (int i = 0; i < st.chunks.length; i++) {
                float cx = x0 + i * st.chunkW;
                if (cx + st.chunkW < left || cx > right) {
                    continue;
                }
                stripDst.set(cx, top, cx + st.chunkW, bottom);
                c.drawBitmap(st.chunks[i], null, stripDst, bp);
            }
        }
    }

    /**
     * The near trees as sprites, unswayed, each about the point it sways from: a round tree about
     * its trunk's foot, a poplar about its base. Positions and colours are the live ones of 3.28.
     */
    private void bakeTrees(Paint p) {
        int[] cw = new int[12];
        int[] ch = new int[12];
        for (int kind = 0; kind < 12; kind++) {
            boolean poplar = kind >= 6;
            float r = dp(15f) + ((kind % 6) / 2) * dp(5f);
            float l, t, rt, b;
            if (poplar) {
                l = -r * 0.5f;
                rt = r * 0.5f;
                t = -r * 2.1f;
                b = 0f;
            } else {
                // Relative to the trunk's foot, 9 dp above the bank's foot.
                float cy = -dp(14f) - r * 0.6f + dp(9f);
                l = -r * 0.92f;
                rt = r * 1.42f;
                t = cy - r * 0.94f;
                b = Math.max(cy + r * 1.08f, Math.max(dp(9f) - dp(10f) + r * 0.4f, 0f));
            }
            treeBox[kind * 4] = (float) Math.floor(l) - 2f;
            treeBox[kind * 4 + 1] = (float) Math.floor(t) - 2f;
            treeBox[kind * 4 + 2] = (float) Math.ceil(rt) + 2f;
            treeBox[kind * 4 + 3] = (float) Math.ceil(b) + 2f;
            cw[kind] = (int) (treeBox[kind * 4 + 2] - treeBox[kind * 4]);
            ch[kind] = (int) (treeBox[kind * 4 + 3] - treeBox[kind * 4 + 1]);
        }
        int[] xs = new int[12];
        int[] ys = new int[12];
        int[] size = pack(cw, ch, xs, ys);
        Bitmap bmp = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Path pth = new Path();
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        for (int kind = 0; kind < 12; kind++) {
            boolean poplar = kind >= 6;
            float r = dp(15f) + ((kind % 6) / 2) * dp(5f);
            int leaf = (kind & 1) == 0 ? 0xFF24523A : 0xFF2F6B45;
            treeSrc[kind] = new Rect(xs[kind], ys[kind], xs[kind] + cw[kind], ys[kind] + ch[kind]);
            cv.save();
            cv.clipRect(treeSrc[kind]);
            cv.translate(xs[kind] - treeBox[kind * 4], ys[kind] - treeBox[kind * 4 + 1]);
            if (poplar) {
                float tall = r * 2.1f;
                pth.rewind();
                pth.moveTo(-r * 0.42f, 0f);
                pth.quadTo(-r * 0.5f, -tall * 0.6f, 0f, -tall);
                pth.quadTo(r * 0.5f, -tall * 0.6f, r * 0.42f, 0f);
                pth.close();
                p.setColor(mix(leaf, 0xFF0A1A12, 0.35f));
                cv.drawPath(pth, p);
                pth.rewind();
                pth.moveTo(-r * 0.36f, -dp(2f));
                pth.quadTo(-r * 0.42f, -tall * 0.6f, 0f, -tall + dp(2f));
                pth.lineTo(-r * 0.05f, -dp(2f));
                pth.close();
                p.setColor(mix(leaf, 0xFF8BC37A, 0.28f));
                cv.drawPath(pth, p);
            } else {
                cv.translate(0f, dp(9f));   // to the bank's foot, where the live code measured from
                float cy = -dp(14f) - r * 0.6f;
                p.setColor(0xFF4A3524);
                cv.drawRect(-dp(2f), cy, dp(2f), -dp(9f), p);
                p.setColor(mix(leaf, 0xFF0A1A12, 0.4f));
                cv.drawCircle(r * 0.1f, cy + r * 0.08f, r, p);
                cv.drawCircle(r * 0.72f, -dp(10f) - r * 0.3f, r * 0.7f, p);
                p.setColor(leaf);
                cv.drawCircle(-r * 0.1f, cy - r * 0.12f, r * 0.82f, p);
                p.setColor(mix(leaf, 0xFF9BD17E, 0.3f));
                cv.drawCircle(-r * 0.3f, cy - r * 0.42f, r * 0.4f, p);
            }
            cv.restore();
        }
        bmp.prepareToDraw();
        treeAtlas = bmp;
    }

    /** Marquee bodies (walls, doorway, roof, pole), their valances, and the boathouse, as sprites. */
    private void bakeTents(Paint p) {
        int n = tentSrc.length;
        int[] cw = new int[n];
        int[] ch = new int[n];
        float eave = -dp(30f);
        float peak = -dp(43f);
        for (int i = 0; i < n; i++) {
            float l, t, r, b;
            if (i == n - 1) {
                float half = dp(30f);
                l = -half - dp(4f);
                r = half + dp(4f);
                t = -dp(44f) - dp(12f);
                b = -dp(11f);
            } else {
                float half = dp(18f) + ((i / 2) / 6) * dp(3f);
                if ((i & 1) == 0) {
                    l = -half - dp(3f);
                    r = half + dp(3f);
                    t = peak - dp(9f);
                    b = -dp(11f);
                } else {
                    l = -half - dp(3f);
                    r = half + dp(6f);
                    t = eave + dp(0.5f) - dp(3f);
                    b = eave + dp(0.5f) + dp(3f);
                }
            }
            tentBox[i * 4] = (float) Math.floor(l) - 2f;
            tentBox[i * 4 + 1] = (float) Math.floor(t) - 2f;
            tentBox[i * 4 + 2] = (float) Math.ceil(r) + 2f;
            tentBox[i * 4 + 3] = (float) Math.ceil(b) + 2f;
            cw[i] = (int) (tentBox[i * 4 + 2] - tentBox[i * 4]);
            ch[i] = (int) (tentBox[i * 4 + 3] - tentBox[i * 4 + 1]);
        }
        int[] xs = new int[n];
        int[] ys = new int[n];
        int[] size = pack(cw, ch, xs, ys);
        Bitmap bmp = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Path pth = new Path();
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        for (int i = 0; i < n; i++) {
            tentSrc[i] = new Rect(xs[i], ys[i], xs[i] + cw[i], ys[i] + ch[i]);
            cv.save();
            cv.clipRect(tentSrc[i]);
            cv.translate(xs[i] - tentBox[i * 4], ys[i] - tentBox[i * 4 + 1]);
            if (i == n - 1) {
                paintBoathouse(cv, p, pth);
            } else {
                float half = dp(18f) + ((i / 2) / 6) * dp(3f);
                int stripe = SHIRTS[(i / 2) % 6];
                if (stripe == 0xFFFFFFFF) {
                    stripe = 0xFF35D0BA;
                }
                if ((i & 1) == 0) {
                    p.setColor(0xFFDDE3E8);
                    cv.drawRect(-half + dp(2f), eave, half - dp(2f), -dp(11f), p);
                    p.setColor(0xFFB9C2CB);
                    cv.drawRect(0f, eave, half - dp(2f), -dp(11f), p);   // shaded side
                    p.setColor(0xFF2A3038);
                    cv.drawRect(-dp(5f), eave + dp(5f), dp(5f), -dp(11f), p); // doorway
                    pth.rewind();
                    pth.moveTo(-half - dp(3f), eave);
                    pth.lineTo(0f, peak);
                    pth.lineTo(0f, eave);
                    pth.close();
                    p.setColor(stripe);
                    cv.drawPath(pth, p);
                    pth.rewind();
                    pth.moveTo(0f, peak);
                    pth.lineTo(half + dp(3f), eave);
                    pth.lineTo(0f, eave);
                    pth.close();
                    p.setColor(0xFFF4F6F8);
                    cv.drawPath(pth, p);
                    p.setColor(stripe);
                    cv.drawRect(-dp(0.8f), peak - dp(9f), dp(0.8f), peak, p);
                } else {
                    // Scalloped valance along the eave; it lifts in the breeze at draw time.
                    p.setColor(stripe);
                    for (float vx = -half; vx < half - dp(0.01f); vx += dp(6f)) {
                        cv.drawCircle(vx + dp(3f), eave + dp(0.5f), dp(3f), p);
                    }
                }
            }
            cv.restore();
        }
        bmp.prepareToDraw();
        tentAtlas = bmp;
    }

    /** Index into tentSrc / tentBox of a marquee's body (+1 for its valance). */
    private static int tentCell(int halfIndex, int shirt) {
        return (halfIndex * 6 + shirt) * 2;
    }

    /** Blits a marquee or boathouse sprite with its anchor at (x, y). */
    private void blitTent(Canvas c, int cell, float x, float y) {
        dst.set(x + tentBox[cell * 4], y + tentBox[cell * 4 + 1], x + tentBox[cell * 4 + 2], y + tentBox[cell * 4 + 3]);
        c.drawBitmap(tentAtlas, tentSrc[cell], dst, bmpPaint);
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
        ensureBank(bottom - top);
        c.save();
        c.clipRect(0, top - dp(20f), w, bottom);
        paint.setStyle(Paint.Style.FILL);

        // 1. Far hills, deep in the haze. Opaque, and never lower than the top of the band, so
        //    they are the band's backdrop: callers paint their sky only down to {@code top}, and
        //    the gaps between the old trees showed the bare background there as a black stripe.
        //    3.29.0: the solid body is one gradient rect, the hilltops a baked strip over it.
        paint.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        paint.setShader(ridgeShader);
        c.drawRect(0, top + dp(1f), w, bottom, paint);
        paint.setShader(null);
        drawStrip(c, ridgeStrip, metres * ppm * 0.06, top, 0, 0f, w);

        // 2. A distant treeline, softer and bluer than the near one: scalloped crowns.
        drawStrip(c, lineStrip, metres * ppm * 0.18, bottom, LINE_COLOUR, 0f, w);

        // 2b. A middle row of rounded crowns at its own rate, swaying slowly: the third depth.
        //     The row leans about its foot as one (it was ~1 px per crown, out of step).
        float midBase = bottom - dp(13f);
        float lean = (float) Math.sin(time * 0.9) * dp(1.6f) / (1.9f * dp(14f));
        c.save();
        c.translate(0f, midBase);
        c.skew(-lean, 0f);
        c.translate(0f, -midBase);
        drawStrip(c, midStrip, metres * ppm * 0.26, bottom, MID_COLOUR, -dp(4f), w + dp(4f));
        c.restore();

        // 3. Near trees: a trunk, a dark canopy, a lit crown up toward the sky and a highlight,
        //    the crown swaying more than the base. Every fifth is a poplar, tall and narrow.
        //    3.29.0: each is a sprite skewed about its foot, which moves the crown by about what
        //    the live shapes moved (0.85 x sway at the lit crown, 1.5 x at a poplar's tip).
        float treeGap = dp(58f);
        double treeScroll = metres * ppm * 0.35;
        float off = (float) (treeScroll % treeGap);
        for (float x = -off - treeGap; x < w + treeGap; x += treeGap) {
            int k = (int) Math.floor((x + treeScroll) / treeGap + 0.5);
            int ri = Math.abs(k * 7) % 3;
            float r = dp(15f) + ri * dp(5f);
            float sway = (float) (Math.sin(time * 1.15 + k * 0.9) + 0.4 * Math.sin(time * 2.7 + k * 2.3)) * dp(1.6f);
            boolean poplar = Math.abs(k) % 5 == 2;
            int kind = (poplar ? 6 : 0) + ri * 2 + ((k & 1) == 0 ? 0 : 1);
            float px;
            float py;
            float skew;
            if (poplar) {
                px = x + dp(6f);
                py = bottom - dp(11f);
                skew = sway * 1.5f / (r * 2.1f);
            } else {
                px = x;
                py = bottom - dp(9f);
                skew = sway * 0.85f / (dp(5f) + r * 0.72f);
            }
            c.save();
            c.translate(px, py);
            c.skew(-skew, 0f);
            dst.set(treeBox[kind * 4], treeBox[kind * 4 + 1], treeBox[kind * 4 + 2], treeBox[kind * 4 + 3]);
            c.drawBitmap(treeAtlas, treeSrc[kind], dst, bmpPaint);
            c.restore();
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
            int shirt = hash(k * 7 + 2) % SHIRTS.length;
            int stripe = SHIRTS[shirt];
            if (stripe == 0xFFFFFFFF) {
                stripe = 0xFF35D0BA;
            }
            int cell = tentCell(hash(k * 11) % 3, shirt);
            blitTent(c, cell, tx, bottom);
            // Scalloped valance along the eave, lifting in the breeze.
            float lift = (float) Math.sin(time * 3.1 + k) * dp(0.8f);
            blitTent(c, cell + 1, tx, bottom + lift);
            flag(c, tx + dp(0.8f), bottom - dp(43f) - dp(9f), FLAG_TENT, time * 6.5 + k * 1.7f, stripe);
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
                paint.setStrokeCap(Paint.Cap.SQUARE);   // a plain quad to the GPU (see drawWaterLife)
                c.drawLine(fx + dp(4f), ground - dp(14f) - jump, fx + dp(4f) + swing, ground - dp(44f) - jump, paint);
                paint.setStyle(Paint.Style.FILL);
                flag(c, fx + dp(4f) + swing, ground - dp(44f) - jump, FLAG_FAN, time * (1.0 + cheer) * 6.5 + k,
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
        paint.setStrokeCap(Paint.Cap.SQUARE);   // plain quads to the GPU, see drawWaterLife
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
        blitTent(c, tentSrc.length - 1, tx, bottom);
        // Club flag on the ridge.
        flag(c, tx + dp(0.7f), bottom - dp(44f) - dp(12f), FLAG_HOUSE, time * 6.5 + k * 2.3f,
                SHIRTS[hash(k * 13) % SHIRTS.length]);
    }

    /** The boathouse's walls, bays, roof and flagpole at (0, 0) = its foot, for baking. */
    private void paintBoathouse(Canvas c, Paint p, Path pth) {
        float tx = 0f;
        float half = dp(30f);
        float base = -dp(11f);
        float eave = -dp(31f);
        float peak = -dp(44f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFDCD2BE);
        c.drawRect(tx - half, eave, tx + half, base, p);
        p.setColor(0xFFBCB09A);
        c.drawRect(tx + half * 0.35f, eave, tx + half, base, p);
        // Two open bays with boats on the racks.
        p.setColor(0xFF22262C);
        c.drawRect(tx - half + dp(5f), eave + dp(6f), tx - dp(3f), base, p);
        c.drawRect(tx + dp(3f), eave + dp(6f), tx + half - dp(5f), base, p);
        p.setColor(0xFFE9EEF2);
        c.drawRect(tx - half + dp(6f), eave + dp(10f), tx - dp(4f), eave + dp(11.5f), p);
        c.drawRect(tx + dp(4f), eave + dp(14f), tx + half - dp(6f), eave + dp(15.5f), p);
        p.setColor(0xFFF5C518);
        c.drawRect(tx - half + dp(6f), eave + dp(15f), tx - dp(4f), eave + dp(16.5f), p);
        // Roof.
        pth.rewind();
        pth.moveTo(tx - half - dp(4f), eave + dp(1f));
        pth.lineTo(tx, peak);
        pth.lineTo(tx + half + dp(4f), eave + dp(1f));
        pth.close();
        p.setColor(0xFF2F5546);
        c.drawPath(pth, p);
        pth.rewind();
        pth.moveTo(tx, peak);
        pth.lineTo(tx + half + dp(4f), eave + dp(1f));
        pth.lineTo(tx, eave + dp(1f));
        pth.close();
        p.setColor(0xFF22423A);
        c.drawPath(pth, p);
        // The club flag's pole on the ridge; the flag itself flies live.
        p.setColor(0xFFB8C2CC);
        c.drawRect(tx - dp(0.7f), peak - dp(12f), tx + dp(0.7f), peak, p);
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
        // The two columns of chequers, starting white at the top left: one rect textured with a
        // repeating two-by-two tile (3.29.0), where it was a rect per square - ~120 on a tall course.
        ensureChecker(cell);
        c.save();
        c.translate(x - cell, top);   // the tile starts at the top-left square, as the rows did
        c.drawRect(0f, 0f, cell * 2f, bottom - top, checkerPaint);
        c.restore();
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
        flag(c, x + dp(2f), top - dp(46f), FLAG_FINISH, time * 6.5, 0xFFF0655D);
    }

    /** The chequer tile: two squares by two, a texel per pixel, so filtering only touches the edges. */
    private void ensureChecker(float cell) {
        if (checkerShader != null) {
            return;
        }
        int px = Math.max(1, Math.round(cell));
        checkerScale = cell / px;
        Bitmap b = Bitmap.createBitmap(px * 2, px * 2, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint();
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 2; col++) {
                p.setColor(((row + col) & 1) == 0 ? 0xEEFFFFFF : 0xEE111111);
                cv.drawRect(col * px, row * px, (col + 1) * px, (row + 1) * px, p);
            }
        }
        b.prepareToDraw();
        checkerShader = new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        Matrix m = new Matrix();
        m.setScale(checkerScale, checkerScale);
        checkerShader.setLocalMatrix(m);
        checkerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        checkerPaint.setShader(checkerShader);
    }
}
