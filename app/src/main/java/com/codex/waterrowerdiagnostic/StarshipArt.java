package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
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

    /** The Lumen Choir's flagship, bow to the LEFT: a long lens of pale crystal with three spires. */
    static Bitmap flagship(int width) {
        int height = Math.round(width * 0.42f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 1000f;
        c.scale(k, k);
        Paint f = fill();
        Paint s = stroke(3f);
        // Spires.
        float[] sx = {380, 520, 660};
        float[] sh = {150, 210, 130};
        for (int i = 0; i < 3; i++) {
            Path sp = new Path();
            sp.moveTo(sx[i] - 40, 230);
            sp.lineTo(sx[i] - 6, 230 - sh[i]);
            sp.lineTo(sx[i] + 6, 230 - sh[i]);
            sp.lineTo(sx[i] + 40, 230);
            sp.close();
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(sx[i] - 40, 0, sx[i] + 40, 0, 0xFFF4ECFF, 0xFF6A50B0, Shader.TileMode.CLAMP));
            c.drawPath(sp, f);
        }
        // The lens.
        Path lens = new Path();
        lens.moveTo(10, 250);
        lens.cubicTo(200, 170, 760, 160, 990, 230);
        lens.cubicTo(760, 330, 220, 330, 10, 250);
        lens.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 165, 0, 330,
                new int[] {0xFFFBF6FF, 0xFFC0A8F0, 0xFF6A50B0, 0xFF2A1E50}, new float[] {0f, 0.3f, 0.7f, 1f},
                Shader.TileMode.CLAMP));
        c.drawPath(lens, f);
        f.setShader(null);
        // Facets and glowing seams.
        s.setStrokeWidth(2.5f);
        s.setColor(0xB0FFFFFF);
        c.save();
        c.clipPath(lens);
        for (int i = 0; i < 14; i++) {
            float x = 60 + i * 66;
            c.drawLine(x, 160, x + 40, 340, s);
        }
        s.setColor(0xFFE8D8FF);
        s.setStrokeWidth(4f);
        c.drawLine(10, 250, 990, 232, s);
        c.restore();
        // A ring of lights along the belly.
        f.setColor(0xFFFFFFFF);
        for (int i = 0; i < 24; i++) {
            float x = 80 + i * 36;
            c.drawCircle(x, 278 + (float) Math.sin(i * 0.5f) * 6, 3.5f, f);
        }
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
}
