package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Small effects toolkit shared by the games: particles, screen shake, glow and vignette.
 * Everything is drawn with primitives - there are no image assets anywhere in this app.
 */
final class Fx {

    /** A pool of simple particles: position, velocity, life, size, colour. */
    static final class Particles {
        private static final int MAX = 240;
        private final float[] x = new float[MAX];
        private final float[] y = new float[MAX];
        private final float[] vx = new float[MAX];
        private final float[] vy = new float[MAX];
        private final float[] life = new float[MAX];
        private final float[] maxLife = new float[MAX];
        private final float[] size = new float[MAX];
        private final int[] color = new int[MAX];
        private final boolean[] gravity = new boolean[MAX];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int next;

        void spawn(float px, float py, float pvx, float pvy, float seconds, float radius, int argb,
                   boolean falls) {
            int i = next;
            next = (next + 1) % MAX;
            x[i] = px;
            y[i] = py;
            vx[i] = pvx;
            vy[i] = pvy;
            life[i] = seconds;
            maxLife[i] = seconds;
            size[i] = radius;
            color[i] = argb;
            gravity[i] = falls;
        }

        /** A burst of {@code n} particles from a point, spread in every direction. */
        void burst(float px, float py, int n, float speed, float seconds, float radius, int argb,
                   boolean falls) {
            for (int k = 0; k < n; k++) {
                double a = Math.random() * Math.PI * 2;
                float s = speed * (0.4f + (float) Math.random() * 0.6f);
                spawn(px, py, (float) Math.cos(a) * s, (float) Math.sin(a) * s,
                        seconds * (0.6f + (float) Math.random() * 0.4f), radius, argb, falls);
            }
        }

        void step(float dt, float gravityPx) {
            for (int i = 0; i < MAX; i++) {
                if (life[i] <= 0) {
                    continue;
                }
                life[i] -= dt;
                x[i] += vx[i] * dt;
                y[i] += vy[i] * dt;
                if (gravity[i]) {
                    vy[i] += gravityPx * dt;
                }
                vx[i] *= 0.98f;
            }
        }

        void draw(Canvas c) {
            for (int i = 0; i < MAX; i++) {
                if (life[i] <= 0) {
                    continue;
                }
                float f = life[i] / maxLife[i];
                int a = (int) (((color[i] >>> 24) & 0xFF) * f);
                if (a <= 0) {
                    continue;   // fully faded: a draw that changes no pixel still costs an op
                }
                paint.setColor(color[i]);
                paint.setAlpha(a);
                c.drawCircle(x[i], y[i], size[i] * (0.4f + 0.6f * f), paint);
            }
        }
    }

    /** Decaying random offset for the whole scene. */
    static final class Shake {
        private float amount;
        float dx;
        float dy;

        void kick(float px) {
            amount = Math.max(amount, px);
        }

        void step(float dt) {
            amount = Math.max(0f, amount - amount * 5f * dt - 0.5f * dt);
            dx = (float) (Math.random() - 0.5) * 2f * amount;
            dy = (float) (Math.random() - 0.5) * 2f * amount;
        }
    }

    /**
     * Glows are one shared alpha-only sprite drawn tinted by the paint colour, not a gradient each.
     * Filter only, no anti-alias: the sprite's border texels are already transparent, and an AA
     * quad edge costs coverage work for nothing.
     */
    private static final Paint glowPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * 3.29.0, the tablet's GPU: every glow is the same 128 px ALPHA_8 sprite of a linear radial
     * ramp (alpha 1 at the centre to 0 at the rim - exactly what the old two-stop RadialGradient
     * drew), stretched to the glow's size and coloured by the paint. An ALPHA_8 bitmap takes its
     * colour from the paint (the documented {@code Bitmap.extractAlpha()} behaviour), so one
     * texture serves every colour, alpha and radius in every game.
     *
     * <p>Why: a gradient circle is its own GPU draw with its own shader uniforms, and two of them
     * can never be merged, so a frame with 40 glows was 40 draws. Quads of one shared texture are
     * batched by the renderer when they are drawn back to back (a row of bulbs, a pack's eyes),
     * the texture is uploaded once for the life of the app, and the per-draw setup is a textured
     * quad instead of building a gradient program. The quad covers 27% more pixels than the circle
     * did, all of them transparent outside it - a fair trade for the draw count.
     *
     * <p>History: 3.19.5 cached the gradients (a new one per call was garbage), 3.25.0 made the
     * cache allocation-free. This replaces both: there is nothing left to cache.
     */
    private static final int GLOW_PX = 128;
    private static Bitmap glowSprite;
    private static final RectF glowDst = new RectF();

    private static Bitmap glowSprite() {
        if (glowSprite == null) {
            int n = GLOW_PX;
            int[] px = new int[n * n];
            float half = n / 2f;
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    float dx = x + 0.5f - half;
                    float dy = y + 0.5f - half;
                    float d = (float) Math.sqrt(dx * dx + dy * dy) / half;
                    int a = d >= 1f ? 0 : Math.round(255f * (1f - d));
                    px[y * n + x] = a << 24;
                }
            }
            Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8);
            b.setPixels(px, 0, n, 0, 0, n, n);
            glowSprite = b;
        }
        return glowSprite;
    }

    /** Soft radial glow, e.g. behind the player or around a coin. */
    static void glow(Canvas c, float cx, float cy, float radius, int argb) {
        if ((argb >>> 24) == 0 || radius <= 0f) {
            return;
        }
        float r = Math.max(1f, Math.round(radius));
        glowDst.set(cx - r, cy - r, cx + r, cy + r);
        glowPaint.setColor(argb);
        c.drawBitmap(glowSprite(), null, glowDst, glowPaint);
    }

    /**
     * One vignette gradient per screen size and tint, built at FULL edge opacity. The strength is
     * then applied through the paint's alpha, which a shader is multiplied by - the same behaviour
     * that once dimmed two skies by accident, used on purpose. Before 3.25.0 this built a new
     * RadialGradient on every call, and Zombie Run, Crew Boat and Night Grid call it every frame.
     */
    private static final int VIGNETTE_SLOTS = 4;
    private static final long[] vignetteKeys = new long[VIGNETTE_SLOTS];
    private static final RadialGradient[] vignetteShaders = new RadialGradient[VIGNETTE_SLOTS];
    private static int vignetteNext;

    /** Darkens the edges; {@code strength} 0..1, tinted so danger can read as red. */
    static void vignette(Canvas c, float w, float h, float strength, int tint) {
        if (strength <= 0.01f) {
            return;
        }
        int a = (int) (Math.min(1f, strength) * 200);
        int rgb = tint & 0x00FFFFFF;
        int iw = Math.round(w);
        int ih = Math.round(h);
        // Width and height in 20 bits each, tint in 24: unique for any real screen.
        long key = ((long) (iw & 0xFFFFF) << 44) | ((long) (ih & 0xFFFFF) << 24) | rgb;
        RadialGradient g = null;
        for (int i = 0; i < VIGNETTE_SLOTS; i++) {
            if (vignetteShaders[i] != null && vignetteKeys[i] == key) {
                g = vignetteShaders[i];
                break;
            }
        }
        if (g == null) {
            g = new RadialGradient(w / 2f, h / 2f, Math.max(w, h) * 0.75f,
                    new int[] {0x00000000, 0x00000000, 0xFF000000 | rgb}, new float[] {0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);
            vignetteShaders[vignetteNext] = g;
            vignetteKeys[vignetteNext] = key;
            vignetteNext = (vignetteNext + 1) % VIGNETTE_SLOTS;
        }
        vignettePaint.setColor(0xFFFFFFFF);
        vignettePaint.setAlpha(a);
        vignettePaint.setShader(g);
        // 3.29.0: only where the vignette is not transparent. The gradient is clear out to 55% of
        // its radius, and on a landscape screen that clear disc spans the full height across the
        // middle: on the tablet's 1896x904 game view, a band 1,270 px wide in which every pixel
        // was blended with nothing. Drawing just the two side strips (or top and bottom bands on a
        // portrait view) gives the identical picture for a third of the fill. A full-screen
        // blended pass every frame was one of the heaviest single draws a game made.
        float cx = w / 2f;
        float cy = h / 2f;
        float r0 = Math.max(w, h) * 0.75f * 0.55f - 1f;
        if (r0 > cy && r0 * r0 - cy * cy > 0f) {
            float band = (float) Math.sqrt(r0 * r0 - cy * cy);
            c.drawRect(0, 0, cx - band, h, vignettePaint);
            c.drawRect(cx + band, 0, w, h, vignettePaint);
        } else if (r0 > cx && r0 * r0 - cx * cx > 0f) {
            float band = (float) Math.sqrt(r0 * r0 - cx * cx);
            c.drawRect(0, 0, w, cy - band, vignettePaint);
            c.drawRect(0, cy + band, w, h, vignettePaint);
        } else {
            c.drawRect(0, 0, w, h, vignettePaint);
        }
        vignettePaint.setShader(null);
        vignettePaint.setAlpha(255);
    }

    /** Horizontal speed lines that thicken with speed, for a sense of pace. */
    static void speedLines(Canvas c, Paint p, float w, float h, float speed, double t, float density) {
        float strength = Math.max(0f, Math.min(1f, (speed - 2.2f) / 2.5f));
        if (strength <= 0f) {
            return;
        }
        p.setColor(0xFFFFFFFF);
        p.setStrokeWidth(1.5f * density);
        for (int i = 0; i < 14; i++) {
            float y = h * ((i * 0.071f + 0.03f) % 1f);
            float len = (40f + (i % 5) * 30f) * density * strength;
            float x = (float) ((w + len) - ((t * (900 + i * 140) * density) % (w + len)));
            p.setAlpha((int) (70 * strength));
            c.drawLine(x, y, x + len, y, p);
        }
    }
}
