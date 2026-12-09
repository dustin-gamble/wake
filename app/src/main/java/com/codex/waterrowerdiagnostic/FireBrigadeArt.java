package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/**
 * FIRE BRIGADE's art. Everything here is baked ONCE into bitmaps - the night sky, the skyline, the
 * street, each burning building's facade, the fire engine and every sprite (flame frames, smoke, steam,
 * water, crew, residents, helicopter, crowd) - so a frame only blits. This is the tablet's answer: its
 * GPU is the wall (CLAUDE.md, "The tablet is GPU-bound"), and paths, blurs and gradients cost nothing
 * when they are drawn once into a bitmap on the CPU.
 *
 * <p>Nothing here keeps state, and every method makes its own Paints, so a building can be baked on a
 * background thread while the current one burns. All art is original: invented building names, a
 * generic fire crew, cartoon residents and pets.
 */
final class FireBrigadeArt {

    private FireBrigadeArt() {
    }

    /* ================================================================ buildings ===== */

    static final int BRICK = 0;
    static final int STONE = 1;
    static final int CONCRETE = 2;
    static final int GLASS = 3;

    static final int ROOF_TANK = 0;
    static final int ROOF_SIGN = 1;
    static final int ROOF_PLANT = 2;
    static final int ROOF_SPIRE = 3;

    static final class Spec {
        final String name;
        final int floors;
        final int cols;
        final int style;
        final int roof;
        /** Column pitch in units (u = 1 on the tablet's 1896 x 830 game view). */
        final float pitch;
        final int wall;
        final int trim;

        Spec(String name, int floors, int cols, int style, int roof, float pitch, int wall, int trim) {
            this.name = name;
            this.floors = floors;
            this.cols = cols;
            this.style = style;
            this.roof = roof;
            this.pitch = pitch;
            this.wall = wall;
            this.trim = trim;
        }
    }

    /** The calls, in order: each one taller than the last, then a second, harder district. */
    static final Spec[] SPECS = {
            new Spec("MAPLE COURT", 4, 4, BRICK, ROOF_TANK, 116f, 0xFF7A3426, 0xFFE2D3B6),
            new Spec("THE LANTERN HOTEL", 6, 5, STONE, ROOF_SIGN, 104f, 0xFF8E8470, 0xFFEDE4CC),
            new Spec("BELLWAY OFFICES", 8, 5, CONCRETE, ROOF_PLANT, 100f, 0xFF5E6874, 0xFFC4CED8),
            new Spec("SKYREACH TOWER", 9, 4, GLASS, ROOF_SPIRE, 102f, 0xFF2B5874, 0xFFA6C8DA),
            new Spec("COPPER MILL LOFTS", 5, 5, BRICK, ROOF_TANK, 104f, 0xFF5E3A2A, 0xFFD8C090),
            new Spec("GRAND ARCADE HOTEL", 7, 5, STONE, ROOF_SIGN, 100f, 0xFF7E6A5C, 0xFFF0D9B0),
            new Spec("HARBOURVIEW HOUSE", 8, 4, CONCRETE, ROOF_PLANT, 106f, 0xFF6C685E, 0xFFD8D2C2),
            new Spec("SUMMIT TOWER", 10, 4, GLASS, ROOF_SPIRE, 98f, 0xFF2A4C74, 0xFFB4C8E2),
    };

    /** One building's layout (in its own bitmap's coordinates: the bottom row is the pavement) and art. */
    static final class Building {
        Spec spec;
        int call;
        int floors;
        int cols;
        float floorH;
        float pitch;
        float side;
        float parapet;
        float extra;
        float ww;
        float wh;
        int bw;
        int fh;
        /** Local y of the roof line (top of the top floor). */
        float roofY;
        float[] wx;
        float[] wy;
        Bitmap facade;
        Bitmap lit;
        Bitmap charred;
        Bitmap soot;
        /**
         * Everything standing on the roof (the facade above its parapet), drawn again after the smoke so
         * the plume rises behind the water tower, plant and masts and they stand against it. Null if none.
         */
        Bitmap roof;
        Bitmap gauge;
        /** Sky, skyline, neighbours and street for this call's camera position, in one full-screen bitmap. */
        Bitmap backdrop;

        float bodyH() {
            return floors * floorH;
        }
    }

    static Building layout(Spec s, float groundY, float u) {
        Building b = new Building();
        b.spec = s;
        b.floors = s.floors;
        b.cols = s.cols;
        b.floorH = Math.min(128f * u, (groundY - 60f * u) / (s.floors + 0.3f));
        // A closer camera: bays 18% wider than first drawn. Height was already the limit (a 4-floor
        // building with its water tower fills the view), so the building grows across the street.
        b.pitch = s.pitch * u * 1.18f;
        b.side = b.pitch * 0.36f;
        b.parapet = (s.style == BRICK ? 22f : s.style == STONE ? 24f : s.style == CONCRETE ? 14f : 12f) * u;
        float want = (s.roof == ROOF_TANK ? 104f : s.roof == ROOF_SIGN ? 76f : s.roof == ROOF_PLANT ? 66f : 240f) * u;
        float room = groundY - s.floors * b.floorH - b.parapet;
        b.extra = Math.max(0f, Math.min(want, room));
        switch (s.style) {
            case BRICK:
                b.ww = b.pitch * 0.50f;
                b.wh = b.floorH * 0.58f;
                break;
            case STONE:
                b.ww = b.pitch * 0.50f;
                b.wh = b.floorH * 0.60f;
                break;
            case CONCRETE:
                b.ww = b.pitch * 0.74f;
                b.wh = b.floorH * 0.54f;
                break;
            default:
                b.ww = b.pitch * 0.84f;
                b.wh = b.floorH * 0.68f;
                break;
        }
        b.bw = Math.round(2 * b.side + s.cols * b.pitch);
        b.fh = Math.round(s.floors * b.floorH + b.parapet + b.extra);
        b.roofY = b.fh - s.floors * b.floorH;
        int n = s.floors * s.cols;
        b.wx = new float[n];
        b.wy = new float[n];
        for (int f = 0; f < s.floors; f++) {
            float floorTop = b.fh - (f + 1) * b.floorH;
            for (int c = 0; c < s.cols; c++) {
                int i = f * s.cols + c;
                b.wx[i] = b.side + c * b.pitch + (b.pitch - b.ww) / 2f;
                b.wy[i] = floorTop + (b.floorH - b.wh) * 0.42f;
            }
        }
        return b;
    }

    /** Bakes a laid-out building's facade, window sprites and gauge. Safe off the UI thread. */
    static void bake(Building b, float u, float density) {
        b.facade = facade(b, u, density);
        int rh = Math.min(b.fh, Math.round(b.roofY - b.parapet));
        b.roof = b.extra >= 24f * u && rh >= 2 ? Bitmap.createBitmap(b.facade, 0, 0, b.bw, rh) : null;
        int iw = Math.max(4, Math.round(b.ww));
        int ih = Math.max(4, Math.round(b.wh));
        b.lit = litWindow(iw, ih, b.spec.style);
        b.charred = charredWindow(iw, ih, b.spec.style);
        b.soot = soot(Math.max(8, Math.round(b.ww * 1.5f)), Math.max(8, Math.round(b.wh * 1.9f)));
        b.gauge = gauge(b, u, density);
    }

    /* ================================================================ helpers ===== */

    static int shade(int c, float k) {
        int a = c >>> 24;
        int r = Math.max(0, Math.min(255, Math.round(((c >> 16) & 255) * k)));
        int g = Math.max(0, Math.min(255, Math.round(((c >> 8) & 255) * k)));
        int bl = Math.max(0, Math.min(255, Math.round((c & 255) * k)));
        return (a << 24) | (r << 16) | (g << 8) | bl;
    }

    static int jitter(int c, Random r, int amt) {
        int d = r.nextInt(amt * 2 + 1) - amt;
        int rr = clamp(((c >> 16) & 255) + d + r.nextInt(5) - 2);
        int gg = clamp(((c >> 8) & 255) + d + r.nextInt(5) - 2);
        int bb = clamp((c & 255) + d + r.nextInt(5) - 2);
        return (c & 0xFF000000) | (rr << 16) | (gg << 8) | bb;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    static int alpha(int rgb, int a) {
        return (Math.max(0, Math.min(255, a)) << 24) | (rgb & 0xFFFFFF);
    }

    private static Bitmap make(int w, int h) {
        return Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
    }

    private static Paint paint() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        return p;
    }

    /** A vertical gradient fill. The colour is set white first: a shader draws at the paint's alpha. */
    private static void vgrad(Canvas c, Paint p, float l, float t, float r, float b, int top, int bottom) {
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, t, 0, b, top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(l, t, r, b, p);
        p.setShader(null);
    }

    private static void radial(Canvas c, Paint p, float x, float y, float r, int inner, int outer) {
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(x, y, r, inner, outer, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
        p.setShader(null);
    }

    /* ================================================================ sprites ===== */

    /** A soft light: alpha-only, tinted by the paint, drawn additively for fire and lamps. */
    static Bitmap glow(int n) {
        int[] px = new int[n * n];
        float half = n / 2f;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float dx = x + 0.5f - half;
                float dy = y + 0.5f - half;
                float d = (float) Math.sqrt(dx * dx + dy * dy) / half;
                float a = d >= 1f ? 0f : (1f - d) * (1f - d);
                px[y * n + x] = Math.round(255f * a) << 24;
            }
        }
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8);
        b.setPixels(px, 0, n, 0, 0, n, n);
        return b;
    }

    /**
     * Soot climbing a wall above a burnt window: alpha only, dense at the bottom, spreading and fading
     * upward. Tinted black by the paint.
     */
    static Bitmap soot(int w, int h) {
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            float ty = 1f - (y + 0.5f) / h;
            float half = 0.36f + 0.42f * ty;
            float v = ty < 0.12f ? ty / 0.12f : (float) Math.pow(1f - (ty - 0.12f) / 0.88f, 1.25);
            for (int x = 0; x < w; x++) {
                float d = Math.abs(x + 0.5f - w / 2f) / (half * w / 2f);
                float a = d >= 1f ? 0f : (1f - d * d) * v;
                px[y * w + x] = Math.round(255f * a) << 24;
            }
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        b.setPixels(px, 0, w, 0, 0, w, h);
        return b;
    }

    /** A searchlight beam, apex at the left middle, opening to the right. Alpha only. */
    static Bitmap cone(int len, int wid) {
        int[] px = new int[len * wid];
        for (int x = 0; x < len; x++) {
            float along = (x + 0.5f) / len;
            float half = (0.05f + 0.95f * along) * wid / 2f;
            float fall = (float) Math.pow(1f - along, 0.8) * Math.min(1f, along * 14f);
            for (int y = 0; y < wid; y++) {
                float d = Math.abs(y + 0.5f - wid / 2f) / half;
                float a = d >= 1f ? 0f : (1f - d * d) * fall;
                px[y * len + x] = Math.round(255f * a) << 24;
            }
        }
        Bitmap b = Bitmap.createBitmap(len, wid, Bitmap.Config.ALPHA_8);
        b.setPixels(px, 0, len, 0, 0, len, wid);
        return b;
    }

    /** A blob of the jet: white core, pale blue body, soft edge. Overlapped, they make a solid stream. */
    static Bitmap blob(int n) {
        Bitmap b = make(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(n / 2f, n / 2f, n / 2f,
                new int[] {0xFFFFFFFF, 0xF4EAF7FF, 0xA89CD2FF, 0x00609CE0},
                new float[] {0f, 0.32f, 0.68f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(n / 2f, n / 2f, n / 2f, p);
        return b;
    }

    /**
     * The jet's core: a capsule, white along its middle with a highlight on its upper side, pale blue to
     * a deeper blue rim. Laid end to end along the stream at its tangent, overlapping, it is one solid
     * rope of water: the overlaps are opaque, so no joins show.
     */
    static Bitmap rope(int len, int th) {
        int[] px = new int[len * th];
        float r = th / 2f;
        for (int y = 0; y < th; y++) {
            float v = (y + 0.5f - r) / r;
            float av = Math.abs(v);
            float body = Math.max(0f, Math.min(1f, (1f - av) / 0.6f));
            float core = Math.max(0f, 1f - av / 0.42f);
            float hi = Math.max(0f, 1f - Math.abs(v + 0.40f) / 0.17f);
            float under = Math.max(0f, (v - 0.35f) / 0.65f);
            // Rim 0x5E98DC -> body 0xBCDDFA -> core 0xF2FAFF, a white highlight, a deeper underside.
            float cr = 0x5E + (0xBC - 0x5E) * body;
            float cg = 0x98 + (0xDD - 0x98) * body;
            float cb = 0xDC + (0xFA - 0xDC) * body;
            cr += (0xF2 - cr) * core;
            cg += (0xFA - cg) * core;
            cb += (0xFF - cb) * core;
            cr += (255 - cr) * hi;
            cg += (255 - cg) * hi;
            cb += (255 - cb) * hi;
            cr *= 1f - 0.28f * under;
            cg *= 1f - 0.20f * under;
            cb *= 1f - 0.08f * under;
            for (int x = 0; x < len; x++) {
                float fx = x + 0.5f;
                float dxs = fx < r ? r - fx : fx > len - r ? fx - (len - r) : 0f;
                float dy = y + 0.5f - r;
                float d = (float) Math.sqrt(dxs * dxs + dy * dy);
                float aa = Math.max(0f, Math.min(1f, (r - d) / 1.3f));
                float a = aa * (0.80f + 0.20f * body);
                // setPixels takes unpremultiplied colour.
                px[y * len + x] = (Math.round(255f * a) << 24) | (clamp(Math.round(cr)) << 16)
                        | (clamp(Math.round(cg)) << 8) | clamp(Math.round(cb));
            }
        }
        Bitmap b = Bitmap.createBitmap(len, th, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, len, 0, 0, len, th);
        return b;
    }

    /**
     * The mist around the jet: alpha only, a tent along its length and soft across it. Drawn added with
     * each sprite twice as long as its step, the tents of neighbours sum to a flat sheath.
     */
    static Bitmap sheath(int len, int th) {
        int[] px = new int[len * th];
        for (int y = 0; y < th; y++) {
            float v = (y + 0.5f - th / 2f) / (th / 2f);
            float across = Math.max(0f, 1f - v * v);
            across *= across;
            for (int x = 0; x < len; x++) {
                float along = 1f - Math.abs(2f * (x + 0.5f) / len - 1f);
                px[y * len + x] = Math.round(255f * along * across) << 24;
            }
        }
        Bitmap b = Bitmap.createBitmap(len, th, Bitmap.Config.ALPHA_8);
        b.setPixels(px, 0, len, 0, 0, len, th);
        return b;
    }

    /**
     * Spray breaking up: the apex at the left middle, a fan of mist, filaments and droplets opening to
     * the right and thinning out.
     */
    static Bitmap fan(int len, int wid, long seed) {
        int[] px = new int[len * wid];
        for (int x = 0; x < len; x++) {
            float along = (x + 0.5f) / len;
            float half = (0.10f + 0.90f * along) * wid / 2f;
            float fall = (float) Math.pow(1f - along, 0.9) * Math.min(1f, along * 7f);
            for (int y = 0; y < wid; y++) {
                float d = Math.abs(y + 0.5f - wid / 2f) / half;
                float a = d >= 1f ? 0f : (1f - d * d) * fall * 0.50f;
                px[y * len + x] = (Math.round(255f * a) << 24) | 0xDCEEFF;
            }
        }
        Bitmap b = Bitmap.createBitmap(len, wid, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, len, 0, 0, len, wid);
        Canvas c = new Canvas(b);
        Paint p = paint();
        Random r = new Random(seed);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int k = 0; k < 9; k++) {
            float ang = (r.nextFloat() - 0.5f) * 0.75f;
            float l0 = len * (0.05f + r.nextFloat() * 0.15f);
            float l1 = len * (0.45f + r.nextFloat() * 0.40f);
            p.setStrokeWidth(Math.max(1f, wid * (0.025f + r.nextFloat() * 0.02f)));
            p.setColor(alpha(0xEAF6FF, 110 + r.nextInt(80)));
            c.drawLine(l0, wid / 2f + (float) Math.sin(ang) * l0, l1, wid / 2f + (float) Math.sin(ang) * l1, p);
        }
        p.setStyle(Paint.Style.FILL);
        for (int k = 0; k < 70; k++) {
            float along = (float) Math.sqrt(r.nextFloat()) * 0.95f;
            float x = along * len;
            float half = (0.10f + 0.90f * along) * wid / 2f;
            float y = wid / 2f + (r.nextFloat() * 2f - 1f) * half * 0.9f;
            float rad = Math.max(0.8f, wid * (0.012f + r.nextFloat() * 0.022f));
            p.setColor(alpha(r.nextInt(3) == 0 ? 0xFFFFFF : 0xBFE0FF, 150 + r.nextInt(105)));
            c.drawCircle(x, y, rad, p);
        }
        return b;
    }

    /**
     * A billow of smoke as a grey shape (lighter belly, darker crown) that the game tints per puff with a
     * colour filter: warm brown low by the fire, cooling to blue-grey as it climbs into the sky.
     */
    static Bitmap smokePuff(int n, long seed) {
        Bitmap b = make(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        Random r = new Random(seed);
        for (int k = 0; k < 9; k++) {
            float cx = n / 2f + (r.nextFloat() - 0.5f) * n * 0.36f;
            float cy = n / 2f + (r.nextFloat() - 0.5f) * n * 0.30f - (k < 4 ? n * 0.07f : 0f);
            float rad = n * (0.19f + r.nextFloat() * 0.13f);
            int g = 150 + r.nextInt(50);
            int inner = (0xE0 << 24) | (g << 16) | (g << 8) | g;
            int mid = (0x96 << 24) | ((g - 30) << 16) | ((g - 30) << 8) | (g - 30);
            p.setColor(0xFFFFFFFF);
            p.setShader(new RadialGradient(cx, cy, rad, new int[] {inner, mid, 0x00000000},
                    new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, rad, p);
        }
        p.setShader(null);
        // Lit belly, shadowed crown: it reads as a lump lit from the fire below.
        Paint a = paint();
        a.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        a.setColor(0xFFFFFFFF);
        a.setShader(new LinearGradient(0, n * 0.25f, 0, n * 0.85f, 0x50000000, 0x60FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, n, n, a);
        return b;
    }

    /** A water droplet with a highlight. */
    static Bitmap droplet(int n) {
        Bitmap b = make(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(n / 2f, n / 2f, n / 2f,
                new int[] {0xFFFFFFFF, 0xE6CDEBFF, 0x707CB8F0, 0x00000000},
                new float[] {0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(n / 2f, n / 2f, n / 2f, p);
        return b;
    }

    /**
     * A billow of smoke (charcoal, lit warm underneath by the fire) or steam (bright white): several
     * overlapping soft lobes so it reads as a cloud, not a disc.
     */
    static Bitmap puff(int n, boolean steam, long seed) {
        Bitmap b = make(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        Random r = new Random(seed);
        int inner = steam ? 0xD8F6F8FB : 0xC0605854;
        int mid = steam ? 0x90E4EAF0 : 0x80484240;
        for (int k = 0; k < 8; k++) {
            float cx = n / 2f + (r.nextFloat() - 0.5f) * n * 0.34f;
            float cy = n / 2f + (r.nextFloat() - 0.5f) * n * 0.26f - (k < 3 ? n * 0.06f : 0f);
            float rad = n * (0.20f + r.nextFloat() * 0.12f);
            p.setColor(0xFFFFFFFF);
            p.setShader(new RadialGradient(cx, cy, rad, new int[] {inner, mid, 0x00000000},
                    new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, rad, p);
        }
        p.setShader(null);
        if (steam) {
            radial(c, p, n * 0.42f, n * 0.38f, n * 0.22f, 0x60FFFFFF, 0x00FFFFFF);
        } else {
            // Firelight on the belly, a cool top: the billow reads as lit from the burning windows below.
            radial(c, p, n * 0.5f, n * 0.70f, n * 0.34f, 0x709A5630, 0x009A5630);
            radial(c, p, n * 0.46f, n * 0.30f, n * 0.24f, 0x30202838, 0x00202838);
        }
        return b;
    }

    /**
     * Flame tongues: {@code frames} cells in a row, each a layered teardrop (deep red rim, orange,
     * yellow, a pale core) whose wobble advances one step per frame so the sheet loops. Softened with a
     * blur at bake time - a draw-time blur would be fatal on the tablet.
     */
    static Bitmap flameSheet(int fw, int fh, int frames) {
        Bitmap b = make(fw * frames, fh);
        Canvas c = new Canvas(b);
        Paint p = paint();
        Path path = new Path();
        for (int f = 0; f < frames; f++) {
            float ph = (float) (f * Math.PI * 2 / frames);
            c.save();
            c.clipRect(f * fw, 0, f * fw + fw, fh);
            c.translate(f * fw, 0);
            float cx = fw / 2f;
            float base = fh - fw * 0.12f;
            float tall = fh - fw * 0.30f;
            layer(c, p, path, cx, base, fw * 0.40f, tall * 0.86f, ph, fw * 0.13f, 0xC8D23818, fw * 0.09f);
            layer(c, p, path, cx, base, fw * 0.31f, tall * 0.72f, ph + 0.3f, fw * 0.11f, 0xE8FF7418, fw * 0.06f);
            layer(c, p, path, cx, base, fw * 0.21f, tall * 0.54f, ph + 0.6f, fw * 0.08f, 0xF2FFBE36, fw * 0.045f);
            layer(c, p, path, cx, base, fw * 0.12f, tall * 0.32f, ph + 0.9f, fw * 0.05f, 0xFFFFF4CC, fw * 0.03f);
            // A tongue that has broken free near the top on some frames: fire licks, it does not stand still.
            if (f % 3 != 1) {
                float k = (f % 3) / 2f;
                float ty = base - tall * (0.80f + 0.12f * k);
                layer(c, p, path, cx + (float) Math.sin(ph) * fw * 0.10f, ty, fw * 0.09f, tall * 0.16f,
                        ph * 2f, fw * 0.03f, 0xD0FF8A24, fw * 0.04f);
            }
            c.restore();
        }
        return b;
    }

    private static void layer(Canvas c, Paint p, Path path, float cx, float base, float halfW, float height,
                              float ph, float sway, int colour, float blur) {
        path.reset();
        int n = 16;
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            float y = base - t * height;
            float wob = wobble(t, ph, sway);
            float hw = halfW * width(t) * (1f + 0.15f * (float) Math.sin(t * 7.5f + ph * 1.3f));
            if (i == 0) {
                path.moveTo(cx + wob - hw, y);
            } else {
                path.lineTo(cx + wob - hw, y);
            }
        }
        for (int i = n; i >= 0; i--) {
            float t = i / (float) n;
            float y = base - t * height;
            float wob = wobble(t, ph, sway);
            float hw = halfW * width(t) * (1f + 0.15f * (float) Math.sin(t * 6.1f + ph * 1.7f + 1.1f));
            path.lineTo(cx + wob + hw, y);
        }
        path.close();
        p.setColor(colour);
        p.setMaskFilter(blur > 0.5f ? new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) : null);
        c.drawPath(path, p);
        p.setMaskFilter(null);
    }

    private static float wobble(float t, float ph, float sway) {
        return (float) (Math.sin(t * 4.2 + ph) * sway * t + Math.sin(t * 9.0 + ph * 1.7) * sway * 0.4 * t);
    }

    /** Width along a flame: a rounded bottom, a belly at a fifth of the way up, then a taper to the tip. */
    private static float width(float t) {
        if (t < 0.2f) {
            return 0.25f + 0.75f * (float) Math.sqrt(t / 0.2f);
        }
        return (float) Math.pow(1f - (t - 0.2f) / 0.8f, 0.85);
    }

    /* ================================================================ backdrop layers ===== */

    /** The night sky at half resolution (drawn stretched; it is all soft gradients). */
    static Bitmap sky(int w, int h, float groundY) {
        Bitmap b = make(w, h);
        Canvas c = new Canvas(b);
        Paint p = paint();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, groundY,
                new int[] {0xFF03050C, 0xFF070C1C, 0xFF141932, 0xFF30203A, 0xFF5A2E2C},
                new float[] {0f, 0.35f, 0.62f, 0.86f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        Random r = new Random(11);
        for (int i = 0; i < 170; i++) {
            float x = r.nextFloat() * w;
            float y = (float) Math.pow(r.nextFloat(), 1.5) * groundY * 0.72f;
            int a = (int) (50 + r.nextFloat() * 170 * (1f - y / groundY));
            p.setColor(alpha(r.nextInt(4) == 0 ? 0xFFE6C8 : 0xDDE6FF, a));
            c.drawCircle(x, y, 0.35f + r.nextFloat() * (r.nextInt(9) == 0 ? 1.1f : 0.5f), p);
        }
        // Long thin cloud catching the city's glow.
        for (int i = 0; i < 5; i++) {
            float cx = r.nextFloat() * w;
            float cy = groundY * (0.30f + r.nextFloat() * 0.30f);
            float cw = w * (0.18f + r.nextFloat() * 0.2f);
            p.setColor(0xFFFFFFFF);
            p.setShader(new RadialGradient(cx, cy, cw / 2f, 0x26C08070, 0x00C08070, Shader.TileMode.CLAMP));
            c.save();
            c.scale(1f, 0.12f, cx, cy);
            c.drawCircle(cx, cy, cw / 2f, p);
            c.restore();
        }
        p.setShader(null);
        // The moon, upper right, away from the building and the HUD.
        float mx = w * 0.80f;
        float my = groundY * 0.16f;
        float mr = groundY * 0.045f;
        radial(c, p, mx, my, mr * 5f, 0x40C8D4F0, 0x00A0B0E0);
        p.setColor(0xFFE9ECF2);
        c.drawCircle(mx, my, mr, p);
        p.setColor(0x26707C94);
        c.drawCircle(mx - mr * 0.30f, my - mr * 0.18f, mr * 0.24f, p);
        c.drawCircle(mx + mr * 0.28f, my + mr * 0.30f, mr * 0.17f, p);
        c.drawCircle(mx + mr * 0.12f, my - mr * 0.42f, mr * 0.10f, p);
        // Dark corners, so the eye goes to the fire.
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, w * 0.14f, 0, 0x70000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w * 0.14f, h, p);
        p.setShader(new LinearGradient(w, 0, w * 0.86f, 0, 0x70000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(w * 0.86f, 0, w, h, p);
        p.setShader(null);
        return b;
    }

    /** The far city, tileable across {@code W}: two rows of towers with a few lit windows. */
    static Bitmap skyline(int W, int sh, float u) {
        Bitmap bm = make(W, sh);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Random r = new Random(21);
        for (int row = 0; row < 2; row++) {
            float x = -20f * u * r.nextFloat();
            while (x < W) {
                float bw = (row == 0 ? 30 + r.nextFloat() * 70 : 44 + r.nextFloat() * 86) * u;
                float frac = row == 0 ? 0.42f + r.nextFloat() * 0.48f : 0.22f + r.nextFloat() * 0.40f;
                if (r.nextInt(8) == 0) {
                    frac = Math.min(0.97f, frac * 1.5f);
                }
                float bh = sh * frac;
                long seed = r.nextLong();
                tower(c, p, new Random(seed), x, sh - bh, bw, bh, row, u, sh);
                if (x + bw > W) {
                    tower(c, p, new Random(seed), x - W, sh - bh, bw, bh, row, u, sh);
                }
                if (x < 0) {
                    tower(c, p, new Random(seed), x + W, sh - bh, bw, bh, row, u, sh);
                }
                x += bw + (r.nextFloat() * 10f - 2f) * u;
            }
        }
        // Haze: the far city sits in the glow of its own lights, which is what puts it behind the near blocks.
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        vgrad(c, p, 0, 0, W, sh, 0x10405070, 0x50604A50);
        p.setXfermode(null);
        vgrad(c, p, 0, sh * 0.55f, W, sh, 0x00000000, 0x704A2A2A);
        return bm;
    }

    private static void tower(Canvas c, Paint p, Random r, float x, float y, float bw, float bh, int row,
                              float u, float sh) {
        int base = jitter(row == 0 ? 0xFF222B42 : 0xFF182034, r, 4);
        p.setColor(base);
        c.drawRect(x, y, x + bw, sh, p);
        int kind = r.nextInt(7);
        if (kind == 0) {
            c.drawRect(x + bw * 0.22f, y - bh * 0.07f, x + bw * 0.78f, y + 1, p);
        } else if (kind == 1) {
            p.setStrokeWidth(1.6f * u);
            c.drawLine(x + bw * 0.5f, y, x + bw * 0.5f, y - 28f * u, p);
            p.setColor(0xFFE04030);
            c.drawCircle(x + bw * 0.5f, y - 28f * u, 1.8f * u, p);
        } else if (kind == 2) {
            c.drawRect(x + bw * 0.6f, y - 12f * u, x + bw * 0.82f, y, p);
        } else if (kind == 3 && row == 1) {
            // A little water tower.
            float tx = x + bw * (0.3f + r.nextFloat() * 0.4f);
            c.drawRect(tx - 6f * u, y - 18f * u, tx + 6f * u, y - 7f * u, p);
            c.drawRect(tx - 5f * u, y - 7f * u, tx - 4f * u, y, p);
            c.drawRect(tx + 4f * u, y - 7f * u, tx + 5f * u, y, p);
            c.drawRect(tx - 3f * u, y - 22f * u, tx + 3f * u, y - 18f * u, p);
        } else if (kind == 4 && bh > sh * 0.35f) {
            // A lit vertical sign down one side.
            int col = r.nextBoolean() ? 0xFF3AD0E0 : r.nextBoolean() ? 0xFFFF4A6A : 0xFFF2B040;
            float sx = x + (r.nextBoolean() ? 3f * u : bw - 7f * u);
            float st = y + bh * 0.12f;
            float sb2 = st + Math.min(bh * 0.4f, 60f * u);
            radial(c, p, sx + 2f * u, (st + sb2) / 2f, (sb2 - st) * 0.6f, alpha(col & 0xFFFFFF, 50), 0x00000000);
            p.setColor(alpha(col & 0xFFFFFF, 200));
            c.drawRect(sx, st, sx + 4f * u, sb2, p);
            p.setColor(base);
        }
        float gx = (row == 0 ? 6f : 8f) * u;
        float gy = (row == 0 ? 8f : 10f) * u;
        float ww = gx * 0.5f;
        float wh = gy * 0.45f;
        float lit = row == 0 ? 0.07f : 0.11f;
        for (float wy = y + gy; wy < sh - gy; wy += gy) {
            for (float wx = x + gx * 0.6f; wx < x + bw - gx * 0.6f; wx += gx) {
                if (r.nextFloat() < lit) {
                    p.setColor(r.nextInt(4) == 0 ? alpha(0x9FC4F0, 80 + r.nextInt(80))
                            : alpha(0xF0C47A, 90 + r.nextInt(110)));
                    c.drawRect(wx, wy, wx + ww, wy + wh, p);
                }
            }
        }
        p.setColor(alpha(0x7A3A22, row == 0 ? 26 : 40));
        c.drawRect(x, y, x + 2f * u, sh, p);
    }

    /**
     * Shop signs on the near blocks. They are not painted into the neighbours layer: each call's backdrop
     * letters them where no lamp post, crowd or net crew stands in front ("LAU|DRY" was a post through a
     * word), so they are absent while the camera pans and light up when it stops.
     */
    static final class Signs {
        static final int MAX = 40;
        final float[] left = new float[MAX];
        final float[] right = new float[MAX];
        final float[] base = new float[MAX];
        final String[] word = new String[MAX];
        final String[] shortWord = new String[MAX];
        final int[] colour = new int[MAX];
        int n;
    }

    private static final String[] SHOP_WORDS = {"DINER", "BAKERY", "BOOKS", "RAMEN", "DELI", "CAFE", "TAILOR",
            "PIZZA", "MARKET"};
    private static final String[] SHOP_SHORT = {"EAT", "BREAD", "BOOKS", "RAMEN", "DELI", "CAFE", "SEW", "PIZZA",
            "FOOD"};
    /** Lamp posts, as fractions of the street layer's width. */
    static final float[] LAMP_X = {0.13f, 0.985f};

    /** The near neighbours: dark low-rise blocks with detailed windows, fire escapes and roof tanks. */
    static Bitmap neighbours(int W, int nh, float u, Signs signs) {
        Bitmap bm = make(W, nh);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Random r = new Random(37);
        float x = -40f * u;
        while (x < W) {
            float bw = (150 + r.nextFloat() * 170) * u;
            float bh = nh * (0.42f + r.nextFloat() * 0.52f);
            long seed = r.nextLong();
            block(c, p, new Random(seed), x, nh - bh, bw, bh, u, nh, signs);
            if (x + bw > W) {
                block(c, p, new Random(seed), x - W, nh - bh, bw, bh, u, nh, null);
            }
            if (x < 0) {
                block(c, p, new Random(seed), x + W, nh - bh, bw, bh, u, nh, null);
            }
            x += bw + r.nextFloat() * 26f * u;
        }
        return bm;
    }

    private static void block(Canvas c, Paint p, Random r, float x, float y, float bw, float bh, float u, float nh,
                              Signs signs) {
        int[] tones = {0xFF1E171A, 0xFF161A23, 0xFF221917, 0xFF191C21, 0xFF1D1A22};
        int base = tones[r.nextInt(tones.length)];
        // Darker at the top, picking up the street's light low down.
        vgrad(c, p, x, y, x + bw, nh, shade(base, 0.8f), shade(base, 1.3f));
        p.setColor(0x0CFFFFFF);
        for (float cy = y + 9f * u; cy < nh; cy += 7f * u) {
            c.drawRect(x, cy, x + bw, cy + 0.8f * u, p);
        }
        // Cornice and parapet.
        p.setColor(shade(base, 1.6f));
        c.drawRect(x - 3f * u, y, x + bw + 3f * u, y + 5f * u, p);
        p.setColor(0x50000000);
        c.drawRect(x, y + 5f * u, x + bw, y + 9f * u, p);
        // Windows in one of three rhythms; whole flats (runs of one to three windows) lit together, most dark.
        int style = r.nextInt(3);
        float px = (style == 1 ? 50f : style == 2 ? 24f : 30f) * u;
        float py = (style == 2 ? 44f : 38f) * u;
        float ww = (style == 1 ? 15f : style == 2 ? 10f : 14f) * u;
        float wh = (style == 2 ? 27f : 19f) * u;
        boolean shop = bh > 120f * u && r.nextInt(5) < 3;
        float shopH = shop ? 46f * u : 0f;
        int cols = Math.max(1, (int) ((bw - 16f * u) / px));
        float x0 = x + (bw - cols * px) / 2f + (px - ww * (style == 1 ? 2f : 1f) - (style == 1 ? 4f * u : 0f)) / 2f;
        int run = 0;
        int st = 0;
        for (float wy = y + 22f * u; wy < nh - 30f * u - shopH; wy += py) {
            for (int k = 0; k < cols; k++) {
                for (int pair = 0; pair < (style == 1 ? 2 : 1); pair++) {
                    if (run == 0) {
                        run = 1 + r.nextInt(3);
                        float roll = r.nextFloat();
                        st = roll < 0.15f ? 1 : roll < 0.19f ? 2 : roll < 0.23f ? 3 : 0;
                    }
                    run--;
                    float wx = x0 + k * px + pair * (ww + 4f * u);
                    p.setColor(0xFF0A0D12);
                    c.drawRect(wx - 1.5f * u, wy - 1.5f * u, wx + ww + 1.5f * u, wy + wh + 1.5f * u, p);
                    if (st == 1) {
                        vgrad(c, p, wx, wy, wx + ww, wy + wh, 0xD8F2BC6A, 0xC8A8642C);
                    } else if (st == 2) {
                        vgrad(c, p, wx, wy, wx + ww, wy + wh, 0xA08AB4EA, 0x80507CC0);
                    } else if (st == 3) {
                        vgrad(c, p, wx, wy, wx + ww, wy + wh, 0xC0E8A858, 0xB0A06028);
                        p.setColor(0xFF2A2018);
                        c.drawRect(wx, wy, wx + ww, wy + wh * 0.55f, p);
                    } else {
                        vgrad(c, p, wx, wy, wx + ww, wy + wh, 0xFF1A2232, 0xFF10141C);
                    }
                    p.setColor(0x30000000);
                    c.drawRect(wx - 2f * u, wy + wh + 1.5f * u, wx + ww + 2f * u, wy + wh + 3.5f * u, p);
                }
            }
        }
        // A shop on the ground floor: lit window, striped awning, its sign.
        if (shop) {
            float sy = nh - shopH;
            p.setColor(0xFF0E1016);
            c.drawRect(x + 4f * u, sy, x + bw - 4f * u, nh, p);
            float gl = x + bw * 0.12f;
            float gr = x + bw * 0.88f;
            vgrad(c, p, gl, sy + 18f * u, gr, nh - 4f * u, 0xC0F0C880, 0x90B07838);
            p.setColor(0x80101418);
            for (float mx = gl + (gr - gl) / 3f; mx < gr - 2f; mx += (gr - gl) / 3f) {
                c.drawRect(mx - 1.5f * u, sy + 18f * u, mx + 1.5f * u, nh - 4f * u, p);
            }
            int aw = r.nextInt(3);
            int a1 = aw == 0 ? 0xFFB02A26 : aw == 1 ? 0xFF2A7A4A : 0xFF2A4A8A;
            for (float ax = gl - 6f * u; ax < gr + 6f * u; ax += 12f * u) {
                p.setColor(((int) ((ax - gl) / (12f * u)) & 1) == 0 ? a1 : 0xFFE6E0D0);
                c.drawRect(ax, sy + 8f * u, Math.min(gr + 6f * u, ax + 12f * u), sy + 18f * u, p);
            }
            int word = r.nextInt(SHOP_WORDS.length);
            int sc = r.nextBoolean() ? 0xFFFF6A8A : r.nextBoolean() ? 0xFF6AE6F0 : 0xFFFFC860;
            if (signs != null && signs.n < Signs.MAX) {
                int k = signs.n++;
                signs.left[k] = gl - 4f * u;
                signs.right[k] = gr + 4f * u;
                signs.base[k] = sy + 2f * u;
                signs.word[k] = SHOP_WORDS[word];
                signs.shortWord[k] = SHOP_SHORT[word];
                signs.colour[k] = sc;
            }
        }
        // A fire escape down one side of some.
        if (r.nextInt(3) == 0 && bw > 180f * u) {
            p.setColor(0xFF0A0C10);
            p.setStrokeWidth(2f * u);
            float ex = x + bw * 0.12f;
            float ew = bw * 0.22f;
            for (float ly = y + 50f * u; ly < nh - 40f * u - shopH; ly += py) {
                c.drawRect(ex, ly, ex + ew, ly + 2.5f * u, p);
                c.drawLine(ex + 4f * u, ly, ex + ew - 4f * u, ly + py, p);
            }
        }
        // On the roof: a timber water tower on legs, air-con boxes, or a billboard.
        int roof = r.nextInt(8);
        if (roof < 4 && y > 60f * u) {
            float tx = x + bw * (0.25f + r.nextFloat() * 0.5f);
            float tb = y - 14f * u;
            p.setColor(0xFF140F0D);
            c.drawRect(tx - 14f * u, tb, tx - 11f * u, y, p);
            c.drawRect(tx + 11f * u, tb, tx + 14f * u, y, p);
            c.drawRect(tx - 1.5f * u, tb, tx + 1.5f * u, y, p);
            p.setStrokeWidth(1.2f * u);
            c.drawLine(tx - 13f * u, y, tx + 13f * u, tb, p);
            c.drawLine(tx + 13f * u, y, tx - 13f * u, tb, p);
            vgrad(c, p, tx - 16f * u, tb - 30f * u, tx + 16f * u, tb, 0xFF2E221A, 0xFF1C1410);
            p.setColor(0xFF0E0A08);
            c.drawRect(tx - 17f * u, tb - 24f * u, tx + 17f * u, tb - 22f * u, p);
            c.drawRect(tx - 17f * u, tb - 9f * u, tx + 17f * u, tb - 7f * u, p);
            Path cone = new Path();
            cone.moveTo(tx - 19f * u, tb - 29f * u);
            cone.lineTo(tx, tb - 42f * u);
            cone.lineTo(tx + 19f * u, tb - 29f * u);
            cone.close();
            p.setColor(0xFF181210);
            c.drawPath(cone, p);
        } else if (roof < 6) {
            p.setColor(0xFF15181E);
            float ax = x + bw * (0.2f + r.nextFloat() * 0.5f);
            c.drawRect(ax, y - 14f * u, ax + 30f * u, y, p);
            c.drawRect(ax + 40f * u, y - 10f * u, ax + 60f * u, y, p);
        } else if (roof == 6 && bw > 160f * u && y > 64f * u) {
            float l = x + bw * 0.18f;
            float rr = x + bw * 0.82f;
            p.setColor(0xFF101216);
            c.drawRect(l + 10f * u, y - 16f * u, l + 13f * u, y, p);
            c.drawRect(rr - 13f * u, y - 16f * u, rr - 10f * u, y, p);
            vgrad(c, p, l, y - 58f * u, rr, y - 16f * u, 0xFF3A4A66, 0xFF26324A);
            radial(c, p, (l + rr) / 2f, y - 60f * u, (rr - l) * 0.4f, 0x50FFF0C8, 0x00FFF0C8);
        }
        // Warm edge on the fire side.
        p.setColor(0x305A2A18);
        c.drawRect(x + bw - 4f * u, y, x + bw, nh, p);
    }

    /**
     * The street, tileable across {@code W}: pavement and kerb from {@code groundY}, wet asphalt to the
     * bottom, and two lamp posts placed where no building, crew or jet ever stands at rest.
     */
    static Bitmap street(int W, int H, float groundY, float top, float u) {
        int sh = Math.round(H - top);
        float g = groundY - top;
        Bitmap bm = make(W, sh);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Random r = new Random(53);
        // Pavement.
        vgrad(c, p, 0, g, W, g + 26f * u, 0xFF1E222C, 0xFF2C3240);
        p.setColor(0xFF191C25);
        for (float x = 0; x < W; x += 64f * u) {
            c.drawRect(x, g, x + 2f * u, g + 25f * u, p);
        }
        p.setColor(0xFF4C5466);
        c.drawRect(0, g + 24f * u, W, g + 28f * u, p);
        p.setColor(0xFF12151C);
        c.drawRect(0, g + 28f * u, W, g + 33f * u, p);
        // Wet asphalt.
        float road = g + 33f * u;
        vgrad(c, p, 0, road, W, sh, 0xFF0A0D13, 0xFF141924);
        for (int i = 0; i < 18; i++) {
            float x = r.nextFloat() * W;
            float y = road + r.nextFloat() * (sh - road);
            float w = (80 + r.nextFloat() * 220) * u;
            float h = (3 + r.nextFloat() * 6) * u;
            p.setColor(alpha(0x9AB4D8, 12 + r.nextInt(14)));
            c.drawOval(new RectF(x - w / 2, y - h / 2, x + w / 2, y + h / 2), p);
        }
        // Puddles that hold the sky.
        for (int i = 0; i < 7; i++) {
            float x = r.nextFloat() * W;
            float y = road + (0.25f + r.nextFloat() * 0.7f) * (sh - road);
            float w = (60 + r.nextFloat() * 120) * u;
            float h = w * 0.16f;
            p.setColor(0xFFFFFFFF);
            p.setShader(new RadialGradient(x, y, w / 2, 0x40506A90, 0x00506A90, Shader.TileMode.CLAMP));
            c.save();
            c.scale(1f, h / w * 2f, x, y);
            c.drawCircle(x, y, w / 2, p);
            c.restore();
            p.setShader(null);
        }
        // Lane dashes, spaced to tile.
        int dashes = Math.max(1, Math.round(W / (150f * u)));
        float pitch = W / (float) dashes;
        float ly = road + (sh - road) * 0.46f;
        p.setColor(0x80D8D2B8);
        for (int i = 0; i < dashes; i++) {
            float x = i * pitch;
            c.drawRect(x, ly, x + 64f * u, ly + 5f * u, p);
        }
        // Kerbside drain and a manhole.
        p.setColor(0xFF07090D);
        c.drawRect(W * 0.62f, g + 26f * u, W * 0.62f + 30f * u, g + 31f * u, p);
        c.drawOval(new RectF(W * 0.18f, ly + 18f * u, W * 0.18f + 56f * u, ly + 30f * u), p);
        // Lamp posts: one behind the engine, one at the far right edge - never where the crew, the net or the jet go.
        lamp(c, p, W * LAMP_X[0], g, top, u, H);
        lamp(c, p, W * LAMP_X[1], g, top, u, H);
        lamp(c, p, W * LAMP_X[1] - W, g, top, u, H);
        // A hydrant at the kerb, under the crowd.
        float hx = W * 0.745f;
        float hy = g + 22f * u;
        p.setColor(0xFFB8261E);
        c.drawRect(hx - 7f * u, hy - 26f * u, hx + 7f * u, hy, p);
        c.drawRect(hx - 11f * u, hy - 18f * u, hx + 11f * u, hy - 12f * u, p);
        p.setColor(0xFFD84A3A);
        c.drawCircle(hx, hy - 27f * u, 8f * u, p);
        p.setColor(0x60FFFFFF);
        c.drawRect(hx - 5f * u, hy - 24f * u, hx - 3f * u, hy - 2f * u, p);
        return bm;
    }

    private static void lamp(Canvas c, Paint p, float x, float g, float top, float u, int H) {
        float head = g - H * 0.24f;
        // Pool of light on the pavement, and its streak in the wet road.
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(x + 30f * u, g + 14f * u, 120f * u, 0x40FFC880, 0x00FFC880,
                Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.25f, x + 30f * u, g + 14f * u);
        c.drawCircle(x + 30f * u, g + 14f * u, 120f * u, p);
        c.restore();
        p.setShader(new LinearGradient(0, g + 34f * u, 0, g + 150f * u, 0x34FFC880, 0x00FFC880,
                Shader.TileMode.CLAMP));
        c.drawRect(x + 22f * u, g + 34f * u, x + 40f * u, g + 150f * u, p);
        p.setShader(null);
        // Post, arm and head.
        p.setColor(0xFF1C2028);
        c.drawRect(x - 4f * u, head + 6f * u, x + 4f * u, g + 20f * u, p);
        c.drawRect(x - 8f * u, g + 8f * u, x + 8f * u, g + 20f * u, p);
        p.setColor(0x403A4458);
        c.drawRect(x - 3f * u, head + 6f * u, x - 1.5f * u, g + 18f * u, p);
        Paint s = paint();
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(4f * u);
        s.setColor(0xFF1C2028);
        Path arm = new Path();
        arm.moveTo(x, head + 10f * u);
        arm.quadTo(x, head - 4f * u, x + 30f * u, head - 2f * u);
        c.drawPath(arm, s);
        p.setColor(0xFF242A34);
        c.drawRect(x + 20f * u, head - 8f * u, x + 46f * u, head, p);
        radial(c, p, x + 33f * u, head + 2f * u, 46f * u, 0x80FFD29A, 0x00FFD29A);
        p.setColor(0xFFFFEAC4);
        c.drawRect(x + 23f * u, head, x + 43f * u, head + 3f * u, p);
    }

    /** Backdrop layers for camera position {@code camX}: sky, then the parallax skyline and neighbours. */
    static void drawSkyLayers(Canvas c, Paint bp, RectF dst, int W, int H, float groundY, Bitmap sky,
                              Bitmap skyline, Bitmap neigh, double camX) {
        dst.set(0, 0, W, H);
        c.drawBitmap(sky, null, dst, bp);
        float off = (float) ((camX * 0.12) % W);
        float sy = groundY - skyline.getHeight();
        c.drawBitmap(skyline, -off, sy, bp);
        c.drawBitmap(skyline, W - off, sy, bp);
        off = (float) ((camX * 0.45) % W);
        float ny = groundY - neigh.getHeight();
        c.drawBitmap(neigh, -off, ny, bp);
        c.drawBitmap(neigh, W - off, ny, bp);
    }

    static void drawStreetLayer(Canvas c, Paint bp, int W, Bitmap street, float top, double camX) {
        float off = (float) (camX % W);
        c.drawBitmap(street, -off, top, bp);
        c.drawBitmap(street, W - off, top, bp);
    }

    /**
     * One full-screen bitmap of everything that does not move while a building burns, with the shop signs
     * lettered where nothing stands in front of them. {@code keepOut} holds screen x ranges (left, right
     * pairs) where something tall stands at the kerb - the crowd, the net crew; the lamp posts are added
     * here from {@link #LAMP_X}.
     */
    static Bitmap backdrop(int W, int H, float groundY, Bitmap sky, Bitmap skyline, Bitmap neigh, Bitmap street,
                           float streetTop, double camX, Signs signs, float[] keepOut, float u) {
        Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG);
        drawSkyLayers(c, bp, new RectF(), W, H, groundY, sky, skyline, neigh, camX);
        if (signs != null) {
            float streetOff = (float) (camX % W);
            float[] out = new float[keepOut.length + LAMP_X.length * 6];
            System.arraycopy(keepOut, 0, out, 0, keepOut.length);
            int o = keepOut.length;
            for (float lx : LAMP_X) {
                for (int k = -1; k <= 1; k++) {
                    float x = lx * W - streetOff + k * W;
                    out[o++] = x - 10f * u;
                    out[o++] = x + 10f * u;
                }
            }
            letterSigns(c, signs, (float) ((camX * 0.45) % W), groundY - neigh.getHeight(), W, out, u);
        }
        drawStreetLayer(c, bp, W, street, streetTop, camX);
        return bm;
    }

    /** Each shop's name at the first spot along its front, centre outward, that no keep-out range covers. */
    private static void letterSigns(Canvas c, Signs signs, float off, float top, int W, float[] out, float u) {
        Paint t = paint();
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(11f * u);
        t.setLetterSpacing(0.14f);
        Paint glow = new Paint(t);
        glow.setMaskFilter(new BlurMaskFilter(4f * u, BlurMaskFilter.Blur.NORMAL));
        for (int i = 0; i < signs.n; i++) {
            for (int k = -1; k <= 1; k++) {
                float l = signs.left[i] - off + k * W;
                float r = signs.right[i] - off + k * W;
                if (r < 0 || l > W) {
                    continue;
                }
                String word = signs.word[i];
                float x = signPlace(t, word, l, r, out, u);
                if (Float.isNaN(x)) {
                    word = signs.shortWord[i];
                    x = signPlace(t, word, l, r, out, u);
                }
                if (Float.isNaN(x)) {
                    continue;   // the board stays dark rather than a word with a post through it
                }
                float y = top + signs.base[i];
                glow.setColor(alpha(signs.colour[i] & 0xFFFFFF, 170));
                c.drawText(word, x, y, glow);
                t.setColor(signs.colour[i]);
                c.drawText(word, x, y, t);
            }
        }
    }

    private static float signPlace(Paint t, String word, float l, float r, float[] out, float u) {
        float half = t.measureText(word) / 2f + 3f * u;
        float mid = (l + r) / 2f;
        float span = (r - l) / 2f - half;
        if (span < 0f) {
            return Float.NaN;
        }
        float step = 3f * u;
        for (float d = 0f; d <= span; d += step) {
            for (int sgn = 0; sgn < 2; sgn++) {
                float x = sgn == 0 ? mid + d : mid - d;
                boolean clear = true;
                for (int k = 0; k + 1 < out.length; k += 2) {
                    if (x + half > out[k] && x - half < out[k + 1]) {
                        clear = false;
                        break;
                    }
                }
                if (clear) {
                    return x;
                }
            }
        }
        return Float.NaN;
    }

    /* ================================================================ the burning building ===== */

    static Bitmap facade(Building b, float u, float density) {
        Spec s = b.spec;
        int W = b.bw;
        int H = b.fh;
        Bitmap bm = make(W, H);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Random r = new Random(s.name.hashCode());
        float top = b.roofY - b.parapet;

        roofExtras(c, p, b, u, top, false);

        // The wall.
        c.save();
        c.clipRect(0, top, W, H);
        wall(c, p, b, u, r, top);
        c.restore();

        // Floor ledges between storeys (masonry).
        if (s.style == BRICK || s.style == STONE) {
            for (int f = 1; f < b.floors; f++) {
                float y = H - f * b.floorH;
                p.setColor(shade(s.trim, 0.62f));
                c.drawRect(0, y - 3f * u, W, y + 3f * u, p);
                p.setColor(0x50000000);
                c.drawRect(0, y + 3f * u, W, y + 8f * u, p);
            }
        }
        // Plinth.
        p.setColor(shade(s.wall, 0.45f));
        c.drawRect(0, H - 10f * u, W, H, p);

        // Windows. Concrete and glass choose which rooms have their lights on here and light them after
        // the night shading, so a lit office reads as lit rather than as a dim brown pane.
        int[] lit = new int[b.wx.length];
        if (s.style == GLASS) {
            litFloors(b, lit, new Random(s.name.hashCode() * 31L + 7));
        }
        for (int i = 0; i < b.wx.length; i++) {
            window(c, p, b, u, r, b.wx[i], b.wy[i], i / b.cols, lit, i);
        }

        // Parapet and cornice.
        int par = s.style == GLASS ? shade(s.wall, 0.75f) : shade(s.trim, s.style == CONCRETE ? 0.55f : 0.48f);
        p.setColor(par);
        c.drawRect(0, top, W, b.roofY, p);
        p.setColor(shade(s.trim, 0.8f));
        c.drawRect(-2f * u, top, W + 2f * u, top + 4f * u, p);
        p.setColor(shade(s.trim, 0.66f));
        c.drawRect(-3f * u, b.roofY - 5f * u, W + 3f * u, b.roofY + 1f * u, p);
        p.setColor(0x60000000);
        c.drawRect(0, b.roofY + 1f * u, W, b.roofY + 6f * u, p);
        if (b.parapet >= 20f * u && s.style != GLASS) {
            Paint t = paint();
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextAlign(Paint.Align.CENTER);
            t.setTextSize(b.parapet * 0.58f);
            t.setColor(alpha(s.trim, 210));
            t.setLetterSpacing(0.12f);
            c.drawText(s.name, W / 2f, b.roofY - b.parapet * 0.26f, t);
        }

        // Night: the face darker toward the top and at its edges, and the roof clutter darker still so it
        // reads as a silhouette. SRC_ATOP: only what has been drawn is shaded - the sky above the roof
        // stays transparent (it was a dark box). Firelight is added at draw time. Glass is shaded least
        // (it holds the sky - shaded like brick it was a black slab) and concrete less than masonry
        // (shaded like brick its wall sank to the colour of its window frames and the windows vanished).
        int[] wallShade = s.style == GLASS ? new int[] {0x38000000, 0x22000000, 0x10000000}
                : s.style == CONCRETE ? new int[] {0x84000000, 0x5C000000, 0x30000000}
                : new int[] {0xA0000000, 0x70000000, 0x3C000000};
        int edge = s.style == GLASS ? 0x58000000 : s.style == CONCRETE ? 0x60000000 : 0x70000000;
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, top, 0xC8000000, 0xA0000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, top, p);
        p.setShader(new LinearGradient(0, top, 0, H, wallShade, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, top, W, H, p);
        p.setShader(new LinearGradient(0, 0, 34f * u, 0, edge, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0, top, 34f * u, H, p);
        p.setShader(new LinearGradient(W, 0, W - 34f * u, 0, edge, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(W - 34f * u, top, W, H, p);
        p.setShader(null);
        p.setXfermode(null);

        if (s.style == GLASS) {
            glassSheen(c, p, b, u, top);
        }
        // Rooms with their lights on, then the crown - after the shading, so they glow.
        for (int i = 0; i < b.wx.length; i++) {
            if (lit[i] != 0) {
                litRoom(c, p, b, u, new Random(s.name.hashCode() + 131L * i), b.wx[i], b.wy[i], lit[i]);
            }
        }
        if (s.style == GLASS) {
            glassCrown(c, p, b, u, top);
        }

        // Lit signs and lamps go on after the night shading.
        roofExtras(c, p, b, u, top, true);
        return bm;
    }

    /* Lit rooms: 1 warm office or flat, 2 cool fluorescent office, 3 warm behind a half-drawn blind, 4 a TV. */
    private static final int ROOM_WARM = 1;
    private static final int ROOM_COOL = 2;
    private static final int ROOM_BLIND = 3;
    private static final int ROOM_TV = 4;

    /**
     * A glass tower at night is mostly dark offices with a few whole floors still lit - a warm one, a
     * cool fluorescent one - and the odd late worker. That banding is what says "office tower".
     */
    private static void litFloors(Building b, int[] lit, Random r) {
        int floors = b.floors;
        int warm = 1 + r.nextInt(Math.max(1, floors - 2));
        int cool = 1 + r.nextInt(Math.max(1, floors - 2));
        if (cool == warm) {
            cool = (warm + floors / 2) % floors;
        }
        int half = r.nextInt(floors);
        for (int f = 0; f < floors; f++) {
            for (int c = 0; c < b.cols; c++) {
                int i = f * b.cols + c;
                float roll = r.nextFloat();
                if (f == warm) {
                    lit[i] = roll < 0.85f ? ROOM_WARM : 0;
                } else if (f == cool) {
                    lit[i] = roll < 0.9f ? ROOM_COOL : 0;
                } else if (f == half) {
                    lit[i] = roll < 0.5f ? (r.nextBoolean() ? ROOM_WARM : ROOM_COOL) : 0;
                } else {
                    lit[i] = roll < 0.06f ? ROOM_WARM : roll < 0.09f ? ROOM_COOL : 0;
                }
            }
        }
    }

    /** The night sky and the moon caught in a curtain wall: two diagonal sheens and a soft bright patch. */
    private static void glassSheen(Canvas c, Paint p, Building b, float u, float top) {
        int W = b.bw;
        int H = b.fh;
        float bh = H - top;
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        // The moon is up and to the right of every building: its glow sits high on the right of the glass.
        radial(c, p, W * 0.80f, top + bh * 0.16f, Math.max(W * 0.55f, bh * 0.32f), 0x4CD8E8FF, 0x00D8E8FF);
        // Two bands falling from upper right to lower left: a broad soft one and a narrow crisp one.
        Path band = new Path();
        float run = bh * 0.55f;
        float[][] bands = {{0.70f, 0.20f, 16f}, {0.98f, 0.06f, 4f}, {0.30f, 0.10f, 10f}};
        int[] bandColour = {0x2CE0F0FF, 0x30E8F6FF, 0x1CE0F0FF};
        for (int k = 0; k < bands.length; k++) {
            float[] bd = bands[k];
            float x0 = W * bd[0];
            float wid = W * bd[1];
            band.reset();
            band.moveTo(x0, top);
            band.lineTo(x0 + wid, top);
            band.lineTo(x0 + wid - run * 1.25f, H);
            band.lineTo(x0 - run * 1.25f, H);
            band.close();
            p.setColor(bandColour[k]);
            p.setMaskFilter(new BlurMaskFilter(bd[2] * u, BlurMaskFilter.Blur.NORMAL));
            c.drawPath(band, p);
        }
        p.setMaskFilter(null);
        // The street's light warming the lowest floors.
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, H - b.floorH * 1.6f, 0, H, 0x00FFB070, 0x30FFB070, Shader.TileMode.CLAMP));
        c.drawRect(0, H - b.floorH * 1.6f, W, H, p);
        p.setShader(null);
        p.setXfermode(null);
    }

    /** A glass tower's lit crown: uplit parapet, a line of lights along its top. */
    private static void glassCrown(Canvas c, Paint p, Building b, float u, float top) {
        int W = b.bw;
        vgrad(c, p, 0, top, W, b.roofY, 0x10BFEFFF, 0x90BFEFFF);
        p.setColor(0xFFE2F6FF);
        c.drawRect(-1f * u, top, W + 1f * u, top + 1.6f * u, p);
        for (float x = 6f * u; x < W - 4f * u; x += 14f * u) {
            radial(c, p, x, b.roofY - 2f * u, 6f * u, 0xA0CFF4FF, 0x00CFF4FF);
        }
        // Light spilling down the top floor's mullions from the crown.
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, b.roofY, 0, b.roofY + b.floorH * 0.9f, 0x40BFEFFF, 0x00BFEFFF,
                Shader.TileMode.CLAMP));
        for (int k = 0; k <= b.cols; k++) {
            float x = b.side + k * b.pitch;
            c.drawRect(x - 2f * u, b.roofY, x + 2f * u, b.roofY + b.floorH * 0.9f, p);
        }
        p.setShader(null);
    }

    /** A room with its lights on, drawn over its (shaded) pane. */
    private static void litRoom(Canvas c, Paint p, Building b, float u, Random r, float x, float y, int kind) {
        Spec s = b.spec;
        float w = b.ww;
        float h = b.wh;
        if (kind == ROOM_TV) {
            vgrad(c, p, x, y, x + w, y + h, 0xC85A8AD8, 0xA8304A90);
        } else {
            boolean cool = kind == ROOM_COOL;
            // Office light is cream or cool white, never orange: a lit room must not read as a fire.
            vgrad(c, p, x, y, x + w, y + h, cool ? 0xF0E2F6FF : 0xF0FFF2CC, cool ? 0xE496C8E0 : 0xE8E2C88C);
            // Ceiling lights.
            p.setColor(cool ? 0xFFFFFFFF : 0xFFFFF4D6);
            c.drawRect(x + w * 0.08f, y + 1.5f * u, x + w * 0.92f, y + 3.2f * u, p);
            // Desks, a cabinet, someone working late.
            p.setColor(cool ? 0xC0283444 : 0xC03A2618);
            int n = 1 + r.nextInt(3);
            for (int k = 0; k < n; k++) {
                float dx = x + w * (0.08f + r.nextFloat() * 0.62f);
                float dw = w * (0.14f + r.nextFloat() * 0.16f);
                float dh = h * (0.18f + r.nextFloat() * 0.22f);
                c.drawRect(dx, y + h - dh, dx + dw, y + h, p);
            }
            if (r.nextInt(3) == 0) {
                float px = x + w * (0.2f + r.nextFloat() * 0.6f);
                c.drawCircle(px, y + h * 0.52f, Math.max(1.5f, h * 0.09f), p);
                c.drawRect(px - h * 0.09f, y + h * 0.6f, px + h * 0.09f, y + h, p);
            }
            if (kind == ROOM_BLIND) {
                p.setColor(0xF0C8B088);
                c.drawRect(x, y, x + w, y + h * 0.5f, p);
                p.setColor(0x50000000);
                for (float sy = y + 3f * u; sy < y + h * 0.5f; sy += 3.5f * u) {
                    c.drawRect(x, sy, x + w, sy + 0.8f * u, p);
                }
            }
        }
        // The frame in front of the light.
        if (s.style == GLASS) {
            p.setColor(alpha(s.trim, 230));
            float m = 1.6f * u;
            c.drawRect(x + w / 2f - m / 2f, y, x + w / 2f + m / 2f, y + h, p);
        } else {
            p.setColor(0xFF2A323C);
            float bar = 2.4f * u;
            for (int k = 1; k < 3; k++) {
                float bx = x + w * k / 3f;
                c.drawRect(bx - bar / 2, y, bx + bar / 2, y + h, p);
            }
        }
        // A sliver of the glass in front of it.
        Path sl = new Path();
        sl.moveTo(x + w * 0.62f, y);
        sl.lineTo(x + w * 0.74f, y);
        sl.lineTo(x + w * 0.48f, y + h);
        sl.lineTo(x + w * 0.36f, y + h);
        sl.close();
        p.setColor(0x1CFFFFFF);
        c.drawPath(sl, p);
    }

    private static void wall(Canvas c, Paint p, Building b, float u, Random r, float top) {
        Spec s = b.spec;
        int W = b.bw;
        int H = b.fh;
        switch (s.style) {
            case BRICK: {
                p.setColor(shade(s.wall, 0.55f));
                c.drawRect(0, top, W, H, p);
                float bh = 9f * u;
                float bwid = 22f * u;
                float mg = 0.9f * u;
                int row = 0;
                for (float y = top; y < H; y += bh, row++) {
                    float off = (row % 2) * bwid / 2f;
                    for (float x = -off; x < W; x += bwid) {
                        int col = jitter(s.wall, r, 12);
                        if (r.nextInt(11) == 0) {
                            col = shade(col, 0.78f);
                        }
                        p.setColor(col);
                        c.drawRect(x + mg, y + mg, x + bwid - mg, y + bh - mg, p);
                    }
                }
                break;
            }
            case STONE: {
                p.setColor(shade(s.wall, 0.6f));
                c.drawRect(0, top, W, H, p);
                float bh = 21f * u;
                float bwid = 48f * u;
                int row = 0;
                for (float y = top; y < H; y += bh, row++) {
                    float off = (row % 2) * bwid / 2f;
                    for (float x = -off; x < W; x += bwid) {
                        p.setColor(jitter(s.wall, r, 7));
                        c.drawRect(x + 1.2f * u, y + 1.2f * u, x + bwid - 1.2f * u, y + bh - 1.2f * u, p);
                        p.setColor(0x18FFFFFF);
                        c.drawRect(x + 1.2f * u, y + 1.2f * u, x + bwid - 1.2f * u, y + 3f * u, p);
                    }
                }
                break;
            }
            case CONCRETE: {
                p.setColor(s.wall);
                c.drawRect(0, top, W, H, p);
                // A smooth precast band across every floor between the window rows, its top edge catching
                // the light: the horizontal rhythm that says "office block" from across the street.
                for (int f = 0; f < b.floors; f++) {
                    float wy = H - (f + 1) * b.floorH + (b.floorH - b.wh) * 0.42f;
                    float y0 = wy + b.wh + 7f * u;
                    float y1 = Math.min(H - 10f * u, wy + b.floorH - 6f * u);
                    if (y1 - y0 < 3f * u) {
                        continue;
                    }
                    vgrad(c, p, 0, y0, W, y1, shade(s.wall, 1.26f), shade(s.wall, 1.10f));
                    p.setColor(0x30FFFFFF);
                    c.drawRect(0, y0, W, y0 + 1.4f * u, p);
                    p.setColor(0x40000000);
                    c.drawRect(0, y1, W, y1 + 2.5f * u, p);
                }
                // Pilasters between the bays.
                for (int k = 0; k <= b.cols; k++) {
                    float x = b.side + k * b.pitch;
                    p.setColor(shade(s.wall, 1.18f));
                    c.drawRect(x - 5f * u, top, x + 5f * u, H, p);
                    p.setColor(0x30000000);
                    c.drawRect(x + 5f * u, top, x + 8f * u, H, p);
                }
                // Rain stains.
                for (int k = 0; k < 26; k++) {
                    float x = r.nextFloat() * W;
                    float y = top + r.nextFloat() * (H - top);
                    p.setColor(alpha(0x000000, 18 + r.nextInt(20)));
                    c.drawRect(x, y, x + (2 + r.nextFloat() * 5) * u, y + (30 + r.nextFloat() * 90) * u, p);
                }
                break;
            }
            default: {
                // A curtain wall: glass from edge to edge, holding the sky's blue high up and deepening to
                // teal toward the street. (Drawn near-black it read as a slab, not a skyscraper.)
                p.setColor(0xFFFFFFFF);
                p.setShader(new LinearGradient(0, top, 0, H,
                        new int[] {shade(s.wall, 1.45f), s.wall, shade(s.wall, 0.74f), shade(s.wall, 0.86f)},
                        new float[] {0f, 0.42f, 0.88f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(0, top, W, H, p);
                p.setShader(null);
                // The corners turn away from us: the return faces darker.
                p.setColor(0x38000000);
                c.drawRect(0, top, b.side * 0.55f, H, p);
                c.drawRect(W - b.side * 0.55f, top, W, H, p);
                // Spandrels: an opaque band at every slab, its edges catching the light.
                for (int f = 0; f < b.floors; f++) {
                    float wy = H - (f + 1) * b.floorH + (b.floorH - b.wh) * 0.42f;
                    float y0 = wy + b.wh + 1.6f * u;
                    float y1 = Math.min(H - 10f * u, wy + b.floorH - 1.6f * u);
                    if (y1 - y0 > 2f * u) {
                        spandrel(c, p, s, u, W, y0, y1);
                    }
                }
                float wyTop = H - b.floors * b.floorH + (b.floorH - b.wh) * 0.42f;
                spandrel(c, p, s, u, W, top, wyTop - 1.6f * u);
                // Mullions run the full height: one at every bay line and one up the middle of each bay.
                p.setColor(alpha(s.trim, 150));
                for (int k = 0; k <= b.cols * 2; k++) {
                    float x = b.side + k * b.pitch / 2f;
                    float m = (k % 2 == 0 ? 2.4f : 1.4f) * u;
                    c.drawRect(x - m / 2f, top, x + m / 2f, H, p);
                }
                p.setColor(alpha(s.trim, 70));
                for (float x = b.side * 0.5f; x < W; x += W - b.side) {
                    c.drawRect(x - 0.7f * u, top, x + 0.7f * u, H, p);
                }
                break;
            }
        }
    }

    /** A slab band on a curtain wall: dark spandrel glass, a lit edge above, a shadow line below. */
    private static void spandrel(Canvas c, Paint p, Spec s, float u, int W, float y0, float y1) {
        vgrad(c, p, 0, y0, W, y1, shade(s.wall, 0.46f), shade(s.wall, 0.36f));
        p.setColor(alpha(s.trim, 120));
        c.drawRect(0, y0, W, y0 + 1.2f * u, p);
        p.setColor(0x50000000);
        c.drawRect(0, y1 - 1.2f * u, W, y1, p);
    }

    private static void window(Canvas c, Paint p, Building b, float u, Random r, float x, float y, int floor,
                               int[] lit, int idx) {
        Spec s = b.spec;
        float w = b.ww;
        float h = b.wh;
        if (s.style == GLASS) {
            glassPane(c, p, b, u, r, x, y);
            return;
        }
        if (s.style == CONCRETE) {
            concreteWindow(c, p, b, u, r, x, y, lit, idx);
            return;
        }
        switch (s.style) {
            case BRICK:
                // Soldier-course lintel, cream frame, stone sill.
                p.setColor(shade(s.wall, 0.62f));
                c.drawRect(x - 5f * u, y - 9f * u, x + w + 5f * u, y - 2f * u, p);
                p.setColor(s.trim);
                c.drawRect(x - 3f * u, y - 3f * u, x + w + 3f * u, y + h + 3f * u, p);
                c.drawRect(x - 7f * u, y + h + 2f * u, x + w + 7f * u, y + h + 8f * u, p);
                p.setColor(0x40000000);
                c.drawRect(x - 7f * u, y + h + 8f * u, x + w + 7f * u, y + h + 11f * u, p);
                break;
            case STONE:
                p.setColor(s.trim);
                c.drawRect(x - 5f * u, y - 5f * u, x + w + 5f * u, y + h + 4f * u, p);
                p.setColor(shade(s.trim, 0.85f));
                c.drawRect(x - 9f * u, y - 11f * u, x + w + 9f * u, y - 5f * u, p);
                break;
            default:
                break;
        }
        // The glass: dark, a little sky in the top, and life behind some of it.
        vgrad(c, p, x, y, x + w, y + h, 0xFF1E2E48, 0xFF090F1A);
        float roll = r.nextFloat();
        if (roll < 0.14f) {
            vgrad(c, p, x, y + h * 0.2f, x + w, y + h, 0x60C89050, 0x9086582A);
        } else if (roll < 0.22f) {
            p.setColor(0x405A8AD8);
            c.drawRect(x, y, x + w, y + h, p);
        }
        if (r.nextInt(3) == 0) {
            int[] cur = {0xC0702A2A, 0xC02A5A42, 0xC06A5A2A, 0xC04A3A6A};
            p.setColor(cur[r.nextInt(cur.length)]);
            c.drawRect(x, y, x + w * 0.22f, y + h, p);
            c.drawRect(x + w * 0.78f, y, x + w, y + h, p);
        }
        // A sliver of reflected light.
        Path sl = new Path();
        sl.moveTo(x + w * 0.58f, y);
        sl.lineTo(x + w * 0.74f, y);
        sl.lineTo(x + w * 0.40f, y + h);
        sl.lineTo(x + w * 0.24f, y + h);
        sl.close();
        p.setColor(0x16FFFFFF);
        c.drawPath(sl, p);
        // Glazing bars.
        p.setColor(s.trim);
        float bar = 2.4f * u;
        c.drawRect(x + w / 2 - bar / 2, y, x + w / 2 + bar / 2, y + h, p);
        c.drawRect(x, y + h * 0.42f - bar / 2, x + w, y + h * 0.42f + bar / 2, p);
        // Hotel balconies on alternate floors.
        if (s.style == STONE && floor >= 1 && floor % 2 == 1) {
            p.setColor(0xFF1A1614);
            c.drawRect(x - 8f * u, y + h + 2f * u, x + w + 8f * u, y + h + 5f * u, p);
            c.drawRect(x - 8f * u, y + h - 12f * u, x + w + 8f * u, y + h - 10f * u, p);
            for (float bx = x - 6f * u; bx <= x + w + 6f * u; bx += 6f * u) {
                c.drawRect(bx, y + h - 11f * u, bx + 1.5f * u, y + h + 3f * u, p);
            }
        }
    }

    /**
     * One pane of curtain wall: the sky's blue at its head deepening down the pane, each pane a little
     * different (they never sit quite flat), framed by bright transoms.
     */
    private static void glassPane(Canvas c, Paint p, Building b, float u, Random r, float x, float y) {
        Spec s = b.spec;
        float w = b.ww;
        float h = b.wh;
        float k = Math.max(0f, Math.min(1f, y / b.fh));
        float j = 0.9f + r.nextFloat() * 0.2f;
        vgrad(c, p, x, y, x + w, y + h, shade(s.wall, (1.42f - 0.52f * k) * j), shade(s.wall, (0.98f - 0.30f * k) * j));
        // A pane or two dark behind the glass: blinds down.
        if (r.nextInt(7) == 0) {
            p.setColor(0x50101820);
            c.drawRect(x, y, x + w, y + h * (0.4f + r.nextFloat() * 0.5f), p);
        }
        p.setColor(alpha(s.trim, 200));
        c.drawRect(x - 1f * u, y - 1.4f * u, x + w + 1f * u, y, p);
        c.drawRect(x - 1f * u, y + h, x + w + 1f * u, y + h + 1.4f * u, p);
        p.setColor(alpha(s.trim, 170));
        c.drawRect(x + w / 2f - 0.7f * u, y, x + w / 2f + 0.7f * u, y + h, p);
    }

    /** A concrete block's window: a deep reveal in shadow, an aluminium frame, dark glass that holds the sky. */
    private static void concreteWindow(Canvas c, Paint p, Building b, float u, Random r, float x, float y,
                                       int[] lit, int idx) {
        Spec s = b.spec;
        float w = b.ww;
        float h = b.wh;
        p.setColor(0xFF06080B);
        c.drawRect(x - 4.5f * u, y - 4.5f * u, x + w + 4.5f * u, y + h + 3f * u, p);
        p.setColor(shade(s.trim, 0.82f));
        c.drawRect(x - 1.8f * u, y - 1.8f * u, x + w + 1.8f * u, y + h + 1.8f * u, p);
        vgrad(c, p, x, y, x + w, y + h, 0xFF26384E, 0xFF0A1018);
        Path sl = new Path();
        sl.moveTo(x + w * 0.56f, y);
        sl.lineTo(x + w * 0.72f, y);
        sl.lineTo(x + w * 0.42f, y + h);
        sl.lineTo(x + w * 0.26f, y + h);
        sl.close();
        p.setColor(0x22FFFFFF);
        c.drawPath(sl, p);
        p.setColor(0xFF2A323C);
        float bar = 2.4f * u;
        for (int k = 1; k < 3; k++) {
            float bx = x + w * k / 3f;
            c.drawRect(bx - bar / 2, y, bx + bar / 2, y + h, p);
        }
        // The sill.
        p.setColor(shade(s.trim, 0.9f));
        c.drawRect(x - 6f * u, y + h + 3f * u, x + w + 6f * u, y + h + 6f * u, p);
        float roll = r.nextFloat();
        lit[idx] = roll < 0.12f ? ROOM_WARM : roll < 0.20f ? ROOM_COOL : roll < 0.24f ? ROOM_BLIND
                : roll < 0.27f ? ROOM_TV : 0;
    }

    private static void roofExtras(Canvas c, Paint p, Building b, float u, float top, boolean lit) {
        Spec s = b.spec;
        int W = b.bw;
        float ex = b.extra;
        if (ex < 24f * u) {
            return;
        }
        clutter(c, p, b, u, top, lit);
        switch (s.roof) {
            case ROOF_TANK: {
                if (lit) {
                    return;
                }
                float tx = W * 0.70f;
                float k = Math.min(1f, ex / (100f * u));
                float tb = top - 40f * u * k;
                p.setColor(0xFF1A1512);
                c.drawRect(tx - 22f * u, tb, tx - 18f * u, top, p);
                c.drawRect(tx + 18f * u, tb, tx + 22f * u, top, p);
                c.drawRect(tx - 2f * u, tb, tx + 2f * u, top, p);
                c.drawRect(tx - 24f * u, tb + (top - tb) * 0.45f, tx + 24f * u, tb + (top - tb) * 0.45f + 2f * u, p);
                float bt = tb - 46f * u * k;
                vgrad(c, p, tx - 25f * u, bt, tx + 25f * u, tb, 0xFF4A3424, 0xFF2C1E16);
                p.setColor(0xFF20160F);
                for (float sx = tx - 22f * u; sx < tx + 24f * u; sx += 7f * u) {
                    c.drawRect(sx, bt, sx + 1.2f * u, tb, p);
                }
                p.setColor(0xFF2A2C30);
                c.drawRect(tx - 26f * u, bt + 8f * u, tx + 26f * u, bt + 11f * u, p);
                c.drawRect(tx - 26f * u, tb - 11f * u, tx + 26f * u, tb - 8f * u, p);
                Path cone = new Path();
                cone.moveTo(tx - 29f * u, bt + 1f * u);
                cone.lineTo(tx, bt - 16f * u * k);
                cone.lineTo(tx + 29f * u, bt + 1f * u);
                cone.close();
                p.setColor(0xFF221A16);
                c.drawPath(cone, p);
                // A stair bulkhead.
                p.setColor(shade(s.wall, 0.5f));
                c.drawRect(W * 0.16f, top - 24f * u * k, W * 0.30f, top, p);
                break;
            }
            case ROOF_SIGN: {
                float st = top - ex * 0.94f;
                float sb = top - ex * 0.30f;
                float l = W * 0.17f;
                float r = W * 0.83f;
                if (!lit) {
                    // Lattice legs, a frame, and a dark red board.
                    p.setColor(0xFF141210);
                    for (float lx = l + 10f * u; lx < r; lx += (r - l - 20f * u) / 3f) {
                        c.drawRect(lx - 2f * u, sb, lx + 2f * u, top, p);
                    }
                    p.setStrokeWidth(1.4f * u);
                    for (float lx = l + 10f * u; lx + 2f < r - 10f * u; lx += (r - l - 20f * u) / 3f) {
                        float nx = lx + (r - l - 20f * u) / 3f;
                        c.drawLine(lx, sb, nx, top, p);
                        c.drawLine(nx, sb, lx, top, p);
                    }
                    p.setColor(0xFF2A2420);
                    c.drawRect(l - 3f * u, st - 3f * u, r + 3f * u, sb + 3f * u, p);
                    vgrad(c, p, l, st, r, sb, 0xFF3A1614, 0xFF22100E);
                    return;
                }
                // A frame of bulbs.
                for (float bx2 = l + 4f * u; bx2 <= r - 3f * u; bx2 += 11f * u) {
                    radial(c, p, bx2, st + 1f * u, 4.5f * u, 0xC0FFD890, 0x00FFD890);
                    radial(c, p, bx2, sb - 1f * u, 4.5f * u, 0xC0FFD890, 0x00FFD890);
                    p.setColor(0xFFFFF0C8);
                    c.drawCircle(bx2, st + 1f * u, 1.5f * u, p);
                    c.drawCircle(bx2, sb - 1f * u, 1.5f * u, p);
                }
                float ts = (sb - st) * 0.78f;
                Paint t = paint();
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setTextAlign(Paint.Align.CENTER);
                t.setTextSize(ts);
                t.setLetterSpacing(0.25f);
                float ty = sb - (sb - st - ts * 0.72f) / 2f;
                t.setColor(0xC0FF9A30);
                t.setMaskFilter(new BlurMaskFilter(ts * 0.22f, BlurMaskFilter.Blur.NORMAL));
                c.drawText("HOTEL", W / 2f, ty, t);
                t.setMaskFilter(null);
                t.setColor(0xFFFFE2A8);
                c.drawText("HOTEL", W / 2f, ty, t);
                break;
            }
            case ROOF_PLANT: {
                if (lit) {
                    float mx = W * 0.78f;
                    radial(c, p, mx, top - ex * 0.92f, 10f * u, 0xC0FF3020, 0x00FF3020);
                    p.setColor(0xFFFF5040);
                    c.drawCircle(mx, top - ex * 0.92f, 2.4f * u, p);
                    return;
                }
                p.setColor(0xFF2E343C);
                c.drawRect(W * 0.12f, top - 30f * u, W * 0.42f, top, p);
                c.drawRect(W * 0.48f, top - 20f * u, W * 0.62f, top, p);
                p.setColor(0xFF1C2026);
                for (float gx = W * 0.14f; gx < W * 0.40f; gx += 7f * u) {
                    c.drawRect(gx, top - 26f * u, gx + 2f * u, top - 6f * u, p);
                }
                float mx = W * 0.78f;
                p.setColor(0xFF20242A);
                c.drawRect(mx - 1.6f * u, top - ex * 0.92f, mx + 1.6f * u, top, p);
                c.drawRect(mx - 12f * u, top - ex * 0.65f, mx + 12f * u, top - ex * 0.65f + 2f * u, p);
                c.drawRect(mx - 8f * u, top - ex * 0.45f, mx + 8f * u, top - ex * 0.45f + 2f * u, p);
                break;
            }
            default: {
                float cw = W * 0.64f;
                float c1 = top - ex * 0.22f;
                float c2 = top - ex * 0.40f;
                if (lit) {
                    // The crown is floodlit from its own ledges: cool washes up each tier, a lit edge on
                    // each, and a line of light up the spire to the beacon.
                    vgrad(c, p, (W - cw) / 2f, c1, (W + cw) / 2f, top, 0x08BFEFFF, 0x70BFEFFF);
                    vgrad(c, p, W * 0.32f, c2, W * 0.68f, c1, 0x08BFEFFF, 0x78BFEFFF);
                    p.setColor(0xFFDDF4FF);
                    c.drawRect((W - cw) / 2f, c1, (W + cw) / 2f, c1 + 1.4f * u, p);
                    c.drawRect(W * 0.32f, c2, W * 0.68f, c2 + 1.4f * u, p);
                    p.setColor(0xFFFFFFFF);
                    p.setShader(new LinearGradient(0, c2, 0, 0, 0xB0CFF4FF, 0x20CFF4FF, Shader.TileMode.CLAMP));
                    c.drawRect(W / 2f - 0.9f * u, 4f * u, W / 2f + 0.9f * u, c2, p);
                    p.setShader(null);
                    radial(c, p, W / 2f, 3f * u, 12f * u, 0xC0FF3020, 0x00FF3020);
                    p.setColor(0xFFFF5040);
                    c.drawCircle(W / 2f, 3f * u, 2.6f * u, p);
                    return;
                }
                vgrad(c, p, (W - cw) / 2f, c1, (W + cw) / 2f, top, shade(s.wall, 1.3f), shade(s.wall, 0.9f));
                vgrad(c, p, W * 0.32f, c2, W * 0.68f, c1, shade(s.wall, 1.45f), shade(s.wall, 1.1f));
                Path sp = new Path();
                sp.moveTo(W * 0.45f, c2);
                sp.lineTo(W / 2f, 0);
                sp.lineTo(W * 0.55f, c2);
                sp.close();
                p.setColor(shade(s.trim, 0.55f));
                c.drawPath(sp, p);
                break;
            }
        }
    }

    /** Roof clutter that makes a skyline read as real: air-con units, vent stacks and a mast with a red light. */
    private static void clutter(Canvas c, Paint p, Building b, float u, float top, boolean lit) {
        Spec s = b.spec;
        int W = b.bw;
        float ex = b.extra;
        // Where each roof has room: [ac x, vent x, mast x] as fractions of the width (NaN = none).
        float acX;
        float ventX;
        float mastX;
        switch (s.roof) {
            case ROOF_TANK:
                acX = 0.40f;
                ventX = 0.55f;
                mastX = 0.92f;
                break;
            case ROOF_SIGN:
                acX = 0.06f;
                ventX = Float.NaN;
                mastX = 0.93f;
                break;
            case ROOF_PLANT:
                acX = 0.67f;
                ventX = 0.88f;
                mastX = Float.NaN;
                break;
            default:
                acX = Float.NaN;
                ventX = Float.NaN;
                mastX = Float.NaN;
                break;
        }
        float k = Math.min(1f, ex / (80f * u));
        if (!lit) {
            if (!Float.isNaN(acX)) {
                float ax = W * acX;
                float aw = 40f * u;
                float ah = 20f * u * k + 6f * u;
                p.setColor(0xFF2A2E34);
                c.drawRect(ax - aw / 2f, top - ah, ax + aw / 2f, top, p);
                p.setColor(0xFF3A4048);
                c.drawRect(ax - aw / 2f, top - ah, ax + aw / 2f, top - ah + 2f * u, p);
                p.setColor(0xFF15181C);
                c.drawCircle(ax - aw * 0.18f, top - ah * 0.5f, Math.min(ah * 0.36f, 7f * u), p);
                for (float gx = ax + aw * 0.08f; gx < ax + aw * 0.45f; gx += 4f * u) {
                    c.drawRect(gx, top - ah + 4f * u, gx + 1.4f * u, top - 3f * u, p);
                }
            }
            if (!Float.isNaN(ventX)) {
                float vx = W * ventX;
                p.setColor(0xFF24282E);
                c.drawRect(vx - 4f * u, top - 30f * u * k - 4f * u, vx + 4f * u, top, p);
                c.drawRect(vx - 7f * u, top - 30f * u * k - 8f * u, vx + 7f * u, top - 30f * u * k - 3f * u, p);
                c.drawRect(vx + 12f * u, top - 16f * u * k - 4f * u, vx + 18f * u, top, p);
            }
            if (!Float.isNaN(mastX)) {
                float mx = W * mastX;
                float mt = top - Math.min(ex * 0.95f, 90f * u);
                p.setColor(0xFF1E2228);
                c.drawRect(mx - 1.6f * u, mt, mx + 1.6f * u, top, p);
                p.setStrokeWidth(1.2f * u);
                c.drawLine(mx - 10f * u, top, mx, mt + (top - mt) * 0.4f, p);
                c.drawLine(mx + 10f * u, top, mx, mt + (top - mt) * 0.4f, p);
                c.drawRect(mx - 9f * u, mt + (top - mt) * 0.25f, mx + 9f * u, mt + (top - mt) * 0.25f + 1.6f * u, p);
                c.drawRect(mx - 6f * u, mt + (top - mt) * 0.10f, mx + 6f * u, mt + (top - mt) * 0.10f + 1.6f * u, p);
            }
        } else if (!Float.isNaN(mastX)) {
            float mx = W * mastX;
            float mt = top - Math.min(ex * 0.95f, 90f * u);
            radial(c, p, mx, mt, 9f * u, 0xC0FF3020, 0x00FF3020);
            p.setColor(0xFFFF5040);
            c.drawCircle(mx, mt, 2.2f * u, p);
        }
    }

    /**
     * A window whose room is on fire: hot at the floor, a row of soft flames low in the room, smoke under
     * the ceiling, broken glazing. The baked flames carry the look when the game draws no live flame
     * inside the window (the many-fires level of detail). Glass keeps one pane: the fire glows through it,
     * tinted, cracked and still catching the sky, and the other pane has gone.
     */
    static Bitmap litWindow(int w, int h, int style) {
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, h, new int[] {0xFF5A1608, 0xFFD8481A, 0xFFFF9228, 0xFFFFE08A},
                new float[] {0f, 0.32f, 0.64f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        radial(c, p, w * 0.5f, h * 0.98f, Math.max(w, h) * 0.55f, 0xB0FFF4C8, 0x00FFF4C8);
        p.setColor(0xC8401206);
        c.drawRect(w * 0.06f, h * 0.74f, w * 0.48f, h, p);
        c.drawRect(w * 0.06f, h * 0.64f, w * 0.15f, h, p);
        c.drawRect(w * 0.70f, h * 0.48f, w * 0.74f, h, p);
        c.drawCircle(w * 0.72f, h * 0.46f, Math.max(1f, w * 0.07f), p);
        Path path = new Path();
        int n = Math.max(2, Math.min(5, Math.round(2f * w / Math.max(1f, h))));
        for (int k = 0; k < n; k++) {
            float cx = w * (k + 0.5f) / n;
            float hh = h * (0.42f + 0.10f * ((k * 37) % 5));
            float hw = w / (float) n * 0.55f;
            layer(c, p, path, cx, h * 1.02f, hw, hh, k * 1.7f, hw * 0.25f, 0xC8FF8A2A, Math.max(1f, h * 0.05f));
            layer(c, p, path, cx, h * 1.02f, hw * 0.55f, hh * 0.62f, k * 1.7f + 0.4f, hw * 0.15f, 0xD8FFE6A0,
                    Math.max(1f, h * 0.035f));
        }
        vgrad(c, p, 0, 0, w, h * 0.30f, 0xB0200806, 0x00200806);
        p.setColor(0xFF1E0A04);
        float bar = Math.max(1f, Math.min(w, h) * 0.05f);
        if (style == GLASS) {
            // The right pane survives: tinted, reflecting, cracked from one hard point.
            p.setColor(0x40102A40);
            c.drawRect(w * 0.5f, 0, w, h, p);
            Path sl = new Path();
            sl.moveTo(w * 0.80f, 0);
            sl.lineTo(w * 0.90f, 0);
            sl.lineTo(w * 0.66f, h);
            sl.lineTo(w * 0.56f, h);
            sl.close();
            p.setColor(0x34E8F4FF);
            c.drawPath(sl, p);
            Paint k = paint();
            k.setStyle(Paint.Style.STROKE);
            k.setStrokeWidth(Math.max(1f, h * 0.025f));
            k.setColor(0xA0FFE8D0);
            float px = w * 0.74f;
            float py = h * 0.36f;
            float[][] rays = {{0.52f, 0.02f}, {0.98f, 0.10f}, {1.0f, 0.62f}, {0.84f, 1.0f}, {0.56f, 0.86f}, {0.60f, 0.30f}};
            for (float[] ray : rays) {
                c.drawLine(px, py, w * ray[0], h * ray[1], k);
            }
            // Shards still hanging in the empty left frame.
            Path sh = new Path();
            sh.moveTo(0, 0);
            sh.lineTo(w * 0.22f, 0);
            sh.lineTo(w * 0.06f, h * 0.30f);
            sh.lineTo(0, h * 0.46f);
            sh.close();
            sh.moveTo(w * 0.5f, h);
            sh.lineTo(w * 0.32f, h);
            sh.lineTo(w * 0.44f, h * 0.78f);
            sh.lineTo(w * 0.5f, h * 0.62f);
            sh.close();
            p.setColor(0xD0284460);
            c.drawPath(sh, p);
            p.setColor(0xFF2A1A12);
            c.drawRect(w / 2f - bar * 0.7f, 0, w / 2f + bar * 0.7f, h, p);
            return bm;
        }
        if (style == CONCRETE) {
            c.drawRect(w / 3f - bar / 2, 0, w / 3f + bar / 2, h * 0.55f, p);
        } else {
            c.drawRect(w / 2f - bar / 2, 0, w / 2f + bar / 2, h * 0.5f, p);
            c.drawRect(0, h * 0.42f - bar / 2, w * 0.35f, h * 0.42f + bar / 2, p);
        }
        Path shard = new Path();
        shard.moveTo(0, 0);
        shard.lineTo(w * 0.32f, 0);
        shard.lineTo(w * 0.08f, h * 0.18f);
        shard.lineTo(0, h * 0.38f);
        shard.close();
        p.setColor(0xD0182436);
        c.drawPath(shard, p);
        return bm;
    }

    /** A gutted, soaked window: black inside, a few embers, water running down. Glass leaves jagged edges. */
    static Bitmap charredWindow(int w, int h, int style) {
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        vgrad(c, p, 0, 0, w, h, 0xFF040303, 0xFF160D0A);
        Random r = new Random(w * 31L + h);
        for (int i = 0; i < 4; i++) {
            float x = w * (0.1f + r.nextFloat() * 0.8f);
            float y = h * (0.86f + r.nextFloat() * 0.1f);
            radial(c, p, x, y, Math.max(2f, w * 0.10f), 0x90FF5A10, 0x00FF5A10);
        }
        p.setColor(0x305A7AA0);
        for (int i = 0; i < 3; i++) {
            float x = w * (0.15f + r.nextFloat() * 0.7f);
            c.drawRect(x, 0, x + Math.max(1f, w * 0.02f), h * (0.4f + r.nextFloat() * 0.6f), p);
        }
        float bar = Math.max(1f, Math.min(w, h) * 0.05f);
        if (style == GLASS) {
            // Broken curtain wall: jagged teeth of smoked glass left around the frame.
            Path sh = new Path();
            float tx = 0;
            boolean up = true;
            while (tx < w) {
                float step = w * (0.06f + r.nextFloat() * 0.08f);
                sh.moveTo(tx, 0);
                sh.lineTo(Math.min(w, tx + step), 0);
                sh.lineTo(tx + step * 0.5f, h * (up ? 0.16f + r.nextFloat() * 0.22f : 0.06f + r.nextFloat() * 0.08f));
                sh.close();
                up = !up;
                tx += step;
            }
            sh.moveTo(w, h);
            sh.lineTo(w * 0.80f, h);
            sh.lineTo(w * 0.94f, h * 0.62f);
            sh.lineTo(w, h * 0.40f);
            sh.close();
            p.setColor(0xA0384A58);
            c.drawPath(sh, p);
            p.setColor(0xFF15181D);
            c.drawRect(w / 2f - bar * 0.7f, 0, w / 2f + bar * 0.7f, h, p);
            return bm;
        }
        p.setColor(0xFF0A0606);
        c.drawRect(w / 2f - bar / 2, h * 0.3f, w / 2f + bar / 2, h, p);
        return bm;
    }

    /** The reach gauge beside a building: a glass tube with a tick and a number for every floor. */
    static Bitmap gauge(Building b, float u, float density) {
        int gw = Math.round(66f * u);
        int gh = Math.round(b.bodyH() + 4f * u);
        Bitmap bm = make(gw, gh);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        float t = 2f * u;
        float bot = gh - 2f * u;
        RectF tube = new RectF(4f * u, t, 24f * u, bot);
        p.setColor(0xF00A1018);
        c.drawRoundRect(tube, 9f * u, 9f * u, p);
        Paint s = paint();
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(2f * u);
        s.setColor(0xFF4A5A72);
        c.drawRoundRect(tube, 9f * u, 9f * u, s);
        Paint txt = paint();
        txt.setTypeface(Typeface.DEFAULT_BOLD);
        txt.setTextAlign(Paint.Align.CENTER);
        float ts = density * GameView.textDp(13f);
        ts = Math.min(ts, b.floorH * 0.62f);
        txt.setTextSize(ts);
        for (int f = 0; f <= b.floors; f++) {
            float y = bot - f * b.floorH;
            p.setColor(0xFF4A5A72);
            c.drawRect(2f * u, y - 1f * u, 27f * u, y + 1f * u, p);
            if (f < b.floors) {
                float cy = y - b.floorH / 2f;
                p.setColor(0xF0101824);
                c.drawCircle(44f * u, cy, Math.min(14f * u, b.floorH * 0.42f), p);
                txt.setColor(0xFFC8D4E6);
                c.drawText(Integer.toString(f + 1), 44f * u, cy + ts * 0.36f, txt);
            }
        }
        return bm;
    }

    /* ================================================================ the fire engine ===== */

    /** Engine-local positions, in units from the engine bitmap's top left (the bitmap is 470 x 180). */
    static final float ENGINE_W = 470f;
    static final float ENGINE_H = 180f;
    static final float PIVOT_X = 398f;
    static final float PIVOT_Y = 36f;
    static final float[] WHEEL_X = {95f, 332f, 398f};
    static final float WHEEL_Y = 152f;
    static final float WHEEL_R = 27f;
    static final float LIGHTBAR_X0 = 30f;
    static final float LIGHTBAR_X1 = 118f;
    static final float LIGHTBAR_Y = 24f;
    static final float LEVER_X = 262f;
    static final float LEVER_Y = 124f;
    /** Where the pump's hose leaves the panel and where it joins the turntable, for the pulse that rides it. */
    static final float HOSE_X0 = 272f;
    static final float HOSE_Y0 = 112f;
    static final float HOSE_X1 = 382f;
    static final float HOSE_Y1 = 50f;

    static Bitmap engine(float u) {
        int W = Math.round(ENGINE_W * u);
        int H = Math.round(ENGINE_H * u);
        Bitmap bm = make(W, H);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        int red = 0xFFC62A22;
        int redDk = 0xFF8A1A14;
        // Shadow on the road.
        c.save();
        c.scale(1f, 0.08f, W * 0.5f, H - 6f * u);
        radial(c, p, W * 0.5f, H - 6f * u, W * 0.52f, 0xA0000000, 0x00000000);
        c.restore();
        // Rear body.
        vgrad(c, p, 134f * u, 56f * u, 462f * u, 150f * u, 0xFFD8352C, 0xFF9A1E18);
        // Cab.
        Path cab = new Path();
        cab.moveTo(10f * u, 150f * u);
        cab.lineTo(10f * u, 84f * u);
        cab.lineTo(26f * u, 30f * u);
        cab.lineTo(136f * u, 30f * u);
        cab.lineTo(136f * u, 150f * u);
        cab.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 30f * u, 0, 150f * u, 0xFFE0382E, 0xFF9A1E18, Shader.TileMode.CLAMP));
        c.drawPath(cab, p);
        p.setShader(null);
        // Windscreen and side window.
        Path ws = new Path();
        ws.moveTo(18f * u, 84f * u);
        ws.lineTo(31f * u, 38f * u);
        ws.lineTo(70f * u, 38f * u);
        ws.lineTo(70f * u, 84f * u);
        ws.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 38f * u, 0, 84f * u, 0xFF3A5272, 0xFF0C1420, Shader.TileMode.CLAMP));
        c.drawPath(ws, p);
        c.drawRect(78f * u, 38f * u, 128f * u, 84f * u, p);
        p.setShader(null);
        p.setColor(0x30FFFFFF);
        Path ref = new Path();
        ref.moveTo(40f * u, 38f * u);
        ref.lineTo(52f * u, 38f * u);
        ref.lineTo(36f * u, 84f * u);
        ref.lineTo(24f * u, 84f * u);
        ref.close();
        c.drawPath(ref, p);
        // Two crew heads in the cab.
        p.setColor(0xFF1A1E26);
        c.drawCircle(98f * u, 66f * u, 8f * u, p);
        c.drawRect(88f * u, 72f * u, 110f * u, 84f * u, p);
        p.setColor(0xFFD8B020);
        c.drawRect(89f * u, 56f * u, 107f * u, 62f * u, p);
        // Door, emblem and step.
        Paint s = paint();
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(1.6f * u);
        s.setColor(redDk);
        c.drawRect(76f * u, 88f * u, 130f * u, 140f * u, s);
        p.setColor(0xFFF2D04A);
        c.drawCircle(103f * u, 112f * u, 13f * u, p);
        p.setColor(red);
        c.drawCircle(103f * u, 112f * u, 10f * u, p);
        Paint t = paint();
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextAlign(Paint.Align.CENTER);
        t.setColor(0xFFFFF2C8);
        t.setTextSize(11f * u);
        c.drawText("25", 103f * u, 116f * u, t);
        p.setColor(0xFF2A2E36);
        c.drawRect(70f * u, 142f * u, 132f * u, 148f * u, p);
        // Compartment shutters.
        for (int k = 0; k < 2; k++) {
            float l = k == 0 ? 140f * u : 280f * u;
            float r = k == 0 ? 192f * u : 340f * u;
            vgrad(c, p, l, 78f * u, r, 140f * u, 0xFFAEB6C2, 0xFF6A727E);
            p.setColor(0x50000000);
            for (float y = 82f * u; y < 140f * u; y += 6f * u) {
                c.drawRect(l, y, r, y + 1.2f * u, p);
            }
        }
        // The pump panel: gauges, outlets, and the slot the lever works in.
        vgrad(c, p, 196f * u, 76f * u, 274f * u, 142f * u, 0xFFB8C0CC, 0xFF7A828E);
        for (int k = 0; k < 3; k++) {
            float gx = 210f * u + k * 24f * u;
            p.setColor(0xFF2A2E36);
            c.drawCircle(gx, 92f * u, 9f * u, p);
            p.setColor(0xFFF4F2E8);
            c.drawCircle(gx, 92f * u, 7.2f * u, p);
            s.setColor(0xFFC8231E);
            s.setStrokeWidth(1.4f * u);
            c.drawLine(gx, 92f * u, gx + 4f * u, 88f * u - k * u, s);
        }
        p.setColor(0xFFD8A030);
        c.drawCircle(212f * u, 124f * u, 6f * u, p);
        c.drawCircle(234f * u, 124f * u, 6f * u, p);
        p.setColor(0xFF6A4A18);
        c.drawCircle(212f * u, 124f * u, 3f * u, p);
        c.drawCircle(234f * u, 124f * u, 3f * u, p);
        p.setColor(0xFF2A2E36);
        c.drawRect(LEVER_X * u - 3f * u, 104f * u, LEVER_X * u + 3f * u, 132f * u, p);
        // The unit's name on one line on the rear panel: below the hose, clear of the turntable, and above
        // the rear wheel arches (their tops reach y 119 - a second line under it was hidden by them).
        vgrad(c, p, 345f * u, 86f * u, 438f * u, 114f * u, 0xFFB82820, 0xFF8E1C16);
        p.setColor(0x40000000);
        c.drawRect(345f * u, 114f * u, 438f * u, 116f * u, p);
        t.setTextAlign(Paint.Align.LEFT);
        t.setLetterSpacing(0.05f);
        float ts = 15f * u;
        t.setTextSize(ts);
        float wa = t.measureText("RESCUE ");
        float wn = t.measureText("25");
        float room = 84f * u;
        if (wa + wn > room) {
            ts *= room / (wa + wn);
            t.setTextSize(ts);
            wa = t.measureText("RESCUE ");
            wn = t.measureText("25");
        }
        float tx = 393f * u - (wa + wn) / 2f;
        float ty = 100f * u + ts * 0.36f;
        t.setColor(0xFFFFF4D8);
        c.drawText("RESCUE ", tx, ty, t);
        t.setColor(0xFFF2C230);
        c.drawText("25", tx + wa, ty, t);
        p.setColor(0xFFF2E6B0);
        c.drawRect(10f * u, 142f * u, 462f * u, 146f * u, p);
        p.setColor(0xFFF2C230);
        c.drawRect(136f * u, 58f * u, 462f * u, 61f * u, p);
        // Rear chevrons.
        c.save();
        c.clipRect(440f * u, 78f * u, 462f * u, 140f * u);
        for (int k = -4; k < 8; k++) {
            p.setColor(k % 2 == 0 ? 0xFFF2C230 : 0xFFC8231E);
            Path ch = new Path();
            float y0 = 78f * u + k * 12f * u;
            ch.moveTo(440f * u, y0);
            ch.lineTo(462f * u, y0 - 12f * u);
            ch.lineTo(462f * u, y0);
            ch.lineTo(440f * u, y0 + 12f * u);
            ch.close();
            c.drawPath(ch, p);
        }
        c.restore();
        // Bumper and headlight.
        vgrad(c, p, 2f * u, 124f * u, 22f * u, 146f * u, 0xFFE0E6EE, 0xFF7A828E);
        radial(c, p, 14f * u, 104f * u, 18f * u, 0x90FFF4C8, 0x00FFF4C8);
        p.setColor(0xFFFFF8DC);
        c.drawRect(10f * u, 98f * u, 20f * u, 110f * u, p);
        // Stowed ladder along the top.
        p.setColor(0xFFC8CED8);
        c.drawRect(140f * u, 46f * u, 344f * u, 49f * u, p);
        c.drawRect(140f * u, 53f * u, 344f * u, 56f * u, p);
        for (float x = 146f * u; x < 344f * u; x += 12f * u) {
            c.drawRect(x, 46f * u, x + 2f * u, 56f * u, p);
        }
        // Turntable.
        vgrad(c, p, 352f * u, 38f * u, 446f * u, 58f * u, 0xFF5A626E, 0xFF2A3038);
        p.setColor(0xFF3A424E);
        c.drawCircle(PIVOT_X * u, PIVOT_Y * u, 14f * u, p);
        p.setColor(0xFF8A929E);
        c.drawCircle(PIVOT_X * u, PIVOT_Y * u, 6f * u, p);
        // The hose from the pump up to the turntable.
        s.setColor(0xFFCDB488);
        s.setStrokeWidth(7f * u);
        s.setStrokeCap(Paint.Cap.ROUND);
        Path hose = new Path();
        hose.moveTo(HOSE_X0 * u, HOSE_Y0 * u);
        hose.cubicTo(300f * u, 118f * u, 352f * u, 96f * u, HOSE_X1 * u, HOSE_Y1 * u);
        c.drawPath(hose, s);
        s.setColor(0x40000000);
        s.setStrokeWidth(2f * u);
        c.drawPath(hose, s);
        // Light bar housing (the lights themselves are drawn live).
        p.setColor(0xFF1A1E26);
        c.drawRoundRect(new RectF((LIGHTBAR_X0 - 4f) * u, (LIGHTBAR_Y - 5f) * u, (LIGHTBAR_X1 + 4f) * u,
                (LIGHTBAR_Y + 6f) * u), 4f * u, 4f * u, p);
        // Wheel arches.
        p.setColor(0xFF07080B);
        for (float wx : WHEEL_X) {
            c.drawCircle(wx * u, WHEEL_Y * u, 33f * u, p);
        }
        // Top highlight.
        p.setColor(0x50FFFFFF);
        c.drawRect(136f * u, 56f * u, 462f * u, 57.5f * u, p);
        return bm;
    }

    static Bitmap wheel(float u) {
        int n = Math.round(60f * u);
        Bitmap bm = make(n, n);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        float m = n / 2f;
        p.setColor(0xFF121318);
        c.drawCircle(m, m, WHEEL_R * u, p);
        p.setColor(0xFF22242A);
        c.drawCircle(m, m, 21f * u, p);
        radial(c, p, m, m, 15f * u, 0xFFE8ECF2, 0xFF8A929E);
        p.setColor(0xFF5A626E);
        c.drawCircle(m, m, 6f * u, p);
        p.setColor(0xFF2A2E36);
        for (int k = 0; k < 6; k++) {
            double a = k * Math.PI / 3;
            c.drawCircle(m + (float) Math.cos(a) * 10f * u, m + (float) Math.sin(a) * 10f * u, 2f * u, p);
        }
        p.setColor(0xFF33363E);
        for (int k = 0; k < 12; k++) {
            c.save();
            c.rotate(k * 30f, m, m);
            c.drawRect(m - 2f * u, m - WHEEL_R * u, m + 2f * u, m - 23f * u, p);
            c.restore();
        }
        return bm;
    }

    /** A boom section, pointing right from its root: two rails, lattice, the hose along it. */
    static Bitmap boomSection(float u, float len, float thick) {
        int w = Math.round(len * u);
        int h = Math.round(thick * u);
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        float rail = 4.5f * u;
        Paint s = paint();
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(2.4f * u);
        s.setColor(0xFF8E1B15);
        float step = h * 1.1f;
        for (float x = 0; x < w - step; x += step) {
            c.drawLine(x + 2f * u, rail, x + step / 2f, h - rail, s);
            c.drawLine(x + step / 2f, h - rail, x + step, rail, s);
        }
        vgrad(c, p, 0, 0, w, rail, 0xFFF0584A, 0xFFB8241E);
        vgrad(c, p, 0, h - rail, w, h, 0xFFD03A30, 0xFF8A1A14);
        p.setColor(0xFFCDB488);
        c.drawRect(0, h - rail - 3.5f * u, w, h - rail - 1f * u, p);
        p.setColor(0xFF5A1410);
        c.drawRect(w - 4f * u, 0, w, h, p);
        return bm;
    }

    /** The platform at the boom's tip: a rail cage the crew member stands in. Rail at local y 9u. */
    static Bitmap basket(float u) {
        int w = Math.round(60f * u);
        int h = Math.round(42f * u);
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        p.setColor(0xB8C89A18);
        c.drawRect(6f * u, 20f * u, 58f * u, 38f * u, p);
        p.setColor(0xFFF2C230);
        c.drawRect(4f * u, 8f * u, 58f * u, 11f * u, p);
        c.drawRect(4f * u, 20f * u, 58f * u, 22f * u, p);
        for (float x = 4f * u; x <= 56f * u; x += 13f * u) {
            c.drawRect(x, 8f * u, x + 2.5f * u, 40f * u, p);
        }
        p.setColor(0xFF3A3E46);
        c.drawRect(2f * u, 38f * u, 60f * u, 42f * u, p);
        p.setColor(0x60FFFFFF);
        c.drawRect(4f * u, 8f * u, 58f * u, 9f * u, p);
        return bm;
    }

    /** The water cannon on the basket rail: a brass-and-steel barrel pointing right from its root. */
    static Bitmap nozzle(float u) {
        int w = Math.round(44f * u);
        int h = Math.round(16f * u);
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Path n = new Path();
        n.moveTo(0, h * 0.12f);
        n.lineTo(w * 0.82f, h * 0.30f);
        n.lineTo(w, h * 0.34f);
        n.lineTo(w, h * 0.66f);
        n.lineTo(w * 0.82f, h * 0.70f);
        n.lineTo(0, h * 0.88f);
        n.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, h, 0xFFE8ECF2, 0xFF5A626E, Shader.TileMode.CLAMP));
        c.drawPath(n, p);
        p.setShader(null);
        p.setColor(0xFFD8A030);
        c.drawRect(w * 0.80f, h * 0.26f, w * 0.88f, h * 0.74f, p);
        p.setColor(0xFF2A2E36);
        c.drawCircle(h * 0.5f, h * 0.5f, h * 0.42f, p);
        return bm;
    }

    /** Turnout coat, reflective bands, red helmet. {@code full} adds legs and boots. Faces right. */
    private static void fighter(Canvas c, Paint p, float x, float feet, float u, boolean full, float stride,
                                boolean helmetYellow) {
        float hip = feet - (full ? 34f : 0f) * u;
        float sh = hip - 34f * u;
        if (full) {
            p.setColor(0xFF22283A);
            c.save();
            c.rotate(stride * 18f, x, hip);
            c.drawRect(x - 9f * u, hip, x - 1f * u, feet - 6f * u, p);
            p.setColor(0xFF0E0F12);
            c.drawRect(x - 10f * u, feet - 8f * u, x + 1f * u, feet, p);
            c.restore();
            p.setColor(0xFF2A3044);
            c.save();
            c.rotate(-stride * 18f, x, hip);
            c.drawRect(x + 1f * u, hip, x + 9f * u, feet - 6f * u, p);
            p.setColor(0xFF0E0F12);
            c.drawRect(x, feet - 8f * u, x + 12f * u, feet, p);
            c.restore();
            p.setColor(0xFFD8E04A);
            c.drawRect(x - 9f * u, feet - 18f * u, x + 9f * u, feet - 15f * u, p);
        }
        // Coat.
        p.setColor(0xFF2A3348);
        c.drawRoundRect(new RectF(x - 12f * u, sh, x + 12f * u, hip + 4f * u), 5f * u, 5f * u, p);
        p.setColor(0xFFD8E04A);
        c.drawRect(x - 12f * u, hip - 8f * u, x + 12f * u, hip - 4.5f * u, p);
        c.drawRect(x - 12f * u, sh + 9f * u, x + 12f * u, sh + 12f * u, p);
        p.setColor(0x40FFFFFF);
        c.drawRect(x - 12f * u, sh, x - 9f * u, hip, p);
        // Head and helmet.
        float hy = sh - 9f * u;
        p.setColor(0xFFE2A982);
        c.drawCircle(x + 1f * u, hy, 8f * u, p);
        p.setColor(0xFF2A1A14);
        c.drawCircle(x + 4.5f * u, hy - 0.5f * u, 1.3f * u, p);
        p.setColor(helmetYellow ? 0xFFF2C230 : 0xFFD0281E);
        c.drawArc(new RectF(x - 10f * u, hy - 15f * u, x + 10f * u, hy + 3f * u), 180f, 180f, true, p);
        c.drawRect(x - 13f * u, hy - 7f * u, x + 14f * u, hy - 4f * u, p);
        p.setColor(0xFFF2D86A);
        c.drawRect(x + 2f * u, hy - 13f * u, x + 7f * u, hy - 8f * u, p);
    }

    /** The crew member in the basket, upper body, arms forward to the cannon. Feet at the bottom. */
    static Bitmap basketFighter(float u) {
        int w = Math.round(40f * u);
        int h = Math.round(64f * u);
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        float x = 16f * u;
        float feet = h;
        fighter(c, p, x, feet, u, false, 0f, false);
        p.setColor(0xFF2A3348);
        c.save();
        c.rotate(-12f, x + 6f * u, feet - 30f * u);
        c.drawRoundRect(new RectF(x + 2f * u, feet - 33f * u, x + 24f * u, feet - 25f * u), 4f * u, 4f * u, p);
        p.setColor(0xFF1A1A1E);
        c.drawCircle(x + 24f * u, feet - 29f * u, 4f * u, p);
        c.restore();
        return bm;
    }

    /** The pump operator, full height, standing at the panel. His working arm is drawn live. */
    static Bitmap pumper(float u) {
        int w = Math.round(40f * u);
        int h = Math.round(100f * u);
        Bitmap bm = make(w, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        fighter(c, p, 18f * u, h, u, true, 0f, true);
        return bm;
    }

    /** Two crew holding the round rescue net; frame 1 is them running. Each frame 160 x 92 units. */
    static Bitmap netCrew(float u) {
        int fw = Math.round(160f * u);
        int fh = Math.round(92f * u);
        Bitmap bm = make(fw * 2, fh);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        for (int f = 0; f < 2; f++) {
            float ox = f * fw;
            float stride = f == 0 ? 0f : 0.9f;
            fighter(c, p, ox + 28f * u, fh, u, true, stride, false);
            fighter(c, p, ox + 132f * u, fh, u, true, -stride, true);
            float ny = fh - 46f * u;
            // Arms out to the rim.
            p.setColor(0xFF2A3348);
            c.drawRect(ox + 30f * u, ny - 3f * u, ox + 50f * u, ny + 3f * u, p);
            c.drawRect(ox + 110f * u, ny - 3f * u, ox + 130f * u, ny + 3f * u, p);
            RectF net = new RectF(ox + 34f * u, ny - 12f * u, ox + 126f * u, ny + 12f * u);
            p.setColor(0xFFF2C230);
            c.drawOval(net, p);
            net.inset(5f * u, 3f * u);
            p.setColor(0xFFC8231E);
            c.drawOval(net, p);
            net.inset(10f * u, 3f * u);
            p.setColor(0xFFF2F0E8);
            c.drawOval(net, p);
            net.inset(12f * u, 2.5f * u);
            p.setColor(0xFFC8231E);
            c.drawOval(net, p);
        }
        return bm;
    }

    /* ================================================================ residents ===== */

    static final int RES_KINDS = 4;
    static final int RES_W = 56;
    static final int RES_H = 76;

    /**
     * Cartoon residents, two frames each (a wave): a person in teal, a grandparent in purple with
     * glasses, a ginger cat and a brown dog. Fixed pixel size, drawn scaled to each building's windows.
     */
    static Bitmap residents() {
        int w = RES_W;
        int h = RES_H;
        Bitmap bm = make(w * RES_KINDS * 2, h);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Paint s = paint();
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeCap(Paint.Cap.ROUND);
        for (int k = 0; k < RES_KINDS; k++) {
            for (int f = 0; f < 2; f++) {
                float ox = (k * 2 + f) * w;
                c.save();
                c.translate(ox, 0);
                if (k < 2) {
                    person(c, p, s, w, h, k, f);
                } else if (k == 2) {
                    cat(c, p, s, w, h, f);
                } else {
                    dog(c, p, s, w, h, f);
                }
                c.restore();
            }
        }
        return bm;
    }

    private static void person(Canvas c, Paint p, Paint s, int w, int h, int k, int f) {
        int skin = k == 0 ? 0xFF8D5A3A : 0xFFF0C8A8;
        int shirt = k == 0 ? 0xFF2FA8A0 : 0xFF8A4AC0;
        int hair = k == 0 ? 0xFF1A1410 : 0xFFD8D8DC;
        float cx = w * 0.45f;
        // Body.
        p.setColor(shirt);
        c.drawRoundRect(new RectF(cx - 13, 36, cx + 13, h + 6), 9, 9, p);
        // Waving arm: up, and swinging between frames.
        s.setStrokeWidth(7);
        s.setColor(shirt);
        float hx = f == 0 ? cx + 22 : cx + 14;
        float hy = f == 0 ? 10 : 8;
        c.drawLine(cx + 10, 42, hx, hy + 6, s);
        p.setColor(skin);
        c.drawCircle(hx, hy, 5, p);
        // Other arm down.
        c.drawLine(cx - 11, 42, cx - 15, 62, s);
        // Head.
        p.setColor(skin);
        c.drawCircle(cx, 24, 12, p);
        p.setColor(hair);
        if (k == 0) {
            c.drawArc(new RectF(cx - 13, 10, cx + 13, 30), 180, 180, true, p);
        } else {
            c.drawArc(new RectF(cx - 13, 12, cx + 13, 30), 180, 180, true, p);
            c.drawCircle(cx, 10, 6, p);
        }
        p.setColor(0xFF1A1410);
        c.drawCircle(cx - 4, 24, 1.8f, p);
        c.drawCircle(cx + 4, 24, 1.8f, p);
        s.setStrokeWidth(1.6f);
        s.setColor(0xFF1A1410);
        c.drawArc(new RectF(cx - 5, 25, cx + 5, 32), 20, 140, false, s);
        if (k == 1) {
            s.setStrokeWidth(1.4f);
            c.drawCircle(cx - 4, 24, 3.6f, s);
            c.drawCircle(cx + 4, 24, 3.6f, s);
        }
    }

    private static void cat(Canvas c, Paint p, Paint s, int w, int h, int f) {
        int fur = 0xFFF08A30;
        float cx = w * 0.45f;
        p.setColor(fur);
        c.drawOval(new RectF(cx - 16, 40, cx + 16, h + 4), p);
        // Tail.
        s.setStrokeWidth(6);
        s.setColor(fur);
        Path tail = new Path();
        tail.moveTo(cx + 12, h - 6);
        if (f == 0) {
            tail.quadTo(cx + 30, h - 20, cx + 24, 30);
        } else {
            tail.quadTo(cx + 34, h - 10, cx + 30, 44);
        }
        c.drawPath(tail, s);
        // Head and ears.
        c.drawCircle(cx, 32, 13, p);
        Path ear = new Path();
        ear.moveTo(cx - 12, 26);
        ear.lineTo(cx - 9, 13);
        ear.lineTo(cx - 2, 22);
        ear.close();
        ear.moveTo(cx + 12, 26);
        ear.lineTo(cx + 9, 13);
        ear.lineTo(cx + 2, 22);
        ear.close();
        c.drawPath(ear, p);
        p.setColor(0xFFC86A20);
        c.drawRect(cx - 3, 20, cx - 1, 27, p);
        c.drawRect(cx + 1, 20, cx + 3, 27, p);
        p.setColor(0xFF2A1A10);
        c.drawCircle(cx - 5, 31, 2, p);
        c.drawCircle(cx + 5, 31, 2, p);
        p.setColor(0xFFFF8AA0);
        c.drawCircle(cx, 36, 1.8f, p);
        s.setStrokeWidth(1);
        s.setColor(0xFFFFF0E0);
        c.drawLine(cx - 4, 37, cx - 14, 35, s);
        c.drawLine(cx + 4, 37, cx + 14, 35, s);
    }

    private static void dog(Canvas c, Paint p, Paint s, int w, int h, int f) {
        int fur = 0xFFA0703A;
        float cx = w * 0.45f;
        p.setColor(fur);
        c.drawOval(new RectF(cx - 17, 42, cx + 17, h + 6), p);
        p.setColor(0xFFF0E2C8);
        c.drawOval(new RectF(cx - 8, 48, cx + 8, h + 2), p);
        p.setColor(fur);
        c.drawCircle(cx, 30, 14, p);
        p.setColor(0xFF5A3A1A);
        c.drawOval(new RectF(cx - 19, 20, cx - 9, 42), p);
        c.drawOval(new RectF(cx + 9, 20, cx + 19, 42), p);
        p.setColor(0xFFE0C49A);
        c.drawOval(new RectF(cx - 8, 31, cx + 8, 43), p);
        p.setColor(0xFF1A1410);
        c.drawCircle(cx, 33, 3, p);
        c.drawCircle(cx - 5, 26, 2, p);
        c.drawCircle(cx + 5, 26, 2, p);
        if (f == 1) {
            p.setColor(0xFFE05A6A);
            c.drawRoundRect(new RectF(cx - 3, 39, cx + 3, 47), 3, 3, p);
        }
        // A wagging tail.
        s.setStrokeWidth(5);
        s.setColor(fur);
        c.drawLine(cx + 14, h - 10, f == 0 ? cx + 26 : cx + 22, f == 0 ? h - 26 : h - 30, s);
    }

    /* ================================================================ helicopter, crowd ===== */

    static final float HELI_W = 210f;
    static final float HELI_H = 86f;
    /** Rotor hub, tail rotor, belly light and winch, in helicopter units. */
    static final float HELI_HUB_X = 82f;
    static final float HELI_HUB_Y = 14f;
    static final float HELI_TAIL_X = 196f;
    static final float HELI_TAIL_Y = 30f;
    static final float HELI_LIGHT_X = 54f;
    static final float HELI_LIGHT_Y = 66f;
    static final float HELI_WINCH_X = 98f;
    static final float HELI_WINCH_Y = 62f;

    /** A rescue helicopter, side on, facing left. Rotors and lights are drawn live. */
    static Bitmap heli(float u) {
        int W = Math.round(HELI_W * u);
        int H = Math.round(HELI_H * u);
        Bitmap bm = make(W, H);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        // Tail boom and fin.
        Path boom = new Path();
        boom.moveTo(120f * u, 32f * u);
        boom.lineTo(198f * u, 28f * u);
        boom.lineTo(198f * u, 36f * u);
        boom.lineTo(120f * u, 50f * u);
        boom.close();
        p.setColor(0xFFDCE2EA);
        c.drawPath(boom, p);
        Path fin = new Path();
        fin.moveTo(184f * u, 30f * u);
        fin.lineTo(200f * u, 8f * u);
        fin.lineTo(206f * u, 10f * u);
        fin.lineTo(198f * u, 36f * u);
        fin.close();
        p.setColor(0xFFD0362C);
        c.drawPath(fin, p);
        // Fuselage.
        RectF body = new RectF(18f * u, 20f * u, 132f * u, 64f * u);
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 20f * u, 0, 64f * u, 0xFFF4F6FA, 0xFFA8B0BC, Shader.TileMode.CLAMP));
        c.drawRoundRect(body, 22f * u, 22f * u, p);
        p.setShader(null);
        p.setColor(0xFFD0362C);
        c.save();
        c.clipRect(body);
        c.drawRect(18f * u, 46f * u, 132f * u, 54f * u, p);
        c.restore();
        // Cockpit.
        Path glass = new Path();
        glass.moveTo(22f * u, 44f * u);
        glass.quadTo(22f * u, 22f * u, 50f * u, 22f * u);
        glass.lineTo(58f * u, 22f * u);
        glass.lineTo(58f * u, 44f * u);
        glass.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 22f * u, 0, 44f * u, 0xFF6A8AB0, 0xFF162438, Shader.TileMode.CLAMP));
        c.drawPath(glass, p);
        p.setShader(null);
        p.setColor(0x50FFFFFF);
        c.drawRect(34f * u, 25f * u, 40f * u, 40f * u, p);
        // Side door and window.
        Paint s = paint();
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(1.4f * u);
        s.setColor(0xFF5A626E);
        c.drawRect(70f * u, 26f * u, 104f * u, 58f * u, s);
        p.setColor(0xFF1E2C40);
        c.drawRect(76f * u, 30f * u, 98f * u, 42f * u, p);
        // Mast, engine hump, skids.
        p.setColor(0xFF8A929E);
        c.drawRect(60f * u, 12f * u, 112f * u, 22f * u, p);
        p.setColor(0xFF3A3E46);
        c.drawRect((HELI_HUB_X - 3f) * u, (HELI_HUB_Y - 2f) * u, (HELI_HUB_X + 3f) * u, 14f * u, p);
        p.setColor(0xFF2A2E36);
        c.drawRect(40f * u, 64f * u, 44f * u, 76f * u, p);
        c.drawRect(104f * u, 64f * u, 108f * u, 76f * u, p);
        c.drawRoundRect(new RectF(22f * u, 75f * u, 128f * u, 79f * u), 2f * u, 2f * u, p);
        // Searchlight housing and winch.
        p.setColor(0xFF2A2E36);
        c.drawRect((HELI_LIGHT_X - 6f) * u, 62f * u, (HELI_LIGHT_X + 6f) * u, 68f * u, p);
        c.drawRect((HELI_WINCH_X - 8f) * u, 18f * u, (HELI_WINCH_X + 8f) * u, 24f * u, p);
        return bm;
    }

    /** Where the phones are held up in the front row, as fractions of the crowd strip. */
    static final float[] PHONE_X = {0.16f, 0.47f, 0.80f};
    static final float[] PHONE_Y = {0.30f, 0.26f, 0.33f};

    /**
     * A row of onlookers lit orange on the fire side. {@code back} is the smaller, darker row behind;
     * {@code cheer} raises every arm.
     */
    static Bitmap crowd(float u, boolean back, boolean cheer) {
        int W = Math.round(440f * u);
        int H = Math.round(118f * u);
        Bitmap bm = make(W, H);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        Random r = new Random(back ? 71 : 72);
        int n = back ? 11 : 9;
        int[] coats = {0xFF2A2E3C, 0xFF3A2A33, 0xFF24323A, 0xFF33302A, 0xFF2A243A, 0xFF3C2C24};
        for (int i = 0; i < n; i++) {
            float x = W * (i + 0.5f + (r.nextFloat() - 0.5f) * 0.4f) / n;
            float scale = (back ? 0.78f : 1f) * (r.nextInt(5) == 0 ? 0.72f : 0.92f + r.nextFloat() * 0.12f);
            float feet = H + 8f * u;
            float tall = 92f * u * scale;
            int coat = coats[r.nextInt(coats.length)];
            if (back) {
                coat = shade(coat, 0.7f);
            }
            float sh = feet - tall + 22f * u * scale;
            float bw = 15f * u * scale;
            p.setColor(coat);
            c.drawRoundRect(new RectF(x - bw, sh, x + bw, feet), 8f * u * scale, 8f * u * scale, p);
            // Arms.
            Paint s = paint();
            s.setStyle(Paint.Style.STROKE);
            s.setStrokeCap(Paint.Cap.ROUND);
            s.setStrokeWidth(6f * u * scale);
            s.setColor(coat);
            boolean phone = !back && !cheer && (i == 1 || i == 4 || i == 7);
            if (cheer) {
                c.drawLine(x - bw + 3f * u, sh + 6f * u, x - bw - 8f * u * scale, sh - 26f * u * scale, s);
                c.drawLine(x + bw - 3f * u, sh + 6f * u, x + bw + 8f * u * scale, sh - 26f * u * scale, s);
            } else if (phone) {
                c.drawLine(x + bw - 3f * u, sh + 6f * u, x + bw + 2f * u, sh - 16f * u * scale, s);
                p.setColor(0xFF0C0E12);
                c.drawRect(x + bw - 2f * u, sh - 26f * u * scale, x + bw + 6f * u, sh - 14f * u * scale, p);
            }
            // Head.
            float hr = 10f * u * scale;
            float hy = sh - hr - 1f * u;
            int[] skins = {0xFF5A3A2A, 0xFF8A5A3A, 0xFFB07A58, 0xFFD8A882};
            int skin = shade(skins[r.nextInt(skins.length)], back ? 0.45f : 0.6f);
            p.setColor(skin);
            c.drawCircle(x, hy, hr, p);
            if (r.nextInt(3) == 0) {
                p.setColor(shade(coat, 0.7f));
                c.drawArc(new RectF(x - hr, hy - hr, x + hr, hy + hr * 0.2f), 180f, 180f, true, p);
            }
            // Firelight on the left edge of every figure.
            p.setColor(back ? 0x70D86A30 : 0xA0F08040);
            c.drawRect(x - bw, sh + 4f * u, x - bw + 2.5f * u, feet, p);
            c.drawArc(new RectF(x - hr, hy - hr, x + hr, hy + hr), 130f, 100f, false, p);
        }
        return bm;
    }

    /** Striped barriers holding the crowd back. */
    static Bitmap barrier(float u) {
        int W = Math.round(440f * u);
        int H = Math.round(48f * u);
        Bitmap bm = make(W, H);
        Canvas c = new Canvas(bm);
        Paint p = paint();
        for (int k = 0; k < 3; k++) {
            float l = W * (0.03f + 0.33f * k);
            float r = l + W * 0.29f;
            p.setColor(0xFF1C1E24);
            c.drawRect(l + 8f * u, 10f * u, l + 12f * u, H, p);
            c.drawRect(r - 12f * u, 10f * u, r - 8f * u, H, p);
            c.save();
            c.clipRect(l, 8f * u, r, 22f * u);
            p.setColor(0xFFF2F0E8);
            c.drawRect(l, 8f * u, r, 22f * u, p);
            p.setColor(0xFFD0281E);
            for (float x = l - 20f * u; x < r; x += 22f * u) {
                Path st = new Path();
                st.moveTo(x, 22f * u);
                st.lineTo(x + 11f * u, 8f * u);
                st.lineTo(x + 22f * u, 8f * u);
                st.lineTo(x + 11f * u, 22f * u);
                st.close();
                c.drawPath(st, p);
            }
            c.restore();
            p.setColor(0x50FFE0B0);
            c.drawRect(l, 8f * u, r, 10f * u, p);
        }
        return bm;
    }
}
