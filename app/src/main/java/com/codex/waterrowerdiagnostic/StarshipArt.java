package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The sprites of STARSHIP, drawn once into bitmaps.
 *
 * <p>The tablet's GPU is the bottleneck (Zombie Run measured 46 ms frames with 2 ms of render), so
 * everything detailed - the hero ship's plating, rust and windows, the asteroids' craters, the
 * enemy hulls - is painted here with paths and gradients exactly once, and the game only ever
 * blits the result. A blit is one textured quad however much detail is in it.
 *
 * <p>Every sprite is original: the ship is ours, the Varrak and the Choir are ours.
 */
final class StarshipArt {

    /* ---- the hero ship, side view, bow to the right. Anchors are fractions of the bitmap. ---- */
    static final float SIDE_ASPECT = 0.36f;
    /** Engine bell mouths, at the left edge. */
    static final float SIDE_NOZZLE_X = 0.012f;
    static final float[] SIDE_NOZZLE_Y = {0.39f, 0.505f, 0.62f};
    static final float SIDE_REACTOR_X = 0.47f;
    static final float SIDE_REACTOR_Y = 0.53f;
    /** Running lights: bow, fin tip, stern. */
    static final float[] SIDE_LIGHTS = {0.995f, 0.517f, 0.540f, 0.04f, 0.07f, 0.33f};

    /* ---- the hero ship from behind. ---- */
    static final float REAR_ASPECT = 0.63f;
    static final float[] REAR_ENGINES = {0.50f, 0.40f, 0.397f, 0.61f, 0.603f, 0.61f};
    static final float REAR_ENGINE_R = 0.072f;

    /* ---- the hover skiff, side view, nose to the right. ---- */
    static final float SKIFF_ASPECT = 0.37f;
    static final float[] SKIFF_NOZZLES = {0.0f, 0.575f, 0.0f, 0.665f};
    static final float[] SKIFF_PADS = {0.29f, 0.79f, 0.70f, 0.79f};
    /** Rower geometry on the deck: footboard x, seat-at-catch x, seat-at-finish x, seat y. */
    static final float SKIFF_FOOT_X = 0.20f;
    static final float SKIFF_SEAT_Y = 0.49f;
    static final float SKIFF_AI_X = 0.815f;
    static final float SKIFF_AI_Y = 0.41f;
    /** Wedge's size on the skiff, in skiff design units per wedge unit. */
    static final float SKIFF_AI_S = 1.3f;
    /** Wedge in its portrait cell (100 units square): centre and scale. */
    static final float PORTRAIT_AI_X = 50f;
    static final float PORTRAIT_AI_Y = 56f;
    static final float PORTRAIT_AI_S = 1.3f;

    private StarshipArt() {
    }

    private static Paint fill() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        return p;
    }

    private static Paint stroke(float width) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        return p;
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF, aa = (a >>> 24);
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF, ba = (b >>> 24);
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    /* ================================================================ hero ship, side ===== */

    /** The Rusty Oar from the side: a stolen Varrak-built warship, battered, rusted, ours. */
    static Bitmap shipSide(int width, boolean named) {
        int height = Math.round(width * SIDE_ASPECT);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 1000f;
        c.scale(k, k);
        java.util.Random r = new java.util.Random(7);
        Paint f = fill();
        Paint s = stroke(2f);

        // Reactor ring behind the hull: the far half of the band.
        s.setStrokeWidth(26f);
        s.setColor(0xFF20262F);
        RectF ring = new RectF(436, 34, 504, 348);
        c.drawOval(ring, s);

        // Ventral keel and dorsal fin first, so the hull overlaps their roots.
        Path keel = new Path();
        keel.moveTo(330, 262);
        keel.lineTo(372, 322);
        keel.lineTo(470, 330);
        keel.lineTo(530, 270);
        keel.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 262, 0, 330, 0xFF4C5664, 0xFF1C2129, Shader.TileMode.CLAMP));
        c.drawPath(keel, f);
        Path fin = new Path();
        fin.moveTo(430, 74);
        fin.lineTo(520, 12);
        fin.lineTo(560, 14);
        fin.lineTo(545, 74);
        fin.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 12, 0, 74, 0xFF8995A6, 0xFF3D4653, Shader.TileMode.CLAMP));
        c.drawPath(fin, f);
        f.setShader(null);
        f.setColor(0xFFC8642E);
        c.drawRect(470, 44, 548, 52, f);

        // Engine block and the three bells.
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 100, 0, 260, 0xFF6B7584, 0xFF22272F, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(22, 104, 132, 256), 14, 14, f);
        f.setShader(null);
        float[] ny = {140, 182, 224};
        for (float y : ny) {
            Path bell = new Path();
            bell.moveTo(44, y - 15);
            bell.lineTo(4, y - 22);
            bell.lineTo(4, y + 22);
            bell.lineTo(44, y + 15);
            bell.close();
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, y - 22, 0, y + 22, 0xFF7C8592, 0xFF1F242B, Shader.TileMode.CLAMP));
            c.drawPath(bell, f);
            f.setShader(null);
            f.setColor(0xFF0B0E12);
            c.drawRect(4, y - 17, 10, y + 17, f);
        }

        // The hull.
        Path hull = new Path();
        hull.moveTo(70, 116);
        hull.lineTo(200, 102);
        hull.lineTo(330, 92);
        hull.lineTo(420, 72);
        hull.lineTo(600, 70);
        hull.lineTo(655, 92);
        hull.lineTo(820, 120);
        hull.lineTo(935, 160);
        hull.lineTo(998, 187);
        hull.lineTo(935, 210);
        hull.lineTo(820, 240);
        hull.lineTo(640, 264);
        hull.lineTo(470, 278);
        hull.lineTo(300, 264);
        hull.lineTo(180, 252);
        hull.lineTo(70, 244);
        hull.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 70, 0, 278,
                new int[] {0xFF95A1B2, 0xFF667283, 0xFF404A58, 0xFF232931},
                new float[] {0f, 0.3f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(hull, f);
        f.setShader(null);

        c.save();
        c.clipPath(hull);
        // Plating: broken seams in uneven runs, so it reads as panels rather than ruled paper.
        s.setStrokeWidth(2f);
        s.setColor(0x5A10141A);
        float[] seams = {128, 152, 196, 226, 250};
        for (float y : seams) {
            float x = 70 + r.nextFloat() * 40;
            while (x < 990) {
                float len = 60 + r.nextFloat() * 170;
                c.drawLine(x, y + r.nextFloat() * 3, Math.min(990, x + len), y + r.nextFloat() * 3, s);
                x += len + 16 + r.nextFloat() * 40;
            }
        }
        for (int i = 0; i < 26; i++) {
            float x = 90 + r.nextFloat() * 880;
            float y0 = 80 + r.nextFloat() * 120;
            c.drawLine(x, y0, x + r.nextFloat() * 6 - 3, y0 + 30 + r.nextFloat() * 70, s);
        }
        // Lighter and darker panels, a patchwork of repairs.
        for (int i = 0; i < 22; i++) {
            float x = 90 + r.nextFloat() * 840;
            float y = 90 + r.nextFloat() * 160;
            f.setColor(r.nextBoolean() ? 0x16FFFFFF : 0x22000000);
            c.drawRect(x, y, x + 30 + r.nextFloat() * 70, y + 12 + r.nextFloat() * 22, f);
        }
        // Rust, streaking down from seams.
        for (int i = 0; i < 34; i++) {
            float x = 80 + r.nextFloat() * 860;
            float y = 100 + r.nextFloat() * 150;
            f.setColor(r.nextInt(3) == 0 ? 0x70A0532A : 0x508A4A2A);
            c.drawOval(new RectF(x, y, x + 8 + r.nextFloat() * 34, y + 5 + r.nextFloat() * 12), f);
            f.setColor(0x387A3E22);
            c.drawRect(x + 3, y + 6, x + 6, y + 18 + r.nextFloat() * 30, f);
        }
        // Faded orange stripe.
        f.setColor(0x9AC8642E);
        c.drawRect(140, 204, 860, 211, f);
        f.setColor(0x66C8642E);
        c.drawRect(620, 214, 900, 218, f);
        // Windows: two rows, mostly lit.
        for (int row = 0; row < 2; row++) {
            float y = row == 0 ? 138 : 232;
            for (float x = 210; x < 840; x += 13) {
                if (r.nextInt(9) == 0) {
                    x += 20;
                    continue;
                }
                boolean lit = r.nextInt(4) != 0;
                f.setColor(lit ? (r.nextInt(5) == 0 ? 0xFFFFE6A8 : 0xFFFFC870) : 0xFF1A1F27);
                c.drawRect(x, y, x + 6, y + 4, f);
            }
        }
        // Top rim light.
        s.setStrokeWidth(3f);
        s.setColor(0x90D8E2EE);
        Path rim = new Path();
        rim.moveTo(72, 118);
        rim.lineTo(200, 104);
        rim.lineTo(330, 94);
        rim.lineTo(420, 74);
        rim.lineTo(600, 72);
        rim.lineTo(655, 94);
        rim.lineTo(820, 122);
        rim.lineTo(935, 162);
        c.drawPath(rim, s);
        c.restore();

        // Prow jaw: a dark sensor slit with a red eye in it (lit at runtime).
        Path jaw = new Path();
        jaw.moveTo(870, 182);
        jaw.lineTo(992, 187);
        jaw.lineTo(870, 196);
        jaw.close();
        f.setColor(0xFF0A0D11);
        c.drawPath(jaw, f);

        // Near half of the reactor ring, over the hull.
        s.setStrokeWidth(24f);
        s.setColor(0xFF2E3640);
        c.drawArc(ring, -90, 180, false, s);
        s.setStrokeWidth(6f);
        s.setColor(0xFF8794A6);
        c.drawArc(new RectF(444, 42, 496, 340), -80, 160, false, s);
        // Slot where the plasma shows; lit at runtime.
        s.setStrokeWidth(8f);
        s.setColor(0xFF0B1016);
        c.drawArc(new RectF(426, 24, 514, 358), -70, 140, false, s);

        // Turrets.
        float[][] turrets = {{300, 92, -1}, {700, 100, -1}, {610, 262, 1}, {250, 256, 1}};
        for (float[] t : turrets) {
            f.setColor(0xFF4B5563);
            c.drawCircle(t[0], t[1], 13, f);
            s.setStrokeWidth(5f);
            s.setColor(0xFF2B323B);
            c.drawLine(t[0], t[1], t[0] + 30, t[1] + t[2] * 8, s);
        }

        if (named) {
            // Hand-painted, a little crooked, with drips - the hero did it when Wedge was not looking.
            Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(0xD8EDE6D2);
            text.setTextSize(30f);
            text.setFakeBoldText(true);
            text.setLetterSpacing(0.08f);
            c.save();
            c.rotate(-2.5f, 700, 190);
            c.drawText("RUSTY OAR", 640, 196, text);
            c.restore();
            f.setColor(0xA8EDE6D2);
            c.drawRect(668, 196, 670, 210, f);
            c.drawRect(731, 194, 733, 214, f);
            c.drawRect(802, 192, 804, 204, f);
        }
        return b;
    }

    /* ================================================================ hero ship, rear ===== */

    /** The Rusty Oar from behind, for the chase cameras: ring, fin, keel and three engine bells. */
    static Bitmap shipRear(int width) {
        int height = Math.round(width * REAR_ASPECT);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 600f;
        c.scale(k, k);
        java.util.Random r = new java.util.Random(11);
        Paint f = fill();
        Paint s = stroke(2f);
        float cx = 300;
        float cy = 200;

        // The reactor ring, a band around the hull, with four struts.
        s.setStrokeWidth(30f);
        s.setColor(0xFF262D37);
        c.drawOval(new RectF(cx - 250, cy - 150, cx + 250, cy + 150), s);
        s.setStrokeWidth(6f);
        s.setColor(0xFF7E8B9C);
        c.drawArc(new RectF(cx - 262, cy - 162, cx + 262, cy + 162), 190, 160, false, s);
        s.setStrokeWidth(8f);
        s.setColor(0xFF0C1117);
        c.drawOval(new RectF(cx - 238, cy - 138, cx + 238, cy + 138), s);
        s.setStrokeWidth(14f);
        s.setColor(0xFF3A434F);
        c.drawLine(cx - 120, cy - 60, cx - 200, cy - 110, s);
        c.drawLine(cx + 120, cy - 60, cx + 200, cy - 110, s);
        c.drawLine(cx - 120, cy + 60, cx - 200, cy + 110, s);
        c.drawLine(cx + 120, cy + 60, cx + 200, cy + 110, s);

        // Fin and keel.
        Path fin = new Path();
        fin.moveTo(cx - 16, cy - 90);
        fin.lineTo(cx - 6, 6);
        fin.lineTo(cx + 8, 6);
        fin.lineTo(cx + 16, cy - 90);
        fin.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(cx - 16, 0, cx + 16, 0, 0xFF8995A6, 0xFF2F3742, Shader.TileMode.CLAMP));
        c.drawPath(fin, f);
        Path keel = new Path();
        keel.moveTo(cx - 40, cy + 90);
        keel.lineTo(cx - 22, cy + 170);
        keel.lineTo(cx + 22, cy + 170);
        keel.lineTo(cx + 40, cy + 90);
        keel.close();
        c.drawPath(keel, f);
        f.setShader(null);
        f.setColor(0xFFC8642E);
        c.drawRect(cx - 7, 30, cx + 7, 40, f);

        // Side pods.
        for (int side = -1; side <= 1; side += 2) {
            Path pod = new Path();
            pod.moveTo(cx + side * 120, cy - 10);
            pod.lineTo(cx + side * 215, cy + 22);
            pod.lineTo(cx + side * 215, cy + 52);
            pod.lineTo(cx + side * 120, cy + 50);
            pod.close();
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, cy - 10, 0, cy + 52, 0xFF6E7A8A, 0xFF262C35, Shader.TileMode.CLAMP));
            c.drawPath(pod, f);
            f.setShader(null);
            f.setColor(0xFF0D1015);
            c.drawCircle(cx + side * 205, cy + 37, 9, f);
        }

        // Hull cross-section: an octagon.
        Path hull = new Path();
        hull.moveTo(cx - 70, cy - 100);
        hull.lineTo(cx + 70, cy - 100);
        hull.lineTo(cx + 140, cy - 40);
        hull.lineTo(cx + 140, cy + 50);
        hull.lineTo(cx + 80, cy + 100);
        hull.lineTo(cx - 80, cy + 100);
        hull.lineTo(cx - 140, cy + 50);
        hull.lineTo(cx - 140, cy - 40);
        hull.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, cy - 100, 0, cy + 100,
                new int[] {0xFF9AA6B7, 0xFF5C6878, 0xFF2A313B}, new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(hull, f);
        f.setShader(null);
        c.save();
        c.clipPath(hull);
        for (int i = 0; i < 18; i++) {
            float x = cx - 140 + r.nextFloat() * 280;
            float y = cy - 100 + r.nextFloat() * 200;
            f.setColor(r.nextInt(3) == 0 ? 0x709A522A : 0x22000000);
            c.drawOval(new RectF(x, y, x + 8 + r.nextFloat() * 26, y + 5 + r.nextFloat() * 12), f);
        }
        s.setStrokeWidth(2f);
        s.setColor(0x50101418);
        c.drawLine(cx - 140, cy - 40, cx + 140, cy - 40, s);
        c.drawLine(cx - 140, cy + 50, cx + 140, cy + 50, s);
        c.drawLine(cx - 60, cy - 100, cx - 60, cy + 100, s);
        c.drawLine(cx + 60, cy - 100, cx + 60, cy + 100, s);
        f.setColor(0x99C8642E);
        c.drawRect(cx - 140, cy + 60, cx + 140, cy + 67, f);
        c.restore();
        s.setStrokeWidth(3f);
        s.setColor(0x90D8E2EE);
        c.drawLine(cx - 70, cy - 99, cx + 70, cy - 99, s);

        // Engine bells: dark throats, lit at runtime.
        float[] ex = {REAR_ENGINES[0], REAR_ENGINES[2], REAR_ENGINES[4]};
        float[] ey = {REAR_ENGINES[1], REAR_ENGINES[3], REAR_ENGINES[5]};
        for (int i = 0; i < 3; i++) {
            float x = ex[i] * 600;
            float y = ey[i] * 600 * REAR_ASPECT;
            float rr = REAR_ENGINE_R * 600;
            f.setColor(0xFFFFFFFF);
            f.setShader(new RadialGradient(x - rr * 0.3f, y - rr * 0.3f, rr * 1.5f, 0xFF9AA4B2, 0xFF262C34,
                    Shader.TileMode.CLAMP));
            c.drawCircle(x, y, rr * 1.22f, f);
            f.setShader(null);
            f.setColor(0xFF080A0E);
            c.drawCircle(x, y, rr, f);
            s.setStrokeWidth(3f);
            s.setColor(0xFF4A5462);
            c.drawCircle(x, y, rr * 0.82f, s);
        }
        return b;
    }

    /* ================================================================ the skiff ===== */

    /** A depot hover skiff with a rowing rig bolted to its deck, and Wedge strapped to the nose. */
    static Bitmap skiff(int width) {
        int height = Math.round(width * SKIFF_ASPECT);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 600f;
        c.scale(k, k);
        Paint f = fill();
        Paint s = stroke(3f);

        // Rear thrusters.
        for (int i = 0; i < 2; i++) {
            float y = i == 0 ? 127 : 146;
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, y - 9, 0, y + 9, 0xFF7C8070, 0xFF2A2C24, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, y - 9, 46, y + 9), 4, 4, f);
            f.setShader(null);
            f.setColor(0xFF0B0C0A);
            c.drawRect(0, y - 6, 5, y + 6, f);
        }
        // Hull.
        Path hull = new Path();
        hull.moveTo(34, 116);
        hull.lineTo(500, 110);
        hull.lineTo(594, 88);
        hull.lineTo(580, 130);
        hull.lineTo(505, 164);
        hull.lineTo(90, 170);
        hull.lineTo(36, 156);
        hull.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 88, 0, 170,
                new int[] {0xFF9AA084, 0xFF6C7357, 0xFF3A3F2D}, new float[] {0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(hull, f);
        f.setShader(null);
        c.save();
        c.clipPath(hull);
        java.util.Random r = new java.util.Random(3);
        for (int i = 0; i < 16; i++) {
            float x = 40 + r.nextFloat() * 540;
            float y = 110 + r.nextFloat() * 56;
            f.setColor(r.nextInt(3) == 0 ? 0x60402A18 : 0x24000000);
            c.drawOval(new RectF(x, y, x + 10 + r.nextFloat() * 30, y + 4 + r.nextFloat() * 8), f);
        }
        // Hazard stripes on the nose.
        f.setColor(0xFFE0B020);
        c.drawRect(520, 80, 600, 140, f);
        f.setColor(0xFF1A1A14);
        for (int i = 0; i < 6; i++) {
            Path st = new Path();
            float x = 512 + i * 16;
            st.moveTo(x, 140);
            st.lineTo(x + 8, 140);
            st.lineTo(x + 28, 80);
            st.lineTo(x + 20, 80);
            st.close();
            c.drawPath(st, f);
        }
        s.setStrokeWidth(2f);
        s.setColor(0x60101208);
        c.drawLine(40, 138, 560, 132, s);
        c.restore();
        // Hover pads underneath.
        f.setColor(0xFF22251C);
        c.drawRoundRect(new RectF(130, 162, 230, 180), 8, 8, f);
        c.drawRoundRect(new RectF(370, 160, 470, 178), 8, 8, f);
        // Stencil.
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(0xB0E8E4D0);
        t.setTextSize(18f);
        t.setFakeBoldText(true);
        c.drawText("DEPOT 7", 300, 152, t);

        // The rowing rig: rail, footboard and the fan housing at the stern end.
        s.setStrokeWidth(6f);
        s.setColor(0xFF2A2D26);
        c.drawLine(100, 108, 420, 106, s);
        s.setStrokeWidth(3f);
        s.setColor(0xFF9EA39A);
        c.drawLine(100, 104, 420, 102, s);
        // Footboard, angled toward the stern.
        s.setStrokeWidth(8f);
        s.setColor(0xFF3B3F36);
        c.drawLine(112, 108, 128, 70, s);
        // Fan housing.
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(64, 82, 34, 0xFF8A8F80, 0xFF2A2D26, Shader.TileMode.CLAMP));
        c.drawCircle(70, 88, 28, f);
        f.setShader(null);
        f.setColor(0xFF121410);
        c.drawCircle(70, 88, 18, f);

        // Wedge, strapped to the nose with cargo straps.
        float mx = SKIFF_AI_X * 600;
        float my = SKIFF_AI_Y * 600 * SKIFF_ASPECT;
        drawWedge(c, mx, my, SKIFF_AI_S);
        s.setStrokeWidth(4f);
        s.setColor(0xFFB0381E);
        float ws = SKIFF_AI_S;
        c.drawLine(mx - 10 * ws, my + 19 * ws, mx - 13 * ws, my + 2 * ws, s);
        c.drawLine(mx + 24 * ws, my + 19 * ws, mx + 21 * ws, my - 17 * ws, s);
        return b;
    }

    /**
     * Wedge's body: a cracked brass doorstop wedge, the slope rising to the right, with one round eye
     * set in its side. About 64 x 42 at scale 1, centred on (cx, cy). The eye's light is drawn live
     * at {@link #WEDGE_EYE_DX}, {@link #WEDGE_EYE_DY} (times the scale) so it can glow while it talks.
     */
    static void drawWedge(Canvas c, float cx, float cy, float scale) {
        Paint f = fill();
        Paint s = stroke(1.6f * scale);
        float k = scale;
        // The top of the slope: a lighter face, giving the wedge its thickness.
        Path top = new Path();
        top.moveTo(cx - 32 * k, cy + 18 * k);
        top.lineTo(cx + 32 * k, cy - 20 * k);
        top.lineTo(cx + 25 * k, cy - 25 * k);
        top.lineTo(cx - 38 * k, cy + 13 * k);
        top.close();
        f.setColor(0xFFF2D58C);
        c.drawPath(top, f);
        // The side face.
        Path side = new Path();
        side.moveTo(cx - 32 * k, cy + 18 * k);
        side.lineTo(cx + 32 * k, cy + 18 * k);
        side.lineTo(cx + 32 * k, cy - 20 * k);
        side.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(cx - 20 * k, cy + 18 * k, cx + 30 * k, cy - 16 * k,
                new int[] {0xFF5A3C12, 0xFFB8862E, 0xFFE2B862}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(side, f);
        f.setShader(null);
        // The flat back edge, in shadow.
        f.setColor(0xFF4A3010);
        c.drawRect(cx + 28 * k, cy - 17 * k, cx + 32 * k, cy + 18 * k, f);
        // Engraved glyphs.
        s.setColor(0xFF6A4614);
        c.drawLine(cx - 12 * k, cy + 13 * k, cx - 2 * k, cy + 13 * k, s);
        c.drawLine(cx - 4 * k, cy + 9 * k, cx - 4 * k, cy + 13 * k, s);
        c.drawLine(cx + 24 * k, cy - 8 * k, cx + 24 * k, cy + 2 * k, s);
        c.drawLine(cx + 20 * k, cy - 4 * k, cx + 24 * k, cy - 4 * k, s);
        // The crack, from the slope down through the face.
        s.setColor(0xFF2A1A06);
        s.setStrokeWidth(1.8f * k);
        c.drawLine(cx - 6 * k, cy + 2 * k, cx - 1 * k, cy + 7 * k, s);
        c.drawLine(cx - 1 * k, cy + 7 * k, cx - 7 * k, cy + 11 * k, s);
        c.drawLine(cx - 7 * k, cy + 11 * k, cx - 3 * k, cy + 17 * k, s);
        // Doorstop scuffs along the tip.
        f.setColor(0x60301E06);
        c.drawOval(new RectF(cx - 30 * k, cy + 12 * k, cx - 16 * k, cy + 18 * k), f);
        // The eye socket; the lens itself is lit at runtime.
        float ex = cx + WEDGE_EYE_DX * k;
        float ey = cy + WEDGE_EYE_DY * k;
        f.setColor(0xFF1A1208);
        c.drawCircle(ex, ey, (WEDGE_EYE_R + 2.2f) * k, f);
        f.setColor(0xFF1E5A62);
        c.drawCircle(ex, ey, WEDGE_EYE_R * k, f);
        s.setColor(0xFFF2D58C);
        s.setStrokeWidth(1.2f * k);
        c.drawCircle(ex, ey, (WEDGE_EYE_R + 2.2f) * k, s);
    }

    /** Where Wedge's eye sits relative to its centre, at scale 1, and its radius. */
    static final float WEDGE_EYE_DX = 12f;
    static final float WEDGE_EYE_DY = 5f;
    static final float WEDGE_EYE_R = 6.5f;

    /** Draws Wedge's lit eye: {@code talk} 0..1 brightens and flickers it while it speaks. */
    static void drawWedgeEye(Canvas c, Paint p, float cx, float cy, float scale, float talk) {
        float ex = cx + WEDGE_EYE_DX * scale;
        float ey = cy + WEDGE_EYE_DY * scale;
        Fx.glow(c, ex, ey, (14f + 10f * talk) * scale, ((int) (120 + 130 * talk) << 24) | 0x7FF6FF);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(mix(0xFF3AA8B4, 0xFFE8FFFF, talk));
        c.drawCircle(ex, ey, WEDGE_EYE_R * scale, p);
        p.setColor(0xFF0A2A30);
        c.drawCircle(ex + 1.2f * scale, ey, WEDGE_EYE_R * 0.42f * scale, p);
        p.setColor(0xD0FFFFFF);
        c.drawCircle(ex - 2f * scale, ey - 2f * scale, 1.6f * scale, p);
    }

    /* ================================================================ enemies ===== */

    /** A Varrak hover drone, side view, facing right. */
    static Bitmap drone(int width) {
        int height = Math.round(width * 0.62f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 220f;
        c.scale(k, k);
        Paint f = fill();
        Paint s = stroke(4f);
        // Rotor nacelles with blurred discs.
        for (int i = 0; i < 2; i++) {
            float x = i == 0 ? 52 : 160;
            s.setStrokeWidth(6f);
            s.setColor(0xFF33282A);
            c.drawLine(x, 44, x, 28, s);
            f.setColor(0x55B8A8A0);
            c.drawOval(new RectF(x - 46, 18, x + 46, 30), f);
            f.setColor(0x90E8D8D0);
            c.drawRect(x - 46, 23, x + 46, 25, f);
        }
        // Body.
        Path body = new Path();
        body.moveTo(24, 70);
        body.cubicTo(30, 38, 150, 36, 196, 62);
        body.lineTo(206, 76);
        body.cubicTo(170, 104, 60, 108, 24, 70);
        body.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 36, 0, 106, 0xFF7A5E58, 0xFF231819, Shader.TileMode.CLAMP));
        c.drawPath(body, f);
        f.setShader(null);
        // Armour plates and the Varrak stencil of three bars.
        f.setColor(0x40000000);
        c.drawRect(70, 50, 74, 96, f);
        c.drawRect(120, 48, 124, 98, f);
        f.setColor(0xFFC04020);
        c.drawRect(86, 58, 108, 62, f);
        c.drawRect(86, 66, 108, 70, f);
        c.drawRect(86, 74, 108, 78, f);
        // Eye socket (the eye is lit at runtime) and the gun.
        f.setColor(0xFF0C0808);
        c.drawCircle(184, 70, 11, f);
        s.setStrokeWidth(7f);
        s.setColor(0xFF2A2020);
        c.drawLine(120, 100, 214, 108, s);
        s.setStrokeWidth(3f);
        s.setColor(0xFF8A7A70);
        c.drawLine(120, 98, 210, 105, s);
        return b;
    }

    /** A Varrak hunter seen head-on, for the rear camera. */
    static Bitmap hunter(int width) {
        int height = Math.round(width * 0.58f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 240f;
        c.scale(k, k);
        Paint f = fill();
        for (int side = -1; side <= 1; side += 2) {
            Path wing = new Path();
            wing.moveTo(120 + side * 20, 62);
            wing.lineTo(120 + side * 112, 104);
            wing.lineTo(120 + side * 116, 122);
            wing.lineTo(120 + side * 26, 88);
            wing.close();
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, 60, 0, 122, 0xFF8A5A4A, 0xFF2A1612, Shader.TileMode.CLAMP));
            c.drawPath(wing, f);
            f.setShader(null);
            f.setColor(0xFF3A221C);
            c.drawRect(120 + side * 112 - 4, 96, 120 + side * 112 + 4, 130, f);
        }
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(108, 56, 50, 0xFFA07060, 0xFF2A1612, Shader.TileMode.CLAMP));
        c.drawCircle(120, 68, 36, f);
        f.setShader(null);
        // Mandibles.
        Paint s = stroke(6f);
        s.setColor(0xFF2A1612);
        c.drawLine(104, 92, 96, 118, s);
        c.drawLine(136, 92, 144, 118, s);
        f.setColor(0xFF0A0606);
        c.drawRoundRect(new RectF(96, 56, 144, 72), 6, 6, f);
        return b;
    }

    /** A Varrak cruiser in profile, bow to the right: segmented, armoured, with mandible prows. */
    static Bitmap cruiser(int width, int seed) {
        int height = Math.round(width * 0.3f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 900f;
        c.scale(k, k);
        java.util.Random r = new java.util.Random(seed);
        Paint f = fill();
        Paint s = stroke(5f);
        // Mandibles.
        s.setStrokeWidth(14f);
        s.setColor(0xFF2E1814);
        Path m = new Path();
        m.moveTo(760, 110);
        m.quadTo(860, 90, 892, 124);
        c.drawPath(m, s);
        m.reset();
        m.moveTo(760, 160);
        m.quadTo(860, 182, 892, 146);
        c.drawPath(m, s);
        // Segments, decreasing toward the stern.
        float[] segX = {40, 170, 300, 440, 590};
        float[] segW = {150, 150, 160, 170, 200};
        float[] segH = {90, 120, 150, 170, 150};
        for (int i = 0; i < segX.length; i++) {
            float cy = 135;
            RectF seg = new RectF(segX[i], cy - segH[i] / 2f, segX[i] + segW[i], cy + segH[i] / 2f);
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, seg.top, 0, seg.bottom,
                    new int[] {0xFF8A5A48, 0xFF5A3428, 0xFF24120E}, new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(seg, 30, 40, f);
            f.setShader(null);
            // Ribs.
            f.setColor(0x50000000);
            for (int j = 1; j < 4; j++) {
                float x = seg.left + seg.width() * j / 4f;
                c.drawRect(x, seg.top + 8, x + 4, seg.bottom - 8, f);
            }
            // Windows.
            for (int j = 0; j < 10; j++) {
                float x = seg.left + 14 + r.nextFloat() * (seg.width() - 28);
                float y = seg.top + 16 + r.nextFloat() * (seg.height() - 32);
                f.setColor(r.nextInt(3) == 0 ? 0xFFFF9A40 : 0xFFE0602A);
                c.drawRect(x, y, x + 5, y + 3, f);
            }
            // Dorsal spine.
            Path sp = new Path();
            sp.moveTo(seg.left + seg.width() * 0.3f, seg.top + 4);
            sp.lineTo(seg.left + seg.width() * 0.45f, seg.top - 26 - r.nextFloat() * 20);
            sp.lineTo(seg.left + seg.width() * 0.6f, seg.top + 4);
            sp.close();
            f.setColor(0xFF3A1E16);
            c.drawPath(sp, f);
        }
        // Engine glow ports at the stern.
        f.setColor(0xFFFF7A30);
        c.drawRect(30, 112, 44, 124, f);
        c.drawRect(30, 146, 44, 158, f);
        return b;
    }

    /* ================================================================ rocks ===== */

    /** One asteroid, lit from the upper left, with craters. */
    static Bitmap asteroid(int size, int seed) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        java.util.Random r = new java.util.Random(seed * 977L + 5);
        float cx = size / 2f;
        float cy = size / 2f;
        Path p = new Path();
        int n = 15;
        float base = size * 0.40f;
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            float rr = base * (0.80f + r.nextFloat() * 0.22f);
            float x = cx + (float) Math.cos(a) * rr;
            float y = cy + (float) Math.sin(a) * rr * (0.82f + 0.1f * (seed % 3));
            if (i == 0) {
                p.moveTo(x, y);
            } else {
                p.lineTo(x, y);
            }
        }
        p.close();
        Paint f = fill();
        int[] tints = {0xFF8C8276, 0xFF7E7468, 0xFF8A7464, 0xFF6E6A66};
        int tint = tints[seed % tints.length];
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(cx - size * 0.16f, cy - size * 0.18f, size * 0.55f,
                new int[] {mix(tint, 0xFFFFFFFF, 0.25f), tint, mix(tint, 0xFF000000, 0.75f)},
                new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(p, f);
        f.setShader(null);
        c.save();
        c.clipPath(p);
        for (int i = 0; i < 7; i++) {
            float x = cx + (r.nextFloat() - 0.5f) * size * 0.6f;
            float y = cy + (r.nextFloat() - 0.5f) * size * 0.6f;
            float rr = size * (0.03f + r.nextFloat() * 0.07f);
            f.setColor(0x60000000);
            c.drawOval(new RectF(x - rr, y - rr * 0.8f, x + rr, y + rr * 0.8f), f);
            f.setColor(0x40FFFFFF);
            c.drawOval(new RectF(x - rr * 0.6f, y + rr * 0.1f, x + rr * 1.05f, y + rr * 0.85f), f);
            f.setColor(0x70000000);
            c.drawOval(new RectF(x - rr * 0.85f, y - rr * 0.7f, x + rr * 0.7f, y + rr * 0.4f), f);
        }
        // Terminator shadow on the lower right.
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(cx - size * 0.2f, cy - size * 0.2f, cx + size * 0.45f, cy + size * 0.45f,
                0x00000000, 0xA0000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, size, size, f);
        f.setShader(null);
        c.restore();
        return b;
    }

    /* ================================================================ portraits ===== */

    /** Five portraits side by side, {@code cell} pixels square: Wedge, you, Varrak, Choir, dock control. */
    static Bitmap portraits(int cell) {
        Bitmap b = Bitmap.createBitmap(cell * 5, cell, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = cell / 100f;
        Paint f = fill();
        Paint s = stroke(3f);
        // 0: Wedge.
        c.save();
        c.scale(k, k);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(50, 50, 60, 0xFF2A2214, 0xFF0E0B06, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 100, 100, f);
        f.setShader(null);
        drawWedge(c, PORTRAIT_AI_X, PORTRAIT_AI_Y, PORTRAIT_AI_S);
        c.restore();
        // 1: you, a Guard helmet.
        c.save();
        c.translate(cell, 0);
        c.scale(k, k);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(50, 50, 60, 0xFF1C2A26, 0xFF0A100E, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 100, 100, f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(40, 36, 50, 0xFF8E9A72, 0xFF3A4230, Shader.TileMode.CLAMP));
        c.drawCircle(50, 52, 34, f);
        f.setShader(null);
        f.setColor(0xFF3A4230);
        c.drawRect(16, 56, 84, 66, f);
        f.setColor(0xFF101820);
        c.drawRoundRect(new RectF(26, 44, 74, 64), 8, 8, f);
        f.setColor(0x9A6FE8F0);
        c.drawRoundRect(new RectF(30, 47, 52, 52), 3, 3, f);
        s.setStrokeWidth(4f);
        s.setColor(0xFF2A3022);
        c.drawLine(28, 70, 50, 90, s);
        c.drawLine(72, 70, 50, 90, s);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(0xFFE0D8B8);
        t.setTextSize(13f);
        t.setFakeBoldText(true);
        c.drawText("7", 46, 36, t);
        c.restore();
        // 2: Varrak.
        c.save();
        c.translate(cell * 2, 0);
        c.scale(k, k);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(50, 50, 60, 0xFF301010, 0xFF100606, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 100, 100, f);
        Path head = new Path();
        head.moveTo(18, 30);
        head.quadTo(50, 4, 82, 30);
        head.lineTo(62, 84);
        head.lineTo(38, 84);
        head.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 10, 0, 84, 0xFF9A5A44, 0xFF3A1A12, Shader.TileMode.CLAMP));
        c.drawPath(head, f);
        f.setShader(null);
        f.setColor(0xFFFF5A2A);
        c.drawOval(new RectF(26, 34, 46, 50), f);
        c.drawOval(new RectF(54, 34, 74, 50), f);
        f.setColor(0xFF1A0804);
        c.drawOval(new RectF(33, 38, 40, 46), f);
        c.drawOval(new RectF(60, 38, 67, 46), f);
        s.setStrokeWidth(5f);
        s.setColor(0xFF2A100A);
        c.drawLine(42, 80, 34, 96, s);
        c.drawLine(58, 80, 66, 96, s);
        f.setColor(0xFFC04020);
        c.drawRect(40, 60, 60, 63, f);
        c.drawRect(40, 66, 60, 69, f);
        c.restore();
        // 3: the Choir, a ring of pale light.
        c.save();
        c.translate(cell * 3, 0);
        c.scale(k, k);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(50, 50, 60, 0xFF1E1638, 0xFF07050E, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 100, 100, f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(50, 50, 34, 0xFFFFFFFF, 0x00B090FF, Shader.TileMode.CLAMP));
        c.drawCircle(50, 50, 34, f);
        f.setShader(null);
        s.setStrokeWidth(4f);
        s.setColor(0xFFE8DCFF);
        c.drawCircle(50, 50, 30, s);
        s.setStrokeWidth(2f);
        s.setColor(0xFFB090FF);
        c.drawCircle(50, 50, 40, s);
        c.restore();
        // 4: dock control, a green terminal.
        c.save();
        c.translate(cell * 4, 0);
        c.scale(k, k);
        f.setColor(0xFF06120C);
        c.drawRect(0, 0, 100, 100, f);
        f.setColor(0xFF2AE080);
        for (int i = 0; i < 6; i++) {
            c.drawRect(14, 18 + i * 12, 14 + 20 + ((i * 37) % 50), 22 + i * 12, f);
        }
        s.setStrokeWidth(3f);
        s.setColor(0xFF1A8050);
        c.drawRect(6, 6, 94, 94, s);
        c.restore();
        return b;
    }

    /* ================================================================ the blast doors ===== */

    /** One half of the blast doors that close over a chapter change, inner edge on the right. */
    static Bitmap door(int width, int height) {
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = fill();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, 0, height,
                new int[] {0xFF3A424D, 0xFF262C34, 0xFF1A1F25}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, width, height, f);
        f.setShader(null);
        java.util.Random r = new java.util.Random(19);
        // Plates.
        int rows = 5;
        float ph = height / (float) rows;
        Paint s = stroke(3f);
        for (int i = 0; i < rows; i++) {
            float y = i * ph;
            f.setColor(i % 2 == 0 ? 0x10FFFFFF : 0x14000000);
            c.drawRect(0, y, width, y + ph, f);
            s.setColor(0xFF12161B);
            c.drawLine(0, y, width, y, s);
            s.setColor(0x305A6676);
            c.drawLine(0, y + 3, width, y + 3, s);
            f.setColor(0xFF4A5564);
            for (float x = 24; x < width - 90; x += 52) {
                c.drawCircle(x, y + 14, 4, f);
                c.drawCircle(x, y + ph - 14, 4, f);
            }
        }
        // Scuffs.
        for (int i = 0; i < 40; i++) {
            float x = r.nextFloat() * width;
            float y = r.nextFloat() * height;
            f.setColor(0x14FFFFFF);
            c.drawRect(x, y, x + 10 + r.nextFloat() * 50, y + 2, f);
        }
        // Hazard band on the inner edge.
        float band = 70;
        c.save();
        c.clipRect(width - band, 0, width, height);
        f.setColor(0xFFE0B020);
        c.drawRect(width - band, 0, width, height, f);
        f.setColor(0xFF1A1A16);
        for (float y = -band; y < height + band; y += 56) {
            Path st = new Path();
            st.moveTo(width - band, y);
            st.lineTo(width, y + band * 0.6f);
            st.lineTo(width, y + band * 0.6f + 26);
            st.lineTo(width - band, y + 26);
            st.close();
            c.drawPath(st, f);
        }
        c.restore();
        f.setColor(0xFF0E1114);
        c.drawRect(width - band - 10, 0, width - band, height, f);
        // Big stencil.
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(0x26FFFFFF);
        t.setTextSize(height * 0.16f);
        t.setFakeBoldText(true);
        t.setTextAlign(Paint.Align.CENTER);
        c.drawText("BAY 7", (width - band) / 2f, height * 0.88f, t);
        return b;
    }

    /* ================================================================ noise, for baking ===== */

    /**
     * Adds smooth value noise to {@code out}: {@code cx} by {@code cy} cells over {@code w} by {@code h}
     * pixels, wrapping at both edges so a texture made of it tiles. One interpolation per pixel per call,
     * because the lattice rows are stretched across first.
     */
    static void addNoise(float[] out, int w, int h, int cx, int cy, float amp, int seed) {
        java.util.Random r = new java.util.Random(seed * 7919L + 17);
        float[] rows = new float[cy * w];
        float[] cell = new float[cx];
        for (int j = 0; j < cy; j++) {
            for (int i = 0; i < cx; i++) {
                cell[i] = r.nextFloat();
            }
            for (int x = 0; x < w; x++) {
                float gx = x * cx / (float) w;
                int i = (int) gx;
                float t = gx - i;
                t = t * t * (3f - 2f * t);
                float a = cell[i % cx];
                rows[j * w + x] = a + (cell[(i + 1) % cx] - a) * t;
            }
        }
        for (int y = 0; y < h; y++) {
            float gy = y * cy / (float) h;
            int j = (int) gy;
            float t = gy - j;
            t = t * t * (3f - 2f * t);
            int a = (j % cy) * w;
            int b = ((j + 1) % cy) * w;
            int o = y * w;
            for (int x = 0; x < w; x++) {
                float v = rows[a + x];
                out[o + x] += amp * (v + (rows[b + x] - v) * t);
            }
        }
    }

    /** Several octaves of {@link #addNoise}, each twice as fine and {@code gain} as strong, scaled to 0..1. */
    static float[] fbm(int w, int h, int cx, int cy, int octaves, float gain, int seed) {
        float[] out = new float[w * h];
        float amp = 1f;
        float sum = 0f;
        for (int i = 0; i < octaves; i++) {
            sum += amp;
            amp *= gain;
        }
        amp = 1f / sum;
        for (int i = 0; i < octaves; i++) {
            addNoise(out, w, h, Math.min(w, cx << i), Math.min(h, cy << i), amp, seed + i * 101);
            amp *= gain;
        }
        return out;
    }

    static float sat(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    /** 0 below {@code a}, 1 above {@code b}, smooth between. */
    static float step(float a, float b, float v) {
        float t = sat((v - a) / (b - a));
        return t * t * (3f - 2f * t);
    }

    static int argb(float a, float r, float g, float b) {
        return ((int) (255f * sat(a) + 0.5f) << 24) | ((int) (255f * sat(r) + 0.5f) << 16)
                | ((int) (255f * sat(g) + 0.5f) << 8) | (int) (255f * sat(b) + 0.5f);
    }

    /* ================================================================ relief: sprites with real light ===== */

    /** The light a {@link Relief} is lit by. Directions point toward the light; y is down. */
    static final class Light {
        float lx = -0.35f;
        float ly = -0.72f;
        float lz = 0.60f;
        /** Key light, ambient and the bounce from below, as multipliers of the painted colour. */
        final float[] key = {1.30f, 1.22f, 1.08f};
        final float[] amb = {0.17f, 0.18f, 0.27f};
        final float[] low = {0.06f, 0.12f, 0.18f};
        /** A coloured edge light: which way it comes from (pixels) and its strength. */
        float rimX = 2f;
        float rimY = 2f;
        final float[] rim = {0f, 0f, 0f};
        /** The same all the way round, for something with a bright light behind it. */
        float halo = 0f;
        final float[] haloC = {1f, 1f, 1f};
        float bump = 0.020f;
        float spec = 0.35f;
        float grime = 0.30f;
        float rust = 0f;
        int seed = 5;

        Light from(float x, float y, float z) {
            float n = (float) Math.sqrt(x * x + y * y + z * z);
            lx = x / n;
            ly = y / n;
            lz = z / n;
            return this;
        }

        Light rim(float x, float y, float r, float g, float b) {
            rimX = x;
            rimY = y;
            rim[0] = r;
            rim[1] = g;
            rim[2] = b;
            return this;
        }

        static void put(float[] c, float r, float g, float b) {
            c[0] = r;
            c[1] = g;
            c[2] = b;
        }
    }

    /**
     * A sprite painted in four layers - colour, which way each surface faces, height, and its own lamps -
     * and then lit once, pixel by pixel, in {@link #light}. Flat fills with a gradient read as paper from
     * a rowing seat; a hull whose top faces the sun and whose belly does not, with every plate edge
     * catching light, reads as a ship. All of it happens in the bake: the result is one bitmap.
     */
    static final class Relief {
        final int w;
        final int h;
        private final Bitmap colB;
        private final Bitmap nrmB;
        private final Bitmap hgtB;
        private final Bitmap emiB;
        final Canvas col;
        final Canvas nrm;
        final Canvas hgt;
        final Canvas emi;
        private final Paint f = fill();
        private final Paint s = stroke(2f);
        private final Path q = new Path();
        private final RectF r = new RectF();

        Relief(int w, int h, float k) {
            this.w = w;
            this.h = h;
            colB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            nrmB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            hgtB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            emiB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            nrmB.eraseColor(0xFF808000);
            hgtB.eraseColor(0xFF808080);
            col = new Canvas(colB);
            nrm = new Canvas(nrmB);
            hgt = new Canvas(hgtB);
            emi = new Canvas(emiB);
            col.scale(k, k);
            nrm.scale(k, k);
            hgt.scale(k, k);
            emi.scale(k, k);
        }

        private static int dir(float nx, float ny) {
            return 0xFF000000 | (Math.round(128 + 127 * Math.max(-1f, Math.min(1f, nx))) << 16)
                    | (Math.round(128 + 127 * Math.max(-1f, Math.min(1f, ny))) << 8);
        }

        void clip(Path p) {
            col.save();
            nrm.save();
            hgt.save();
            emi.save();
            col.clipPath(p);
            nrm.clipPath(p);
            hgt.clipPath(p);
            emi.clipPath(p);
        }

        void unclip() {
            col.restore();
            nrm.restore();
            hgt.restore();
            emi.restore();
        }

        /** A flat face, turned toward (nx, ny). */
        void face(Path p, int colour, float nx, float ny) {
            f.setColor(colour);
            col.drawPath(p, f);
            f.setColor(dir(nx, ny));
            nrm.drawPath(p, f);
        }

        /** A curved face: it faces {@code n0} at (x0, y0) and {@code n1} at (x1, y1), along that line. */
        void bend(Path p, int colour, float x0, float y0, float x1, float y1, float n0, float n1) {
            float dx = x1 - x0;
            float dy = y1 - y0;
            float d = (float) Math.max(1e-3, Math.sqrt(dx * dx + dy * dy));
            dx /= d;
            dy /= d;
            if (colour != 0) {
                f.setColor(colour);
                col.drawPath(p, f);
            }
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(x0, y0, x1, y1, dir(dx * n0, dy * n0), dir(dx * n1, dy * n1),
                    Shader.TileMode.CLAMP));
            nrm.drawPath(p, f);
            f.setShader(null);
        }

        /** A pipe, strut or gun barrel. */
        void tube(float x0, float y0, float x1, float y1, float width, int colour) {
            float dx = x1 - x0;
            float dy = y1 - y0;
            float d = (float) Math.max(1e-3, Math.sqrt(dx * dx + dy * dy));
            float px = -dy / d * width / 2f;
            float py = dx / d * width / 2f;
            quad(x0 + px, y0 + py, x1 + px, y1 + py, x1 - px, y1 - py, x0 - px, y0 - py);
            bend(q, colour, (x0 + x1) / 2f - px, (y0 + y1) / 2f - py, (x0 + x1) / 2f + px, (y0 + y1) / 2f + py,
                    -0.95f, 0.95f);
        }

        /** The scratch path set to four corners; used by the drawing calls below and by callers. */
        Path quad(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
            q.rewind();
            q.moveTo(ax, ay);
            q.lineTo(bx, by);
            q.lineTo(cx, cy);
            q.lineTo(dx, dy);
            q.close();
            return q;
        }

        /** A dome, or with {@code tilt} below 1 a shallow boss. */
        void dome(float cx, float cy, float rad, int colour, float tilt) {
            clear(cx, cy, rad);
            f.setColor(colour);
            col.drawCircle(cx, cy, rad, f);
            // Rings of short facets: enough for something a few dozen pixels across.
            int n = 14;
            for (int ring = 3; ring >= 1; ring--) {
                float rr = rad * ring / 3f;
                float t = tilt * (ring - 0.4f) / 3f;
                for (int i = 0; i < n; i++) {
                    double a0 = i * Math.PI * 2 / n;
                    double a1 = (i + 1.08) * Math.PI * 2 / n;
                    double am = (a0 + a1) / 2;
                    q.rewind();
                    q.moveTo(cx, cy);
                    q.lineTo(cx + (float) Math.cos(a0) * rr * 1.02f, cy + (float) Math.sin(a0) * rr * 1.02f);
                    q.lineTo(cx + (float) Math.cos(a1) * rr * 1.02f, cy + (float) Math.sin(a1) * rr * 1.02f);
                    q.close();
                    f.setColor(dir((float) Math.cos(am) * t, (float) Math.sin(am) * t));
                    nrm.drawPath(q, f);
                }
            }
        }

        /** Tints a panel and lifts ({@code up} above 0) or sinks it, so its edges catch the light. */
        void plate(Path p, int tone, float up) {
            if (tone != 0) {
                f.setColor(tone);
                col.drawPath(p, f);
            }
            f.setColor(up >= 0 ? ((int) (255 * up) << 24) | 0xFFFFFF : (int) (255 * -up) << 24);
            hgt.drawPath(p, f);
        }

        void box(float l, float t, float rr, float b, int tone, float up) {
            quad(l, t, rr, t, rr, b, l, b);
            plate(q, tone, up);
        }

        /** A panel seam: a dark, sunk line. */
        void seam(float x0, float y0, float x1, float y1, float width, float deep) {
            s.setStrokeWidth(width);
            s.setColor((int) (150 * deep) << 24);
            col.drawLine(x0, y0, x1, y1, s);
            s.setColor((int) (255 * deep) << 24);
            hgt.drawLine(x0, y0, x1, y1, s);
        }

        void paint(Path p, int colour) {
            f.setColor(colour);
            col.drawPath(p, f);
        }

        /** Something that shines by itself: a window, an engine throat, a vein. */
        void lamp(float l, float t, float rr, float b, int colour) {
            f.setColor(colour);
            emi.drawRect(l, t, rr, b, f);
        }

        void lampLine(float x0, float y0, float x1, float y1, float width, int colour) {
            s.setStrokeWidth(width);
            s.setColor(colour);
            emi.drawLine(x0, y0, x1, y1, s);
        }

        void lampPath(Path p, float width, int colour) {
            s.setStrokeWidth(width);
            s.setColor(colour);
            emi.drawPath(p, s);
        }

        /** A pool of light around a lamp. */
        void pool(float cx, float cy, float rad, int colour) {
            f.setColor(0xFFFFFFFF);
            f.setShader(new RadialGradient(cx, cy, rad, colour, colour & 0x00FFFFFF, Shader.TileMode.CLAMP));
            emi.drawCircle(cx, cy, rad, f);
            f.setShader(null);
        }

        /** Soot: a soft dark stain. */
        void soot(float cx, float cy, float rad, int alpha) {
            f.setColor(0xFFFFFFFF);
            f.setShader(new RadialGradient(cx, cy, rad, alpha << 24, 0x00000000, Shader.TileMode.CLAMP));
            col.drawCircle(cx, cy, rad, f);
            f.setShader(null);
        }

        /** Forgets the lamps and the relief already painted in a circle, before something is set on top. */
        void clear(float cx, float cy, float rad) {
            f.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            f.setColor(0xFF000000);
            emi.drawCircle(cx, cy, rad, f);
            f.setXfermode(null);
            f.setColor(0xFF808080);
            hgt.drawCircle(cx, cy, rad, f);
        }

        /**
         * Armour plates between two lines. Rows of different depths, plates of very different lengths,
         * some with a smaller plate set into them: equal courses read as brickwork.
         */
        void armour(float[] xs, float[] top, float[] bot, int rows, float minLen, float maxLen, float up,
                    java.util.Random rnd) {
            float x0 = xs[0];
            float x1 = xs[xs.length - 1];
            float[] cut = new float[rows + 1];
            for (int j = 1; j <= rows; j++) {
                cut[j] = cut[j - 1] + 0.45f + rnd.nextFloat();
            }
            for (int j = 0; j < rows; j++) {
                float x = x0 - rnd.nextFloat() * minLen;
                while (x < x1) {
                    float k = rnd.nextFloat();
                    float len = minLen + k * k * (maxLen * 1.5f - minLen);
                    float f0 = cut[j] / cut[rows];
                    float f1 = cut[j + 1] / cut[rows];
                    cell(xs, top, bot, Math.max(x0, x) + 0.8f, Math.min(x1, x + len) - 0.8f, f0, f1, 0.8f,
                            rnd.nextInt(3) == 0 ? (8 + rnd.nextInt(24)) << 24 | 0xFFFFFF
                                    : (6 + rnd.nextInt(46)) << 24,
                            up * (rnd.nextInt(4) == 0 ? 0.9f : 0.25f + 0.3f * rnd.nextFloat()));
                    if (len > 34 && rnd.nextInt(2) == 0) {
                        float a = x + len * (0.12f + 0.3f * rnd.nextFloat());
                        float b = a + 10 + rnd.nextFloat() * len * 0.35f;
                        float in = (f1 - f0) * 0.24f;
                        cell(xs, top, bot, Math.max(x0, a), Math.min(x1, Math.min(b, x + len - 5)), f0 + in, f1 - in,
                                0f, (18 + rnd.nextInt(40)) << 24, rnd.nextInt(3) == 0 ? -0.4f : 0.35f);
                    }
                    x += len;
                }
            }
        }

        private void cell(float[] xs, float[] top, float[] bot, float a, float b, float f0, float f1, float g,
                          int tone, float up) {
            if (b - a < 4f) {
                return;
            }
            float ta = at(xs, top, a);
            float ha = at(xs, bot, a) - ta;
            float tb = at(xs, top, b);
            float hb = at(xs, bot, b) - tb;
            quad(a, ta + ha * f0 + g, b, tb + hb * f0 + g, b, tb + hb * f1 - g, a, ta + ha * f1 - g);
            plate(q, tone, up);
        }

        static float at(float[] xs, float[] ys, float x) {
            for (int i = 1; i < xs.length; i++) {
                if (x <= xs[i]) {
                    return ys[i - 1] + (ys[i] - ys[i - 1]) * (x - xs[i - 1]) / Math.max(1e-3f, xs[i] - xs[i - 1]);
                }
            }
            return ys[ys.length - 1];
        }

        /** A closed band between two lines over the same x positions. */
        static Path band(float[] xs, float[] top, float[] bot) {
            Path p = new Path();
            p.moveTo(xs[0], top[0]);
            for (int i = 1; i < xs.length; i++) {
                p.lineTo(xs[i], top[i]);
            }
            for (int i = xs.length - 1; i >= 0; i--) {
                p.lineTo(xs[i], bot[i]);
            }
            p.close();
            return p;
        }

        /** Lights the four layers into the finished sprite and drops them. */
        Bitmap light(Light l) {
            int n = w * h;
            int[] cc = new int[n];
            int[] nn = new int[n];
            int[] hh = new int[n];
            int[] ee = new int[n];
            colB.getPixels(cc, 0, w, 0, 0, w, h);
            nrmB.getPixels(nn, 0, w, 0, 0, w, h);
            hgtB.getPixels(hh, 0, w, 0, 0, w, h);
            emiB.getPixels(ee, 0, w, 0, 0, w, h);
            colB.recycle();
            nrmB.recycle();
            hgtB.recycle();
            emiB.recycle();
            int[] out = new int[n];
            float[] dirt = fbm(w, h, Math.max(2, w / 46), Math.max(2, h / 34), 3, 0.6f, l.seed);
            // Half way between the light and the eye, for highlights.
            float hz = l.lz + 1f;
            float hn = (float) Math.sqrt(l.lx * l.lx + l.ly * l.ly + hz * hz);
            float hx = l.lx / hn;
            float hy = l.ly / hn;
            hz /= hn;
            int ao = Math.max(3, w / 110);
            for (int y = 0; y < h; y++) {
                int yu = Math.max(0, y - 1) * w;
                int yd = Math.min(h - 1, y + 1) * w;
                int yU = Math.max(0, y - ao) * w;
                int yD = Math.min(h - 1, y + ao) * w;
                int o = y * w;
                for (int x = 0; x < w; x++) {
                    int c = cc[o + x];
                    int a = c >>> 24;
                    if (a == 0) {
                        // A pool of light can spill past the hull.
                        out[o + x] = ee[o + x];
                        continue;
                    }
                    int xl = Math.max(0, x - 1);
                    int xr = Math.min(w - 1, x + 1);
                    int nv = nn[o + x];
                    int hv = hh[o + x] & 0xFF;
                    float nx = (((nv >> 16) & 0xFF) - 128) / 127f
                            - ((hh[o + xr] & 0xFF) - (hh[o + xl] & 0xFF)) * l.bump;
                    float ny = (((nv >> 8) & 0xFF) - 128) / 127f
                            - ((hh[yd + x] & 0xFF) - (hh[yu + x] & 0xFF)) * l.bump;
                    float m = nx * nx + ny * ny;
                    float nz;
                    if (m > 0.97f) {
                        float k = (float) Math.sqrt(0.97f / m);
                        nx *= k;
                        ny *= k;
                        nz = 0.173f;
                    } else {
                        nz = (float) Math.sqrt(1f - m);
                    }
                    float d = nx * l.lx + ny * l.ly + nz * l.lz;
                    float key = d <= 0f ? 0f : d;
                    float low = ny > 0f ? ny : 0f;
                    // Crevices are darker than what stands around them.
                    int xL = Math.max(0, x - ao);
                    int xR = Math.min(w - 1, x + ao);
                    float around = ((hh[yU + x] & 0xFF) + (hh[yD + x] & 0xFF) + (hh[o + xL] & 0xFF)
                            + (hh[o + xR] & 0xFF)) * 0.25f;
                    float oc = 1f + (hv - around) * 0.006f;
                    oc = oc < 0.45f ? 0.45f : oc > 1.15f ? 1.15f : oc;
                    float g = dirt[o + x];
                    oc *= 1f - l.grime * g;
                    float cr = ((c >> 16) & 0xFF) / 255f;
                    float cg = ((c >> 8) & 0xFF) / 255f;
                    float cb = (c & 0xFF) / 255f;
                    if (l.rust > 0f) {
                        float ru = step(0.56f, 0.74f, g) * l.rust;
                        cr += (0.46f - cr) * ru;
                        cg += (0.24f - cg) * ru;
                        cb += (0.13f - cb) * ru;
                    }
                    float sp = nx * hx + ny * hy + nz * hz;
                    if (sp > 0f) {
                        sp *= sp;
                        sp *= sp;
                        sp *= sp;
                        sp *= sp;
                        sp *= l.spec * (1.2f - g);
                    } else {
                        sp = 0f;
                    }
                    float rm = 0f;
                    if (l.rim[0] + l.rim[1] + l.rim[2] > 0f) {
                        rm = (edge(cc, x, y, l.rimX, l.rimY) + edge(cc, x, y, l.rimX * 0.5f, l.rimY * 0.5f)) * 0.5f;
                    }
                    float ha = 0f;
                    if (l.halo > 0f) {
                        float e = l.halo;
                        ha = (edge(cc, x, y, e, 0) + edge(cc, x, y, -e, 0) + edge(cc, x, y, 0, e)
                                + edge(cc, x, y, 0, -e)) * 0.5f;
                        ha = ha > 1f ? 1f : ha;
                    }
                    int e = ee[o + x];
                    float ea = (e >>> 24) / 255f;
                    float er = ((e >> 16) & 0xFF) / 255f * ea;
                    float eg = ((e >> 8) & 0xFF) / 255f * ea;
                    float eb = (e & 0xFF) / 255f * ea;
                    float vr = cr * (l.amb[0] + l.key[0] * key + l.low[0] * low) * oc + sp * l.key[0]
                            + rm * l.rim[0] + ha * l.haloC[0] + er;
                    float vg = cg * (l.amb[1] + l.key[1] * key + l.low[1] * low) * oc + sp * l.key[1]
                            + rm * l.rim[1] + ha * l.haloC[1] + eg;
                    float vb = cb * (l.amb[2] + l.key[2] * key + l.low[2] * low) * oc + sp * l.key[2]
                            + rm * l.rim[2] + ha * l.haloC[2] + eb;
                    out[o + x] = (a << 24) | ((int) (255f * sat(vr)) << 16) | ((int) (255f * sat(vg)) << 8)
                            | (int) (255f * sat(vb));
                }
            }
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.setPixels(out, 0, w, 0, 0, w, h);
            return b;
        }

        /** How open the sprite is at an offset: 1 just inside an edge that faces that way. */
        private float edge(int[] cc, int x, int y, float dx, float dy) {
            int xx = x + Math.round(dx);
            int yy = y + Math.round(dy);
            if (xx < 0 || yy < 0 || xx >= w || yy >= h) {
                return 0f;
            }
            return 1f - (cc[yy * w + xx] >>> 24) / 255f;
        }
    }

    /** A copy of {@code sprite}'s outline filled with light: soft pools at (x, y, radius) triples, in pixels. */
    static Bitmap lightMask(Bitmap sprite, float[] pools, int colour) {
        Bitmap b = Bitmap.createBitmap(sprite.getWidth(), sprite.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = fill();
        for (int i = 0; i + 2 < pools.length; i += 3) {
            q.setColor(0xFFFFFFFF);
            q.setShader(new RadialGradient(pools[i], pools[i + 1], pools[i + 2],
                    new int[] {colour, StarshipArt.fade(colour, 0.45f), colour & 0x00FFFFFF},
                    new float[] {0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(pools[i], pools[i + 1], pools[i + 2], q);
        }
        q.setShader(null);
        q.setColor(0xFFFFFFFF);
        q.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawBitmap(sprite, 0, 0, q);
        return b;
    }

    static int fade(int argb, float k) {
        return ((int) ((argb >>> 24) * k) << 24) | (argb & 0x00FFFFFF);
    }

    /* ================================================================ many soft lines, one draw ===== */

    /** A bake that can be told to give up: check live(id) between sprites and return null if it is not. */
    interface Bake {
        Object run(int id);
    }

    /**
     * Runs one scene's bake off the screen's thread and hands it over in parts, in the order they were
     * painted. Starting again, or stopping, drops whatever was still being painted.
     */
    static final class Baker {
        private volatile int current;
        private final java.util.ArrayDeque<Object> done = new java.util.ArrayDeque<>();

        void start(final Bake job) {
            stop();
            final int id = current;
            Thread t = new Thread(() -> {
                Object last = job.run(id);
                if (last != null) {
                    post(id, last);
                }
            }, "starship-bake");
            t.start();
        }

        synchronized void stop() {
            current++;
            done.clear();
        }

        boolean live(int id) {
            return id == current;
        }

        /** Hands over a part that is ready before the rest. False: nobody wants it any more, so give up. */
        synchronized boolean post(int id, Object part) {
            if (!live(id)) {
                return false;
            }
            done.add(part);
            return true;
        }

        /** The next finished part, once; null when there is none waiting. */
        synchronized Object take() {
            return done.poll();
        }
    }

    /**
     * Soft lines, streaks, arcs and lightning collected into one {@code drawBitmapMesh} over a white
     * pixel. {@code drawLines} with round caps turns every segment into a path that is rasterised on the
     * tablet's CPU each frame (River Explorer measured it); this is one draw however many there are.
     * Each line is four rows across - clear, full, full, clear - so its edges are soft for free, and each
     * end has its own colour, so a streak can fade out along its length.
     */
    static final class Strokes {
        private final float[] v;
        private final int[] c;
        private final int max;
        private int rows;
        private final Paint paint = new Paint();
        private static Bitmap white;

        Strokes(int lines) {
            max = lines * 6;
            v = new float[max * 4];
            c = new int[max * 2];
        }

        private void row(float x0, float y0, int c0, float x1, float y1, int c1) {
            int i = rows * 4;
            v[i] = x0;
            v[i + 1] = y0;
            v[i + 2] = x1;
            v[i + 3] = y1;
            c[rows * 2] = c0;
            c[rows * 2 + 1] = c1;
            rows++;
        }

        /** A line from (x0, y0) to (x1, y1): solid half-widths, a soft edge of {@code soft} beyond them. */
        void line(float x0, float y0, float h0, int c0, float x1, float y1, float h1, int c1, float soft) {
            if (rows + 6 > max) {
                return;
            }
            float dx = x1 - x0;
            float dy = y1 - y0;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < 0.01f) {
                return;
            }
            float nx = -dy / d;
            float ny = dx / d;
            int k0 = c0 & 0x00FFFFFF;
            int k1 = c1 & 0x00FFFFFF;
            float a0 = h0 + soft;
            float a1 = h1 + soft;
            row(x0 + nx * a0, y0 + ny * a0, 0, x0 + nx * a0, y0 + ny * a0, 0);
            row(x0 + nx * a0, y0 + ny * a0, k0, x1 + nx * a1, y1 + ny * a1, k1);
            row(x0 + nx * h0, y0 + ny * h0, c0, x1 + nx * h1, y1 + ny * h1, c1);
            row(x0 - nx * h0, y0 - ny * h0, c0, x1 - nx * h1, y1 - ny * h1, c1);
            row(x0 - nx * a0, y0 - ny * a0, k0, x1 - nx * a1, y1 - ny * a1, k1);
            row(x0 - nx * a0, y0 - ny * a0, 0, x0 - nx * a0, y0 - ny * a0, 0);
        }

        void flush(Canvas canvas) {
            if (rows > 1) {
                if (white == null) {
                    white = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
                    white.eraseColor(0xFFFFFFFF);
                }
                canvas.drawBitmapMesh(white, 1, rows - 1, v, 0, c, 0, paint);
            }
            rows = 0;
        }
    }

    /* ================================================================ the hero ship, lit ===== */

    private static final int STEEL = 0xFF8490A2;
    private static final int STEEL_DARK = 0xFF3E4856;
    private static final int GUNMETAL = 0xFF262D37;
    private static final int OAR_ORANGE = 0xFFD06A30;

    /** Part of an elliptical band as three bevelled strips, so a hoop reads as a hoop and not a line. */
    private static void hoopBlock(Relief q, float cx, float cy, float rx, float ry, float half, double a0, double a1,
                                  int colour, float up) {
        float c0 = (float) Math.cos(a0);
        float s0 = (float) Math.sin(a0);
        float c1 = (float) Math.cos(a1);
        float s1 = (float) Math.sin(a1);
        float am = (float) (a0 + a1) / 2f;
        float nx = (float) Math.cos(am);
        float ny = (float) Math.sin(am);
        float[] at = {-half, -half * 0.45f, half * 0.45f, half};
        float[] n = {-0.8f, 0f, 0.85f};
        for (int i = 0; i < 3; i++) {
            float r0 = at[i];
            float r1 = at[i + 1];
            Path p = q.quad(cx + c0 * (rx + r0), cy + s0 * (ry + r0), cx + c0 * (rx + r1), cy + s0 * (ry + r1),
                    cx + c1 * (rx + r1), cy + s1 * (ry + r1), cx + c1 * (rx + r0), cy + s1 * (ry + r0));
            q.face(p, colour, nx * n[i], ny * n[i]);
            if (up != 0f) {
                q.plate(p, 0, up);
            }
        }
    }

    /**
     * The Rusty Oar from behind, in the same proportions and with the same anchors as {@link #shipRear}:
     * hoop, fin, keel, pods, eight-sided hull and three bells - but built of plates and lit.
     */
    static Bitmap heroRear(int width, Light l) {
        int height = Math.round(width * REAR_ASPECT);
        Relief q = new Relief(width, height, width / 600f);
        java.util.Random r = new java.util.Random(11);
        float cx = 300;
        float cy = 200;
        // The jump hoop: one band, with coil housings clamped round it.
        double a = -Math.PI / 2 - 0.12;
        int blocks = 26;
        for (int i = 0; i < blocks; i++) {
            double len = Math.PI * 2 / blocks;
            boolean coil = i % 3 == 0;
            double gap = coil ? 0.02 : -0.004;
            int tone = coil ? mix(STEEL, STEEL_DARK, 0.25f + 0.3f * r.nextFloat()) : mix(STEEL_DARK, GUNMETAL, r.nextFloat());
            hoopBlock(q, cx, cy, 250, 150, coil ? 21 : 15, a + gap, a + len - gap, tone, coil ? 0.35f : 0f);
            if (!coil) {
                // The plasma slot between housings, on the inner edge.
                float c0 = (float) Math.cos(a + len * 0.12);
                float s0 = (float) Math.sin(a + len * 0.12);
                float c1 = (float) Math.cos(a + len * 0.88);
                float s1 = (float) Math.sin(a + len * 0.88);
                q.lampLine(cx + c0 * 243, cy + s0 * 143, cx + c1 * 243, cy + s1 * 143, 5f, 0xE0B89CFF);
            } else if (r.nextInt(3) == 0) {
                float am = (float) (a + len / 2);
                q.box(cx + (float) Math.cos(am) * 250 - 6, cy + (float) Math.sin(am) * 150 - 6,
                        cx + (float) Math.cos(am) * 250 + 6, cy + (float) Math.sin(am) * 150 + 6, OAR_ORANGE, 0f);
            }
            a += len;
        }
        // Struts, doubled, with a collar where each meets the hoop.
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -1 : 1;
            float sy = i < 2 ? -1 : 1;
            q.tube(cx + sx * 112, cy + sy * 58, cx + sx * 196, cy + sy * 98, 15, STEEL_DARK);
            q.tube(cx + sx * 120, cy + sy * 44, cx + sx * 212, cy + sy * 82, 6, 0xFF6A5A4C);
            q.dome(cx + sx * 194, cy + sy * 97, 13, STEEL, 0.8f);
        }
        // Fin: two faces meeting at a ridge, a painted tip, a lamp.
        q.face(q.quad(278, 112, 291, 6, 300, 4, 300, 112), STEEL, -0.62f, -0.25f);
        q.face(q.quad(300, 112, 300, 4, 309, 6, 322, 112), STEEL_DARK, 0.62f, -0.1f);
        q.box(289, 26, 311, 42, OAR_ORANGE, 0.1f);
        q.seam(284, 66, 316, 66, 2.5f, 0.7f);
        q.lamp(296, 6, 304, 14, 0xFFFFD0A0);
        q.pool(300, 10, 16, 0x90FF9A50);
        // Keel.
        q.face(q.quad(256, 286, 276, 372, 300, 376, 300, 286), 0xFF6A7686, -0.55f, 0.35f);
        q.face(q.quad(300, 286, 300, 376, 324, 372, 344, 286), STEEL_DARK, 0.55f, 0.45f);
        q.seam(266, 326, 334, 326, 2.5f, 0.7f);
        q.box(284, 338, 316, 352, 0xA0D06A30, 0.1f);
        // Pods on stub wings, each with a small thruster.
        for (int side = -1; side <= 1; side += 2) {
            q.bend(q.quad(cx + side * 118, cy - 14, cx + side * 210, cy + 16, cx + side * 210, cy + 56,
                    cx + side * 118, cy + 54), 0xFF6E7A8A, 0, cy - 14, 0, cy + 56, -0.75f, 0.8f);
            q.seam(cx + side * 150, cy - 6, cx + side * 150, cy + 56, 2.5f, 0.8f);
            q.box(cx + side * 160 - 9, cy + 2, cx + side * 160 + 9, cy + 14, 0x50000000, -0.3f);
            q.dome(cx + side * 206, cy + 37, 21, STEEL, 0.9f);
            q.dome(cx + side * 206, cy + 37, 13, 0xFF0A0C10, -0.7f);
            q.pool(cx + side * 206, cy + 37, 11, 0xE0A070FF);
        }
        // The hull: eight bevels running forward, and the stern plate set into them.
        float[] ox = {-70, 70, 140, 140, 80, -80, -140, -140};
        float[] oy = {-100, -100, -40, 50, 100, 100, 50, -40};
        float[] nx = {0f, 0.62f, 0.92f, 0.62f, 0f, -0.62f, -0.92f, -0.62f};
        float[] ny = {-0.88f, -0.62f, 0.02f, 0.62f, 0.88f, 0.62f, 0.02f, -0.62f};
        float in = 0.79f;
        for (int i = 0; i < 8; i++) {
            int j = (i + 1) % 8;
            float ax = cx + ox[i];
            float ay = cy + oy[i];
            float bx = cx + ox[j];
            float by = cy + oy[j];
            float dx = cx + ox[i] * in;
            float dy = cy + oy[i] * in;
            float ex = cx + ox[j] * in;
            float ey = cy + oy[j] * in;
            q.face(q.quad(ax, ay, bx, by, ex, ey, dx, dy), STEEL, nx[i], ny[i]);
            int cells = 2 + r.nextInt(3);
            float t = 0;
            for (int k = 0; k < cells; k++) {
                float t1 = k == cells - 1 ? 1f : t + (1f - t) * (0.3f + 0.4f * r.nextFloat());
                float g = 0.02f;
                float e0 = r.nextFloat() * 0.35f;
                q.plate(q.quad(lp(ax, bx, t + g), lp(ay, by, t + g), lp(ax, bx, t1 - g), lp(ay, by, t1 - g),
                        lp(lp(ax, bx, t1 - g), lp(dx, ex, t1 - g), 1f - e0), lp(lp(ay, by, t1 - g), lp(dy, ey, t1 - g), 1f - e0),
                        lp(lp(ax, bx, t + g), lp(dx, ex, t + g), 1f - e0), lp(lp(ay, by, t + g), lp(dy, ey, t + g), 1f - e0)),
                        r.nextInt(3) == 0 ? 0x24FFFFFF : (10 + r.nextInt(50)) << 24, 0.12f + 0.2f * r.nextFloat());
                t = t1;
            }
        }
        // The painted stripe, carried round the lower bevels.
        q.box(cx - 74, cy + 86, cx + 74, cy + 93, 0xB0D06A30, 0f);
        Path stern = new Path();
        for (int i = 0; i < 8; i++) {
            if (i == 0) {
                stern.moveTo(cx + ox[i] * in, cy + oy[i] * in);
            } else {
                stern.lineTo(cx + ox[i] * in, cy + oy[i] * in);
            }
        }
        stern.close();
        q.face(stern, 0xFF515C6B, 0f, 0f);
        q.clip(stern);
        q.plate(stern, 0, -0.5f);
        for (int i = 0; i < 46; i++) {
            float x = cx - 112 + r.nextFloat() * 224;
            float y = cy - 80 + r.nextFloat() * 160;
            float bw = 8 + r.nextFloat() * 30;
            float bh = 5 + r.nextFloat() * 16;
            q.box(x, y, x + bw, y + bh, r.nextInt(4) == 0 ? 0x30FFFFFF : (20 + r.nextInt(70)) << 24,
                    -0.25f + 0.75f * r.nextFloat());
        }
        // Conduits feeding the bells, and vents with heat behind them.
        q.tube(300, 118, 300, 268, 9, 0xFF8A6A4C);
        q.tube(238, 176, 300, 206, 7, 0xFF77808C);
        q.tube(362, 176, 300, 206, 7, 0xFF77808C);
        q.tube(196, 204, 214, 268, 6, 0xFF8A6A4C);
        q.tube(404, 204, 386, 268, 6, 0xFF77808C);
        for (int i = 0; i < 4; i++) {
            q.lamp(288, 244 + i * 7, 312, 247 + i * 7, 0xFFFF9A50);
        }
        q.pool(300, 256, 24, 0x70FF7A30);
        for (int i = 0; i < 9; i++) {
            float x = cx - 104 + r.nextFloat() * 208;
            float y = cy - 72 + r.nextFloat() * 144;
            q.lamp(x, y, x + 5, y + 3, r.nextInt(3) == 0 ? 0xFF9FF0FF : 0xFFFFD48A);
        }
        q.unclip();
        // The bells: collar, petals scorched blue and bronze by the heat, a dark throat.
        for (int i = 0; i < 3; i++) {
            float x = REAR_ENGINES[i * 2] * 600;
            float y = REAR_ENGINES[i * 2 + 1] * 600 * REAR_ASPECT;
            float rr = REAR_ENGINE_R * 600;
            q.soot(x, y, rr * 1.75f, 190);
            q.clear(x, y, rr * 1.26f);
            for (int k = 0; k < 18; k++) {
                double a0 = k * Math.PI * 2 / 18 + 0.03;
                double a1 = (k + 1) * Math.PI * 2 / 18 - 0.03;
                float c0 = (float) Math.cos(a0);
                float s0 = (float) Math.sin(a0);
                float c1 = (float) Math.cos(a1);
                float s1 = (float) Math.sin(a1);
                float mx = (float) Math.cos((a0 + a1) / 2);
                float my = (float) Math.sin((a0 + a1) / 2);
                int petal = mix(0xFF9A8674, 0xFF6C7C9C, r.nextFloat());
                q.face(q.quad(x + c0 * rr * 1.04f, y + s0 * rr * 1.04f, x + c0 * rr * 1.26f, y + s0 * rr * 1.26f,
                        x + c1 * rr * 1.26f, y + s1 * rr * 1.26f, x + c1 * rr * 1.04f, y + s1 * rr * 1.04f),
                        petal, mx * 0.72f, my * 0.72f);
                q.face(q.quad(x + c0 * rr * 0.80f, y + s0 * rr * 0.80f, x + c0 * rr * 1.05f, y + s0 * rr * 1.05f,
                        x + c1 * rr * 1.05f, y + s1 * rr * 1.05f, x + c1 * rr * 0.80f, y + s1 * rr * 0.80f),
                        mix(petal, 0xFF14161C, 0.62f), -mx * 0.8f, -my * 0.8f);
            }
            q.dome(x, y, rr * 0.82f, 0xFF090A0F, -0.6f);
            q.pool(x, y, rr * 0.95f, 0xB07A4AE0);
        }
        return q.light(l);
    }

    private static float lp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /* The hull's outline and its two chines, over the same stations. 1000 by 360. */
    private static final float[] HX = {70, 200, 330, 420, 600, 655, 820, 935, 998};
    private static final float[] H_TOP = {116, 102, 92, 72, 70, 92, 120, 160, 187};
    private static final float[] H_CH1 = {150, 142, 136, 122, 120, 132, 150, 173, 187};
    private static final float[] H_CH2 = {212, 216, 222, 228, 224, 218, 206, 196, 188};
    private static final float[] H_BOT = {244, 253, 266, 274, 268, 262, 240, 210, 188};

    /**
     * The Rusty Oar from the side, bow to the right, in the proportions and with the anchors of
     * {@link #shipSide}: three armoured strakes that face up, out and down, a machinery trench along the
     * waist, decks of lit windows, patches from three different ships, and its name painted on.
     */
    static Bitmap heroSide(int width, boolean named, Light l) {
        int height = Math.round(width * SIDE_ASPECT);
        Relief q = new Relief(width, height, width / 1000f);
        java.util.Random r = new java.util.Random(7);

        // Keel, with a ventral gun and a sensor mast.
        Path keel = new Path();
        keel.moveTo(318, 258);
        keel.lineTo(368, 322);
        keel.lineTo(474, 332);
        keel.lineTo(540, 262);
        keel.close();
        q.bend(keel, 0xFF66717F, 0, 258, 0, 332, 0.1f, 0.75f);
        q.clip(keel);
        q.armour(new float[] {318, 540}, new float[] {262, 262}, new float[] {330, 330}, 3, 30, 80, 0.25f, r);
        q.box(330, 296, 540, 302, 0x90D06A30, 0f);
        q.unclip();
        q.tube(440, 326, 452, 352, 5, GUNMETAL);
        q.tube(300, 270, 262, 286, 5, GUNMETAL);
        // Dorsal fin.
        Path fin = new Path();
        fin.moveTo(424, 78);
        fin.lineTo(518, 10);
        fin.lineTo(562, 12);
        fin.lineTo(548, 78);
        fin.close();
        q.bend(fin, STEEL, 430, 0, 560, 0, -0.35f, 0.30f);
        q.clip(fin);
        q.box(420, 38, 570, 50, 0xE0D06A30, 0.1f);
        q.seam(470, 78, 536, 10, 2.5f, 0.6f);
        q.armour(new float[] {430, 560}, new float[] {52, 52}, new float[] {78, 78}, 1, 24, 50, 0.2f, r);
        q.unclip();
        q.lamp(540, 9, 548, 15, 0xFFFFB070);
        // The bridge, stepped up out of the top deck.
        q.face(q.quad(566, 72, 574, 50, 636, 54, 650, 92), 0xFF9AA5B4, 0.1f, -0.35f);
        q.face(q.quad(574, 50, 584, 44, 628, 47, 636, 54), 0xFFAAB4C2, 0f, -0.85f);
        for (int i = 0; i < 6; i++) {
            q.lamp(582 + i * 9, 60, 588 + i * 9, 65, 0xFFBFF4FF);
        }
        q.pool(608, 62, 24, 0x5060D8F0);

        // Engine block, ribbed, and three bells.
        q.bend(roundRect(18, 100, 136, 260, 12), 0xFF5A6573, 0, 100, 0, 260, -0.85f, 0.85f);
        for (int i = 0; i < 6; i++) {
            q.box(26 + i * 18, 98, 35 + i * 18, 262, 0x30000000, i % 2 == 0 ? 0.35f : 0.2f);
        }
        q.tube(30, 162, 134, 158, 7, 0xFF8A6A4C);
        q.tube(30, 203, 134, 207, 7, 0xFF77808C);
        float[] ny = {140, 182, 224};
        for (float y : ny) {
            q.bend(q.quad(50, y - 14, 5, y - 21, 5, y + 21, 50, y + 14), 0xFF8D8278, 0, y - 21, 0, y + 21, -0.92f, 0.92f);
            q.box(16, y - 21, 21, y + 21, 0x50000000, 0.3f);
            q.box(32, y - 19, 37, y + 19, 0x50000000, 0.3f);
            q.box(4, y - 17, 10, y + 17, 0xFF120E14, 0f);
            q.lamp(4, y - 13, 8, y + 13, 0xD0FF8A40);
            q.pool(6, y, 17, 0xA0A884FF);
        }

        // The hull: top strake, waist and belly, each facing its own way.
        Path hull = Relief.band(HX, H_TOP, H_BOT);
        q.bend(Relief.band(HX, H_TOP, H_CH1), 0xFF8B97A8, 0, 74, 0, 150, -0.86f, -0.60f);
        q.bend(Relief.band(HX, H_CH1, H_CH2), 0xFF7E8A9B, 0, 126, 0, 226, -0.20f, 0.22f);
        q.bend(Relief.band(HX, H_CH2, H_BOT), 0xFF6F7A8A, 0, 206, 0, 272, 0.55f, 0.88f);
        q.clip(hull);
        // The bow narrows: its faces also turn toward the front.
        float[] bx = {806, 935, 998};
        q.face(Relief.band(bx, new float[] {110, 160, 187}, new float[] {150, 173, 187}), 0xFF909CAD, 0.34f, -0.72f);
        q.face(Relief.band(bx, new float[] {150, 173, 187}, new float[] {206, 196, 188}), 0xFF7E8A9B, 0.42f, 0.02f);
        q.face(Relief.band(bx, new float[] {206, 196, 188}, new float[] {246, 210, 188}), 0xFF6F7A8A, 0.34f, 0.72f);
        q.armour(HX, H_TOP, H_CH1, 2, 34, 104, 0.30f, r);
        q.armour(HX, H_CH1, H_CH2, 3, 40, 128, 0.26f, r);
        q.armour(HX, H_CH2, H_BOT, 2, 34, 110, 0.30f, r);
        // Frames where the hull was built in sections.
        float[] frames = {214, 338, 566, 664, 802};
        for (float x : frames) {
            q.seam(x, 60, x, 290, 3.4f, 0.75f);
        }
        // Chines: a bright worn edge, a dark line under it.
        for (int i = 1; i < HX.length; i++) {
            q.seam(HX[i - 1], H_CH1[i - 1] + 2, HX[i], H_CH1[i] + 2, 3f, 0.6f);
            q.seam(HX[i - 1], H_CH2[i - 1], HX[i], H_CH2[i], 3f, 0.6f);
        }
        // The machinery trench along the waist.
        q.box(150, 176, 610, 197, 0xE0181D25, -0.75f);
        float gx = 156;
        while (gx < 596) {
            float gw = 8 + r.nextFloat() * 26;
            if (r.nextInt(4) != 0) {
                float gy = 178 + r.nextFloat() * 5;
                q.box(gx, gy, Math.min(604, gx + gw), 194 - r.nextFloat() * 5, r.nextInt(3) == 0 ? 0xFF7A6250 : 0xFF6A7686,
                        0.3f + 0.4f * r.nextFloat());
            } else {
                q.lamp(gx, 184, gx + 5, 188, r.nextInt(2) == 0 ? 0xFFFF9A50 : 0xFF8FE8FF);
            }
            gx += gw + 3 + r.nextFloat() * 6;
        }
        q.tube(150, 181, 420, 181, 4.5f, 0xFF9A7A58);
        q.tube(360, 192, 608, 192, 4.5f, 0xFF8D98A8);
        // Patches: plates cut from other ships, bolted on.
        q.box(232, 150, 292, 172, 0xFF6E7F62, 0.42f);
        q.box(676, 158, 722, 176, 0xFFA8843A, 0.42f);
        q.box(742, 210, 806, 230, 0xFF7E4A36, 0.42f);
        q.box(334, 100, 392, 118, 0xFF5E7488, 0.42f);
        for (int i = 0; i < 4; i++) {
            q.box(680 + i * 11, 158, 685 + i * 11, 176, 0xC01A1812, 0f);
        }
        // The orange stripe, worn through in places.
        float sx = 142;
        while (sx < 850) {
            float len = 26 + r.nextFloat() * 120;
            q.box(sx, 202, Math.min(860, sx + len), 210, 0xD8D06A30, 0f);
            sx += len + 3 + r.nextFloat() * 9;
        }
        // Decks of windows: in clusters, some dark.
        float[] rows = {128, 160, 236};
        for (int j = 0; j < 3; j++) {
            float x = j == 0 ? 300 : j == 1 ? 190 : 220;
            float end = j == 0 ? 640 : j == 1 ? 660 : 700;
            while (x < end) {
                int n = 3 + r.nextInt(7);
                for (int i = 0; i < n && x < end; i++) {
                    if (r.nextInt(6) != 0) {
                        q.lamp(x, rows[j], x + 6, rows[j] + 5, r.nextInt(7) == 0 ? 0xFFD8F4FF : 0xFFFFD08A);
                    }
                    x += 11;
                }
                q.pool(x - n * 5.5f, rows[j] + 2, 26, 0x26FFB050);
                x += 14 + r.nextFloat() * 46;
            }
        }
        // Scorch marks from chapter one onward, and one old hole that still glows.
        q.soot(516, 158, 46, 170);
        q.soot(790, 178, 34, 150);
        q.soot(196, 236, 40, 150);
        q.soot(140, 130, 40, 120);
        // The waist collar the hoop is hung from.
        q.bend(q.quad(446, 60, 496, 60, 496, 290, 446, 290), 0xFF4C5665, 446, 0, 496, 0, -0.75f, 0.75f);
        q.box(464, 60, 478, 290, 0xFF10141B, -0.5f);
        q.lampLine(471, 84, 471, 262, 5f, 0xC05FE0F4);
        q.unclip();
        // The jaw: a dark slit under the prow with a sensor eye.
        q.box(880, 180, 996, 184, 0xFF0A0D11, -0.4f);
        q.lamp(884, 181, 902, 184, 0xFFFF6A50);
        q.pool(893, 182, 13, 0x90FF4030);

        // Turrets, twin barrels toward the bow.
        float[][] turrets = {{300, 94, -1}, {704, 100, -1}, {620, 266, 1}, {238, 257, 1}, {160, 104, -1}};
        for (float[] t : turrets) {
            float up = t[2];
            q.tube(t[0] + 6, t[1] + up * 7, t[0] + 44, t[1] + up * 13, 4.5f, 0xFF59636F);
            q.tube(t[0] + 6, t[1] + up * 1, t[0] + 42, t[1] + up * 6, 4.5f, 0xFF4A535E);
            q.dome(t[0], t[1], 14, 0xFF7C8796, 0.9f);
        }
        // Aerials.
        q.tube(360, 90, 340, 58, 2.5f, 0xFF8090A0);
        q.tube(372, 88, 366, 48, 2.5f, 0xFF8090A0);

        if (named) {
            // Hand-painted, a little crooked, with drips - the hero did it when Wedge was not looking.
            Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(0xFFF4EEDC);
            text.setTextSize(33f);
            text.setFakeBoldText(true);
            text.setLetterSpacing(0.06f);
            q.box(626, 162, 846, 199, 0x5010141A, 0f);
            q.col.save();
            q.col.rotate(-2.5f, 700, 190);
            q.col.drawText("RUSTY OAR", 636, 195, text);
            q.col.restore();
            // A little light of its own: the name has to be readable on the shadow side too.
            text.setColor(0x58FFF2D8);
            q.emi.save();
            q.emi.rotate(-2.5f, 700, 190);
            q.emi.drawText("RUSTY OAR", 636, 195, text);
            q.emi.restore();
            q.box(668, 196, 670.5f, 212, 0xC0F4EEDC, 0f);
            q.box(733, 193, 735.5f, 216, 0xC0F4EEDC, 0f);
            q.box(806, 190, 808.5f, 204, 0xC0F4EEDC, 0f);
        }
        return q.light(l);
    }

    private static Path roundRect(float l, float t, float r, float b, float rad) {
        Path p = new Path();
        p.addRoundRect(new RectF(l, t, r, b), rad, rad, Path.Direction.CW);
        return p;
    }

    /**
     * The jump hoop in {@code count} parts side by side - far half, near half, far half lit, near half
     * lit - each {@code cell} pixels wide: the scene draws the metal, then the lit copy up to the charge.
     */
    static Bitmap[] hoop(int rx, int ry, Light l) {
        Bitmap[] out = new Bitmap[4];
        int half = Math.max(6, Math.round(rx * 0.20f));
        int bw = (rx + half + 4) * 2;
        int bh = (ry + half + 4) * 2;
        float cx = bw / 2f;
        float cy = bh / 2f;
        for (int side = 0; side < 2; side++) {
            boolean near = side == 1;
            Relief q = new Relief(bw, bh, 1f);
            java.util.Random r = new java.util.Random(23 + side);
            int blocks = 15;
            // Stations even in height, not in angle: the hoop is seen almost edge-on.
            for (int i = 0; i < blocks; i++) {
                double gap = i % 3 == 1 ? 0.012 : -0.01;
                double a0 = Math.PI * i / blocks + gap - Math.PI / 2;
                double a1 = Math.PI * (i + 1) / blocks - gap - Math.PI / 2;
                if (!near) {
                    a0 += Math.PI;
                    a1 += Math.PI;
                }
                boolean coil = i % 3 == 1;
                int tone = near ? (coil ? mix(STEEL, 0xFFA8B2C0, r.nextFloat() * 0.5f) : mix(STEEL_DARK, 0xFF566272, r.nextFloat()))
                        : (coil ? 0xFF343D49 : 0xFF222933);
                hoopBlock(q, cx, cy, rx, ry, half * (coil ? 1f : 0.72f), a0, a1, tone, coil ? 0.3f : 0f);
            }
            out[side] = q.light(l);
            // The same half with the plasma running in it.
            Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint s = stroke(1f);
            RectF o = new RectF(cx - rx, cy - ry, cx + rx, cy + ry);
            float from = near ? -90 : 90;
            int[] col = near ? new int[] {0x2838C8F0, 0x5048D8FF, 0xC070ECFF, 0xFFFFFFFF}
                    : new int[] {0x202888B0, 0x402C90B8, 0xA048B0D0, 0xFFB0F0FF};
            float[] wd = {2.0f, 1.3f, 0.75f, 0.32f};
            for (int i = 0; i < 4; i++) {
                s.setStrokeWidth(half * wd[i]);
                s.setColor(col[i]);
                c.drawArc(o, from, 180, false, s);
            }
            out[side + 2] = b;
        }
        return out;
    }

    /* ================================================================ chapter 5 and 6: everyone else, lit ===== */

    /**
     * A Varrak cruiser, bow to the right, in the outline of {@link #cruiser}: five iron shells that
     * overlap like a grub's, furnace light in the joints, gun blisters along the waist, spines on top
     * and two rams for a face. {@code wounds} is how many breaches it already has, burning inside.
     */
    static Bitmap varrak(int width, int seed, int wounds, Light l) {
        Relief q = new Relief(width, Math.round(width * 0.3f), width / 900f);
        java.util.Random r = new java.util.Random(seed);
        int iron = 0xFF7C6A64;
        int dark = 0xFF382A2A;
        // Rams: thick at the root, hooked in at the tip.
        float[] mx = {742, 800, 852, 892};
        q.bend(Relief.band(mx, new float[] {84, 82, 92, 122}, new float[] {122, 104, 108, 128}), 0xFF62504C,
                0, 82, 0, 122, -0.8f, 0.6f);
        q.bend(Relief.band(mx, new float[] {150, 166, 162, 142}, new float[] {188, 190, 178, 148}), 0xFF54403C,
                0, 150, 0, 190, -0.6f, 0.85f);
        q.lampLine(790, 134, 806, 134, 22f, 0xFFFF6A24);
        q.pool(798, 134, 62, 0xB0FF4A14);
        // Engines: three furnace mouths.
        for (int i = 0; i < 3; i++) {
            float y = 113 + i * 22;
            q.bend(q.quad(56, y - 8, 22, y - 10, 22, y + 10, 56, y + 8), 0xFF5E5250, 0, y - 10, 0, y + 10, -0.9f, 0.9f);
            q.lamp(20, y - 6, 26, y + 6, 0xFFFFB060);
        }
        float[] segX = {40, 164, 296, 436, 586};
        float[] segW = {156, 164, 176, 188, 206};
        float[] segH = {92, 124, 154, 174, 152};
        for (int i = 0; i < 5; i++) {
            float a = segX[i];
            float b = a + segW[i];
            float hh = segH[i] / 2f;
            float cy = 135;
            // Spines first, so the shell stands in front of their roots.
            int n = 1 + r.nextInt(3);
            for (int j = 0; j < n; j++) {
                float x = a + segW[i] * (0.25f + 0.5f * (j + r.nextFloat() * 0.5f) / n);
                float up = 16 + r.nextFloat() * 28;
                float wd = 12 + r.nextFloat() * 12;
                float tip = x - 14 - r.nextFloat() * 12;
                q.face(q.quad(x - wd, cy - hh + 14, tip, cy - hh - up, tip + 2, cy - hh - up, x, cy - hh + 14),
                        dark, -0.6f, -0.45f);
                q.face(q.quad(x, cy - hh + 14, tip + 1, cy - hh - up, tip + 3, cy - hh - up, x + wd, cy - hh + 14),
                        iron, 0.6f, -0.35f);
            }
            if (i > 1 && r.nextInt(4) != 0) {
                float x = a + segW[i] * 0.5f;
                q.face(q.quad(x - 20, cy + hh - 12, x + 16, cy + hh - 12, x - 4, cy + hh + 14, x - 14, cy + hh + 14),
                        dark, 0f, 0.7f);
            }
            float[] sx = {a, a + 16, a + segW[i] * 0.5f, b - 22, b};
            float[] top = {cy - hh * 0.80f, cy - hh * 0.95f, cy - hh, cy - hh * 0.97f, cy - hh * 0.84f};
            float[] bot = {cy + hh * 0.80f, cy + hh * 0.95f, cy + hh, cy + hh * 0.97f, cy + hh * 0.84f};
            Path shell = Relief.band(sx, top, bot);
            // Cast shadow on the shell behind it.
            q.soot(a - 4, cy, hh * 1.1f, 150);
            q.bend(shell, mix(iron, dark, 0.25f * r.nextFloat()), 0, cy - hh, 0, cy + hh, -0.95f, 0.95f);
            q.clip(shell);
            float[] t2 = new float[5];
            float[] m1 = new float[5];
            float[] m2 = new float[5];
            for (int j = 0; j < 5; j++) {
                t2[j] = top[j];
                m1[j] = cy - hh * 0.30f;
                m2[j] = cy + hh * 0.34f;
            }
            q.armour(sx, t2, m1, 2, 30, 80, 0.34f, r);
            q.armour(sx, m2, bot, 2, 30, 90, 0.34f, r);
            // The waist: a sunk gun deck.
            q.box(a + 22, m1[0], b - 20, m2[0], 0x8C140A08, -0.55f);
            float x = a + 30;
            while (x < b - 40) {
                float bw = 12 + r.nextFloat() * 24;
                if (r.nextInt(3) == 0) {
                    q.dome(x + 9, cy + 1, 10, 0xFF7C6860, 0.9f);
                    q.tube(x + 12, cy + 1, x + 34, cy + 3, 4.5f, 0xFF3C2A24);
                    bw = 30;
                } else {
                    q.box(x, m1[0] + 5 + r.nextFloat() * 6, x + bw, m2[0] - 5 - r.nextFloat() * 6,
                            r.nextInt(2) == 0 ? 0xFF6A5650 : 0xFF4A3A38, 0.55f);
                    if (r.nextInt(2) == 0) {
                        q.lamp(x + 4, cy - 3, x + 4 + bw * 0.4f, cy + 1, 0xFFFF9440);
                    }
                }
                x += bw + 5 + r.nextFloat() * 14;
            }
            // Portholes, few and in short runs.
            for (int j = 0; j < 4; j++) {
                float px = a + 30 + r.nextFloat() * (segW[i] - 80);
                float py = r.nextInt(2) == 0 ? cy - hh * (0.45f + 0.35f * r.nextFloat()) : cy + hh * (0.45f + 0.35f * r.nextFloat());
                int run = 2 + r.nextInt(4);
                for (int m = 0; m < run; m++) {
                    q.lamp(px + m * 9, py, px + m * 9 + 5, py + 4, 0xFFFFA050);
                }
            }
            q.unclip();
            // Furnace light where this shell meets the next.
            q.lampLine(b - 4, cy - hh * 0.72f, b - 4, cy + hh * 0.72f, 5f, 0xE0FF6420);
            q.pool(b - 2, cy, hh * 0.9f, 0x60FF4A14);
        }
        for (int i = 0; i < wounds; i++) {
            breach(q, 170 + r.nextFloat() * 480, 100 + r.nextFloat() * 66, 17 + r.nextFloat() * 14, r);
        }
        return q.light(l);
    }

    /** A ragged hole with fire behind it. */
    private static void breach(Relief q, float cx, float cy, float rad, java.util.Random r) {
        q.soot(cx, cy, rad * 2.8f, 220);
        Path p = new Path();
        int n = 11;
        float[] rr = new float[n];
        for (int i = 0; i < n; i++) {
            rr[i] = rad * (0.55f + 0.75f * r.nextFloat());
            double a = i * Math.PI * 2 / n;
            float x = cx + (float) Math.cos(a) * rr[i];
            float y = cy + (float) Math.sin(a) * rr[i] * 0.8f;
            if (i == 0) {
                p.moveTo(x, y);
            } else {
                p.lineTo(x, y);
            }
        }
        p.close();
        q.clear(cx, cy, rad * 0.8f);
        q.plate(p, 0xFF0C0504, -0.9f);
        q.lampPath(p, 2.2f, 0xC8FF7A2C);
        q.pool(cx, cy, rad * 1.15f, 0xF0FF7A20);
        q.pool(cx - rad * 0.2f, cy + rad * 0.1f, rad * 0.5f, 0xFFFFE0A0);
        q.pool(cx, cy, rad * 2.4f, 0x50FF5A18);
    }

    /**
     * The Lumen Choir's flagship, bow to the LEFT, 1000 by 420: a hull cut like a dark gemstone, organ-pipe
     * spires along its back, and a few hot windows. Only the facets turned to the sun are bright. The tall
     * spires stand forward: the jump-drive card covers the sky above the stern.
     */
    static Bitmap choirShip(int width, Light l) {
        Relief q = new Relief(width, Math.round(width * 0.42f), width / 1000f);
        java.util.Random r = new java.util.Random(31);
        // Spires in two choirs, back row first. Each is a prism: a bright face, a dark face, a cap.
        float[][] sp = {
                {246, 104, 20}, {300, 150, 24}, {352, 128, 22}, {404, 190, 26}, {476, 134, 24}, {556, 84, 24},
                {640, 62, 22}, {716, 48, 20}, {790, 40, 18},
                {324, 172, 32}, {436, 212, 42}, {516, 116, 32}, {376, 112, 26}, {590, 66, 28}, {680, 52, 24}};
        for (int i = 0; i < sp.length; i++) {
            float x = sp[i][0];
            float ht = sp[i][1];
            float wd = sp[i][2];
            boolean back = i < 9;
            float base = 226;
            float shoulder = base - ht * 0.72f;
            float tip = base - ht;
            int col = back ? 0xFF322B50 : 0xFF484070;
            q.face(q.quad(x - wd, base, x - wd * 0.62f, shoulder, x, shoulder - 3, x, base), col, -0.62f, -0.15f);
            q.face(q.quad(x, base, x, shoulder - 3, x + wd * 0.62f, shoulder, x + wd, base),
                    mix(col, 0xFF120E26, 0.55f), 0.80f, 0.05f);
            q.face(q.quad(x - wd * 0.62f, shoulder, x - 1, tip, x + 1, tip, x, shoulder - 3), mix(col, 0xFFFFFFFF, 0.12f),
                    -0.5f, -0.55f);
            q.face(q.quad(x, shoulder - 3, x - 1, tip, x + 1, tip, x + wd * 0.62f, shoulder), col, 0.5f, -0.35f);
            // Lancet windows, and the seam down the ridge.
            // Down to where the hull begins; it stands in front of their feet.
            float foot = 172;
            int slots = shoulder > 150 ? 0 : back ? 1 : 3;
            for (int j = 0; j < slots; j++) {
                float y0 = shoulder + (foot - shoulder) * (0.10f + 0.80f * (j + 0.4f * r.nextFloat()) / slots);
                float y1 = y0 + (foot - shoulder) * 0.34f / slots;
                float sl = wd * (0.30f + 0.04f * j);
                if (r.nextInt(3) != 0) {
                    q.lampLine(x - sl, y0, x - sl - 1, y1, back ? 2f : 3.5f, 0xE0FFC070);
                    q.pool(x - sl, (y0 + y1) / 2, 11, 0x40FF9A40);
                }
            }
            q.lampLine(x, tip + 3, x, shoulder, 1.5f, 0x60C0A8F0);
            if (!back) {
                q.pool(x, tip + 4, 10, 0xA0D8C8FF);
            }
        }
        // The hull: a gem in five bands of facets, each turned its own way.
        float[] sx = {8, 90, 176, 268, 372, 470, 566, 668, 762, 858, 930, 994};
        float[][] y = new float[6][sx.length];
        float[] up = {250, 219, 199, 186, 178, 175, 174, 177, 183, 195, 210, 230};
        float[] dn = {250, 283, 302, 314, 322, 325, 325, 319, 308, 288, 264, 232};
        float[] cut = {0f, 0.14f, 0.36f, 0.60f, 0.82f, 1f};
        for (int j = 0; j < 6; j++) {
            for (int i = 0; i < sx.length; i++) {
                boolean end = i == 0 || i == sx.length - 1;
                y[j][i] = up[i] + (dn[i] - up[i]) * cut[j] + (end || j == 0 || j == 5 ? 0 : (r.nextFloat() - 0.5f) * 11);
            }
        }
        Path hull = Relief.band(sx, up, dn);
        q.bend(hull, 0xFF4A4070, 0, 174, 0, 326, -0.9f, 0.9f);
        q.clip(hull);
        for (int j = 0; j < 5; j++) {
            float ny = -0.86f + 1.72f * (j + 0.5f) / 5f;
            for (int i = 0; i + 1 < sx.length; i++) {
                float nx = (sx[i] - 330) / 760f;
                for (int t = 0; t < 2; t++) {
                    float jx = (r.nextFloat() - 0.5f) * 0.85f;
                    float jy = (r.nextFloat() - 0.5f) * 0.70f;
                    int col = mix(0xFF584E84, 0xFF1C1634, r.nextFloat());
                    boolean flip = ((i + j) & 1) == 0;
                    Path p;
                    if (t == 0) {
                        p = q.quad(sx[i], y[j][i], sx[i + 1], y[j][i + 1], flip ? sx[i] : sx[i + 1],
                                flip ? y[j + 1][i] : y[j + 1][i + 1], sx[i], y[j][i]);
                    } else {
                        p = flip ? q.quad(sx[i + 1], y[j][i + 1], sx[i + 1], y[j + 1][i + 1], sx[i], y[j + 1][i],
                                sx[i + 1], y[j][i + 1])
                                : q.quad(sx[i], y[j][i], sx[i + 1], y[j + 1][i + 1], sx[i], y[j + 1][i], sx[i], y[j][i]);
                    }
                    q.face(p, col, nx + jx, ny * 0.9f + jy);
                }
            }
        }
        // Something glowing deep inside, low amidships.
        q.pool(420, 262, 90, 0x305030A0);
        // Tracery along one cut, broken.
        for (int i = 0; i + 1 < sx.length; i++) {
            if (r.nextInt(3) != 0) {
                q.lampLine(sx[i], y[2][i], sx[i + 1], y[2][i + 1], 1.6f, 0x70E8C890);
            }
        }
        // Windows: hot, few, in uneven runs along the waist and one short run below it.
        float x = 214;
        while (x < 850) {
            int run = 2 + r.nextInt(5);
            for (int i = 0; i < run; i++) {
                float ht = 6 + 5 * r.nextFloat();
                q.lampLine(x, 254 - ht / 2, x, 254 + ht / 2, 3.6f, r.nextInt(6) == 0 ? 0xFFFFE8C0 : 0xFFFFB054);
                x += 11;
            }
            q.pool(x - run * 5.5f, 254, 15 + run * 5, 0x34FF8A30);
            x += 26 + r.nextFloat() * 70;
        }
        for (int i = 0; i < 4; i++) {
            q.lamp(560 + i * 13, 292, 566 + i * 13, 296, 0xFFFFA850);
        }
        q.unclip();
        // The prow lamp and the engines.
        q.lamp(4, 247, 16, 252, 0xFFFFFFFF);
        return q.light(l);
    }

    /**
     * A rock lit from all round by what is behind it and from the front by our engines, so it can tumble
     * without its light tumbling with it. Lumps, craters, and a few veins of ore.
     */
    static Bitmap rockLit(int size, int seed, float[] tint, float[] rimC, float[] ore) {
        int n = size * size;
        java.util.Random r = new java.util.Random(seed * 31L + 5);
        float[] lump = fbm(size, size, 3, 3, 5, 0.55f, seed);
        float[] rough = fbm(size, size, 9, 9, 3, 0.6f, seed + 40);
        float[] vein = fbm(size, size, 4, 4, 3, 0.5f, seed + 80);
        int cn = 9;
        float[] cx = new float[cn];
        float[] cy = new float[cn];
        float[] cr = new float[cn];
        for (int i = 0; i < cn; i++) {
            double a = r.nextFloat() * Math.PI * 2;
            float d = 0.42f * (float) Math.sqrt(r.nextFloat());
            cx[i] = 0.5f + (float) Math.cos(a) * d;
            cy[i] = 0.5f + (float) Math.sin(a) * d;
            cr[i] = 0.03f + 0.12f * r.nextFloat() * r.nextFloat() + 0.02f;
        }
        // An angular outline: the nearest of a handful of cutting planes.
        int pn = 9;
        float[] pc = new float[pn];
        float[] ps = new float[pn];
        float[] pd = new float[pn];
        for (int i = 0; i < pn; i++) {
            double a = (i + 0.7f * r.nextFloat()) * Math.PI * 2 / pn;
            pc[i] = (float) Math.cos(a);
            ps[i] = (float) Math.sin(a);
            pd[i] = 0.355f + 0.085f * r.nextFloat();
        }
        float[] hgt = new float[n];
        float[] cov = new float[n];
        float[] dish = new float[n];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int i = y * size + x;
                float fx = (x + 0.5f) / size - 0.5f;
                float fy = (y + 0.5f) / size - 0.5f;
                float e = 9f;
                for (int k = 0; k < pn; k++) {
                    float d = pd[k] - (fx * pc[k] + fy * ps[k]);
                    e = Math.min(e, d);
                }
                e += (lump[i] - 0.5f) * 0.15f + (rough[i] - 0.5f) * 0.035f;
                cov[i] = sat(e * size * 0.8f);
                if (cov[i] <= 0f) {
                    continue;
                }
                float t = Math.min(1f, e / 0.30f);
                float hv = (float) Math.sqrt(1f - (1f - t) * (1f - t)) * 0.30f;
                hv += lump[i] * 0.16f + rough[i] * 0.055f;
                for (int k = 0; k < cn; k++) {
                    float dx = fx + 0.5f - cx[k];
                    float dy = fy + 0.5f - cy[k];
                    float d2 = (dx * dx + dy * dy) / (cr[k] * cr[k]);
                    if (d2 < 1.7f) {
                        float d = (float) Math.sqrt(d2);
                        float bowl = d < 1f ? (1f - d * d) : 0f;
                        hv -= bowl * cr[k] * 0.62f;
                        hv += cr[k] * 0.20f * Math.max(0f, 1f - Math.abs(d - 1.05f) * 3.2f);
                        dish[i] = Math.max(dish[i], bowl);
                    }
                }
                hgt[i] = hv;
            }
        }
        int[] out = new int[n];
        for (int y = 1; y < size - 1; y++) {
            for (int x = 1; x < size - 1; x++) {
                int i = y * size + x;
                if (cov[i] <= 0f) {
                    continue;
                }
                float nx = (hgt[i - 1] - hgt[i + 1]) * size * 0.75f;
                float ny = (hgt[i - size] - hgt[i + size]) * size * 0.75f;
                float m = (float) Math.sqrt(nx * nx + ny * ny + 1f);
                float nz = 1f / m;
                nx /= m;
                ny /= m;
                // From the front and a little above; the strong light is behind and catches every edge.
                float front = Math.max(0f, 0.80f * nz - 0.46f * ny - 0.30f * nx);
                front = front * (0.35f + 0.65f * front);
                float graze = 1f - nz;
                graze = graze * graze;
                float near = 1f - sat(hgt[i] / 0.33f);
                float back = graze * (0.35f + 1.3f * near);
                float base = 0.55f + 0.55f * lump[i] + 0.35f * (rough[i] - 0.5f);
                base *= 1f - 0.60f * dish[i];
                float v = 1f - Math.abs(vein[i] - 0.5f) * 34f;
                float o = v > 0f ? v * v * step(0.50f, 0.62f, rough[i]) : 0f;
                float lit = 0.05f + 1.15f * front;
                out[i] = argb(cov[i],
                        tint[0] * base * lit + rimC[0] * back + ore[0] * o,
                        tint[1] * base * lit + rimC[1] * back + ore[1] * o,
                        tint[2] * base * lit + rimC[2] * back + ore[2] * o);
            }
        }
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        b.setPixels(out, 0, size, 0, 0, size, size);
        return b;
    }

    /* ================================================================ fire and smoke ===== */

    /**
     * One puff of fire in {@code cells} stages side by side, each {@code cell} square: a white-hot burst
     * that turns orange, breaks up and leaves dark smoke. Drawn as a sprite sheet, scaled and turned.
     */
    static Bitmap fireball(int cell, int cells, int seed) {
        Bitmap b = Bitmap.createBitmap(cell * cells, cell, Bitmap.Config.ARGB_8888);
        int[] out = new int[cell * cell];
        float[] a = fbm(cell, cell, 4, 4, 4, 0.6f, seed);
        float[] f = fbm(cell, cell, 7, 7, 3, 0.55f, seed + 9);
        for (int s = 0; s < cells; s++) {
            float t = s / (float) (cells - 1);
            float rad = 0.30f + 0.16f * (float) Math.sqrt(t);
            for (int y = 0; y < cell; y++) {
                for (int x = 0; x < cell; x++) {
                    int i = y * cell + x;
                    float dx = (x + 0.5f) / cell - 0.5f;
                    float dy = (y + 0.5f) / cell - 0.5f;
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    float n = a[i] * 0.65f + f[(i + s * 37) % f.length] * 0.35f;
                    // Lumpy edge, more ragged as it ages.
                    float e = (rad + (n - 0.5f) * (0.34f + 0.20f * t) - d) / 0.15f;
                    float cov = sat(e) * (1f - step(0.44f, 0.5f, d));
                    if (cov <= 0f) {
                        out[i] = 0;
                        continue;
                    }
                    float heat = sat(1.62f - 1.45f * t - d * (3.1f - 1.4f * t) + (n - 0.5f) * 2.2f);
                    float r = 0.16f + 1.05f * step(0.02f, 0.45f, heat);
                    float g = 0.11f + 0.95f * step(0.22f, 0.95f, heat);
                    float bl = 0.12f + 0.85f * step(0.62f, 1.15f, heat);
                    float smoke = 0.55f + 0.75f * (n - dy * 0.9f);
                    float k = step(0f, 0.3f, heat);
                    r *= k + (1f - k) * smoke;
                    g *= k + (1f - k) * smoke;
                    bl *= k + (1f - k) * smoke;
                    out[i] = argb(cov * (1f - 0.62f * t * (1f - k)), r, g, bl);
                }
            }
            b.setPixels(out, 0, cell, s * cell, 0, cell, cell);
        }
        return b;
    }

    /** A soft lumpy puff as alpha only, to be tinted by the paint. */
    static Bitmap puff(int size, int seed) {
        int[] out = new int[size * size];
        float[] a = fbm(size, size, 4, 4, 4, 0.6f, seed);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x + 0.5f) / size - 0.5f;
                float dy = (y + 0.5f) / size - 0.5f;
                float d = (float) Math.sqrt(dx * dx + dy * dy) * 2f;
                float v = sat(1.25f - 1.35f * d + (a[y * size + x] - 0.5f) * 1.5f) * (1f - step(0.8f, 1f, d));
                out[y * size + x] = (int) (255f * sat(v * v * 1.3f)) << 24;
            }
        }
        return alpha8(out, size, size);
    }

    /** Alpha-only bitmap from ARGB pixels: {@code setPixels} into ALPHA_8 is not reliable on every version. */
    static Bitmap alpha8(int[] argb, int w, int h) {
        Bitmap t = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        new Canvas(b).drawBitmap(t, 0, 0, null);
        t.recycle();
        return b;
    }

    /**
     * An engine plume, hot end at the left, {@code w} by {@code h}: white core, shock diamonds, a ragged
     * tail. Colours run core, body, edge. Mirror the canvas to point it the other way.
     */
    static Bitmap plume(int w, int h, float[] core, float[] body, float[] edge, int seed) {
        int[] out = new int[w * h];
        float[] n = fbm(w, h, 5, 5, 3, 0.55f, seed);
        for (int x = 0; x < w; x++) {
            float t = (x + 0.5f) / w;
            float wd = (0.55f + 0.42f * step(0f, 0.16f, t)) * (float) Math.pow(1f - t, 0.75);
            float dia = (float) Math.cos(t * 26f) * (1f - t) * 0.5f + 0.5f;
            for (int y = 0; y < h; y++) {
                float v = Math.abs((y + 0.5f) / h - 0.5f) * 2f;
                float q = v / Math.max(0.02f, wd * (0.86f + 0.35f * (n[y * w + x] - 0.5f)));
                float a = sat(1f - q);
                a = a * a * (3f - 2f * a);
                float hot = sat(1.15f - q * 1.9f - t * 0.9f + 0.45f * dia * (1f - t));
                float mid = sat(1.35f - q * 1.1f - t * 0.75f);
                float al = a * (1f - t * t) * (0.80f + 0.5f * (n[y * w + x] - 0.3f));
                out[y * w + x] = argb(al, edge[0] + (body[0] - edge[0]) * mid + (core[0] - body[0]) * hot,
                        edge[1] + (body[1] - edge[1]) * mid + (core[1] - body[1]) * hot,
                        edge[2] + (body[2] - edge[2]) * mid + (core[2] - body[2]) * hot);
            }
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.setPixels(out, 0, w, 0, 0, w, h);
        return b;
    }

    /** A bolt of light flying right: hot rounded head, tapering tail. */
    static Bitmap bolt(int w, int h, float[] core, float[] glow) {
        int[] out = new int[w * h];
        for (int x = 0; x < w; x++) {
            float t = (x + 0.5f) / w;
            float along = t < 0.86f ? t / 0.86f : 1f - (t - 0.86f) / 0.14f;
            along = sat(along);
            for (int y = 0; y < h; y++) {
                float v = Math.abs((y + 0.5f) / h - 0.5f) * 2f;
                float wd = t < 0.86f ? 0.25f + 0.75f * (t / 0.86f) : (float) Math.sqrt(sat(1f - (t - 0.86f) * (t - 0.86f) / 0.0196f));
                float q = v / Math.max(0.03f, wd);
                float hot = sat(1.25f - q * 3.4f) * sat(along * 1.6f);
                float gl = sat(1f - q);
                gl = gl * gl * along * along;
                out[y * w + x] = argb(sat(gl * 0.85f + hot), glow[0] + (core[0] - glow[0]) * hot,
                        glow[1] + (core[1] - glow[1]) * hot, glow[2] + (core[2] - glow[2]) * hot);
            }
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.setPixels(out, 0, w, 0, 0, w, h);
        return b;
    }

    /* ================================================================ chapter 6: small craft and damage ===== */

    /** A sprite with a dark edge {@code px} wide all round it, so it stands off whatever is behind. */
    static Bitmap outlined(Bitmap src, float px, int colour) {
        Bitmap b = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.FILTER_BITMAP_FLAG);
        q.setColorFilter(new android.graphics.LightingColorFilter(0xFF000000, colour & 0x00FFFFFF));
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6;
            c.drawBitmap(src, (float) Math.cos(a) * px, (float) Math.sin(a) * px, q);
        }
        q.setColorFilter(null);
        c.drawBitmap(src, 0, 0, q);
        return b;
    }

    /**
     * A Varrak fighter in profile, nose to the LEFT, 160 by 67: a crimson dart with bone-edged wings.
     * {@code roll} (radians) swings the near wing down toward us or up, so a weave is a row of these.
     */
    static Bitmap dart(int width, float roll, Light l) {
        Relief q = new Relief(width, Math.round(width * 0.42f), width / 160f);
        java.util.Random r = new java.util.Random(8);
        int red = 0xFFC4462C;
        int deep = 0xFF6A2018;
        int bone = 0xFFF0DCC0;
        float cy = 33;
        float s = (float) Math.sin(roll);
        float near = 29f * s;
        float far = -24f * s;
        // The far wing, behind the hull.
        q.face(q.quad(72, cy - 1, 112, cy - 1, 146, cy + far, 130, cy + far), deep, 0.1f, s > 0 ? 0.3f : -0.6f);
        q.face(q.quad(72, cy - 1, 76, cy - 1, 134, cy + far, 130, cy + far), mix(bone, deep, 0.4f), -0.3f, -0.4f);
        // Tail fin.
        q.face(q.quad(112, 24, 141, 5, 151, 7, 140, 27), red, -0.35f, -0.25f);
        q.face(q.quad(112, 24, 141, 5, 144, 5, 117, 24), bone, -0.4f, -0.4f);
        // Hull.
        float[] hx = {4, 32, 60, 96, 126, 152};
        float[] top = {34, 26.5f, 22, 19.5f, 20, 26};
        float[] bot = {36, 40.5f, 45, 47, 46, 40};
        Path hull = Relief.band(hx, top, bot);
        q.bend(hull, red, 0, 19, 0, 47, -0.95f, 0.95f);
        q.clip(hull);
        q.armour(new float[] {50, 150}, new float[] {20, 20}, new float[] {33, 33}, 2, 12, 30, 0.4f, r);
        q.box(0, 36.5f, 160, 39.5f, 0xE0301410, -0.5f);
        q.box(84, 25, 104, 28.5f, bone, 0.2f);
        q.box(108, 25, 113, 28.5f, bone, 0.2f);
        q.seam(62, 20, 58, 47, 1.6f, 0.7f);
        q.seam(118, 18, 122, 48, 1.6f, 0.7f);
        q.unclip();
        // The eye.
        q.box(18, 28.5f, 47, 34.5f, 0xFF140606, -0.5f);
        q.lamp(23, 30, 43, 33, 0xFFFFE070);
        q.pool(33, 31.5f, 15, 0x90FFA030);
        // The gun under the chin.
        q.tube(12, 42, 58, 42, 3.4f, 0xFF3A2A28);
        // The near wing, over the hull, with its pod.
        q.face(q.quad(64, cy + 3, 122, cy + 4, 151, cy + 4 + near, 131, cy + 4 + near), red, -0.12f, s > 0 ? -0.72f : 0.62f);
        q.face(q.quad(98, cy + 4, 122, cy + 4, 151, cy + 4 + near, 143, cy + 4 + near), deep, -0.05f, s > 0 ? -0.6f : 0.7f);
        q.face(q.quad(64, cy + 3, 70, cy + 3, 136, cy + 4 + near, 131, cy + 4 + near), bone, -0.45f, s > 0 ? -0.6f : 0.3f);
        q.tube(118, cy + 4 + near, 156, cy + 4 + near, 4.5f, 0xFF50343A);
        // The burner.
        q.tube(146, 33, 157, 33, 13, 0xFF4A3A38);
        q.lamp(155, 28, 159, 38, 0xFFFFE0A0);
        q.pool(156, 33, 13, 0xC0FF8A30);
        return outlined(q.light(l), width / 160f * 1.5f, 0xFF05030A);
    }

    /** A missile in profile, nose to the LEFT, 96 by 29: bone body, red nose and bands, black fins. */
    static Bitmap missile(int width, Light l) {
        Relief q = new Relief(width, Math.round(width * 0.30f), width / 96f);
        q.face(q.quad(70, 14, 86, 3, 93, 3, 88, 14), 0xFF5A4A50, -0.3f, -0.5f);
        q.face(q.quad(70, 15, 86, 26, 93, 26, 88, 15), 0xFF3A2E34, 0f, 0.6f);
        q.tube(16, 14.5f, 88, 14.5f, 12.5f, 0xFFF2E6D2);
        float[] nx = {2, 9, 17};
        q.bend(Relief.band(nx, new float[] {14, 9.6f, 8.3f}, new float[] {15, 19.4f, 20.7f}), 0xFFFF4A2A, 0, 8, 0, 21, -0.9f, 0.9f);
        float[] bx = {30, 35};
        q.bend(Relief.band(bx, new float[] {8.2f, 8.2f}, new float[] {20.8f, 20.8f}), 0xFFFF4A2A, 0, 8, 0, 21, -0.9f, 0.9f);
        bx = new float[] {60, 64};
        q.bend(Relief.band(bx, new float[] {8.2f, 8.2f}, new float[] {20.8f, 20.8f}), 0xFFFF4A2A, 0, 8, 0, 21, -0.9f, 0.9f);
        q.seam(48, 8, 48, 21, 1.2f, 0.7f);
        q.lamp(39, 13, 44, 16, 0xFFFFE070);
        q.pool(41, 14.5f, 9, 0x90FF9030);
        q.lamp(88, 10, 91, 19, 0xFFFFE8B0);
        return outlined(q.light(l), width / 96f * 1.2f, 0xFF05030A);
    }

    /**
     * Tears a sprite into {@code parts} pieces along ragged lines from top to bottom, the torn edges still
     * glowing. {@code mid[i]} becomes where piece i's middle was, from the sprite's own middle, in pixels.
     */
    static Bitmap[] shatter(Bitmap src, int parts, int seed, float[] mid) {
        java.util.Random r = new java.util.Random(seed);
        int w = src.getWidth();
        int h = src.getHeight();
        int steps = 7;
        float jag = w * 0.05f;
        float[][] cut = new float[parts + 1][steps + 1];
        for (int i = 0; i <= parts; i++) {
            float x = i == 0 ? -jag * 2 : i == parts ? w + jag * 2 : w * (i + (r.nextFloat() - 0.5f) * 0.3f) / parts;
            for (int j = 0; j <= steps; j++) {
                cut[i][j] = x + (r.nextFloat() - 0.5f) * 2f * jag;
            }
        }
        Bitmap[] out = new Bitmap[parts];
        Paint s = stroke(1f);
        for (int i = 0; i < parts; i++) {
            float l = w;
            float rr = 0;
            Path p = new Path();
            for (int j = 0; j <= steps; j++) {
                float y = h * j / (float) steps;
                l = Math.min(l, cut[i][j]);
                rr = Math.max(rr, cut[i + 1][j]);
                if (j == 0) {
                    p.moveTo(cut[i][j], y);
                } else {
                    p.lineTo(cut[i][j], y);
                }
            }
            for (int j = steps; j >= 0; j--) {
                p.lineTo(cut[i + 1][j], h * j / (float) steps);
            }
            p.close();
            l = Math.max(0, l);
            rr = Math.min(w, rr);
            Bitmap b = Bitmap.createBitmap(Math.max(1, (int) Math.ceil(rr - l)), h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.translate(-l, 0);
            c.save();
            c.clipPath(p);
            c.drawBitmap(src, 0, 0, null);
            c.restore();
            s.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            int[] col = {0x60FF3A10, 0xC0FF7A20, 0xFFFFE8B0};
            float[] wd = {0.085f, 0.04f, 0.014f};
            for (int k = 0; k < 3; k++) {
                s.setColor(col[k]);
                s.setStrokeWidth(w * wd[k]);
                c.drawPath(p, s);
            }
            s.setXfermode(null);
            out[i] = b;
            mid[i] = (l + rr) / 2f - w / 2f;
        }
        return out;
    }

    /** What a hit leaves on a hull: a ragged hole with embers in it, and soot round it. */
    static Bitmap scar(int size, int seed) {
        int[] out = new int[size * size];
        float[] a = fbm(size, size, 5, 5, 4, 0.6f, seed);
        float[] f = fbm(size, size, 9, 9, 2, 0.6f, seed + 7);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int i = y * size + x;
                float dx = ((x + 0.5f) / size - 0.5f) * 2f;
                float dy = ((y + 0.5f) / size - 0.5f) * 2.5f;
                float d = (float) Math.sqrt(dx * dx + dy * dy) + (a[i] - 0.5f) * 0.55f;
                float edge = 1f - step(0.80f, 1f, Math.max(Math.abs(dx), Math.abs(dy) / 1.25f));
                float soot = sat(1f - (d - 0.22f) / 0.72f) * edge;
                float hole = sat((0.33f - d) / 0.07f);
                // Only some of the torn edge is still hot, and the fire inside sits low in the hole.
                float hot = step(0.44f, 0.66f, f[i]);
                float lip = sat(1f - Math.abs(d - 0.33f) / 0.05f) * hot;
                float ember = hole * sat(0.35f + dy * 1.6f) * (0.35f + 0.65f * hot);
                out[i] = argb(sat(soot * soot * 0.95f + hole), 0.015f + 0.95f * ember + 0.60f * lip,
                        0.012f + 0.36f * ember + 0.22f * lip, 0.02f + 0.07f * ember + 0.05f * lip);
            }
        }
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        b.setPixels(out, 0, size, 0, 0, size, size);
        return b;
    }

    /** A bubble of force, alpha only: clear in the middle, bright at the edge, in a loose honeycomb.
     * {@code from} keeps only the part to the right of that share of the width, fading in from nothing. */
    static Bitmap bubble(int w, int h, float from) {
        int left = (int) (w * from);
        int[] out = new int[(w - left) * h];
        float[] a = fbm(w, h, 6, 4, 3, 0.55f, 77);
        float cell = w / 17f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float dx = ((x + 0.5f) / w - 0.5f) * 2f;
                float dy = ((y + 0.5f) / h - 0.5f) * 2f;
                float d2 = dx * dx + dy * dy;
                if (d2 >= 1f || x < left) {
                    continue;
                }
                float nz = (float) Math.sqrt(1f - d2);
                float rim = 1f - nz;
                // Honeycomb, stretched toward the edge as it would be on a ball.
                float px = (x - w / 2f) / cell * (1f + 0.35f * d2);
                float py = (y - h / 2f) / cell * (1f + 0.35f * d2) * 1.1547f;
                float row = (float) Math.floor(py + 0.5f);
                float qx = px + (((int) row & 1) == 0 ? 0f : 0.5f);
                float ex = Math.abs(qx - (float) Math.floor(qx + 0.5f));
                float ey = Math.abs(py - row) / 1.1547f;
                float e = Math.max(ex, ex * 0.5f + ey * 0.866f);
                float line = step(0.40f, 0.5f, e);
                float v = rim * rim * (0.45f + 0.75f * a[y * w + x]) + line * (0.05f + 0.55f * rim) * step(0.25f, 0.75f, a[y * w + x]);
                v += 0.55f * step(0.80f, 0.97f, rim) * (1f - step(0.985f, 1f, rim));
                if (left > 0) {
                    v *= step(from, from + 0.75f * (1f - from), (x + 0.5f) / w);
                }
                out[y * (w - left) + x - left] = (int) (255f * sat(v)) << 24;
            }
        }
        return alpha8(out, w - left, h);
    }
}
