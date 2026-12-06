package com.codex.waterrowerdiagnostic;

/**
 * Backgrounds for COMICS: every scene in {@link ComicVocab#SCENES} (except "icon", which is
 * ComicIcons') at day, dusk and night, in wide, medium and close shots, and the weather drawn over
 * the finished panel. The signatures are the contract with ComicArt and must not change.
 *
 * <p>House rules for this file:
 * <ul>
 * <li>Backgrounds sit behind the cast: lighter line weights than a figure (1-2 units against the
 * cast's 2.4+), and in the COLOUR pass their outlines are a dark tint of their own fill
 * ({@link #hold}) rather than true black, so the figures' black lines always read on top.</li>
 * <li>The top third of a panel stays calm (sky, plain wall) because that is where the bubbles go.</li>
 * <li>Water scenes (sea, harbour, lighthouse, river, lake) put the waterline at the ground line, so
 * a rower sits there. Beach, city, rooftop, forest, mountain, desert, stadium, underwater and the
 * wide space shot put walkable ground there. Interiors put the foot of the back wall at the horizon.</li>
 * <li>Geometry randomness only from {@code ink.rand()}, consumed the same way in every pass; nothing
 * here asks which pass it is in.</li>
 * <li>Nothing evenly spaced in nature: widths, gaps and heights come from rand, things cluster.</li>
 * </ul>
 */
final class ComicScenes {

    private ComicScenes() {
    }

    private static final int WHITE = 0xFFFFFFFF;
    /** A lit window, a lamp, a lantern. Not darkened by night - it is the light. */
    private static final int LAMP = 0xFFFFD66B;

    private static final int[] HOUSE = {0xFFE7B04B, 0xFFD8654C, 0xFF5D8FC6, 0xFFF0E2C6, 0xFF7DB59A,
            0xFFE69AA4, 0xFF9C7CB4, 0xFFF3D27C, 0xFFB8C7D1};
    private static final int[] ROOF = {0xFF9E3B2E, 0xFF4E5664, 0xFF7A4A35, 0xFF3E6B73};
    private static final int[] FACADE = {0xFFB7664C, 0xFFD9B68C, 0xFF9AA4AF, 0xFF6F9D9A, 0xFFE8DCC4,
            0xFF8C7A9E, 0xFFC98F5E, 0xFF7E8C6A};
    private static final int[] AWNING = {0xFFD9483B, 0xFF2F8F83, 0xFFF0B13A, 0xFF3C6FC4, 0xFF8E4FA8};
    private static final int[] BOAT = {0xFFD9483B, 0xFF2F6FB8, 0xFFF2EFE6, 0xFF2F8F83, 0xFFF0B13A};
    private static final int[] CROWD = {0xFFD9483B, 0xFF3C6FC4, 0xFFF0B13A, 0xFF2F8F83, 0xFFF2EFE6,
            0xFF8E4FA8, 0xFF2B2F3A};
    private static final int[] SKIN = {0xFFF1C7A5, 0xFFC98B5E, 0xFF8D5A3B, 0xFFE0AC85};

    /* ================================================================ entry points */

    /** Everything behind the cast and props, filling the whole panel (0,0)-(ink.w, ink.h). */
    static void background(ComicInk ink, String scene) {
        switch (scene) {
            case "sea": sea(ink); break;
            case "harbour": harbour(ink); break;
            case "lighthouse": lighthouse(ink); break;
            case "beach": beach(ink); break;
            case "river": river(ink); break;
            case "lake": lake(ink); break;
            case "city": city(ink); break;
            case "rooftop": rooftop(ink); break;
            case "forest": forest(ink); break;
            case "mountain": mountain(ink); break;
            case "desert": desert(ink); break;
            case "sky": skyScene(ink); break;
            case "space": space(ink); break;
            case "station": station(ink); break;
            case "cave": cave(ink); break;
            case "castle": castle(ink); break;
            case "room": room(ink); break;
            case "lab": lab(ink); break;
            case "workshop": workshop(ink); break;
            case "stage": stage(ink); break;
            case "stadium": stadium(ink); break;
            case "underwater": underwater(ink); break;
            case "black": black(ink); break;
            case "burst": burst(ink); break;
            default: break; // "white" and anything unknown: the paper itself
        }
    }

    /** Weather and atmosphere over everything else: rain, snow, fog banks, a storm's flash. */
    static void weather(ComicInk ink, String scene) {
        if ("clear".equals(ink.weather) || indoor(scene)) {
            return; // interiors show their weather through their windows, drawn with the background
        }
        switch (ink.weather) {
            case "rain": rain(ink, 1f, false); break;
            case "storm": storm(ink); break;
            case "fog": fog(ink); break;
            case "snow": snow(ink); break;
            default: break;
        }
    }

    private static boolean indoor(String s) {
        switch (s) {
            case "station": case "cave": case "castle": case "room": case "lab": case "workshop":
            case "stage": case "space": case "underwater": case "black": case "white": case "burst":
                return true;
            default:
                return false;
        }
    }

    /* ================================================================ small helpers */

    /** How much nearer a medium or close shot is: background shapes scale by this. */
    private static float zoom(ComicInk ink) {
        if ("close".equals(ink.shot)) {
            return 2.6f;
        }
        return "medium".equals(ink.shot) ? 1.7f : 1f;
    }

    private static boolean isWide(ComicInk ink) {
        return !"close".equals(ink.shot) && !"medium".equals(ink.shot);
    }

    private static boolean isClose(ComicInk ink) {
        return "close".equals(ink.shot);
    }

    private static boolean isDay(ComicInk ink) {
        return !ink.isNight() && !ink.isDusk();
    }

    private static boolean wet(ComicInk ink) {
        return "rain".equals(ink.weather) || "storm".equals(ink.weather);
    }

    private static boolean snowy(ComicInk ink) {
        return "snow".equals(ink.weather);
    }

    private static boolean clearSky(ComicInk ink) {
        return "clear".equals(ink.weather);
    }

    private static int mix(int a, int b, float t) {
        return ComicInk.mix(a, b, t);
    }

    private static int shade(int c, float f) {
        return ComicInk.shade(c, f);
    }

    private static int alpha(int c, int a) {
        return ComicInk.withAlpha(c, a);
    }

    /** The COLOUR-pass line for a background shape: a dark tint of its fill. Black in INK. */
    private static int hold(ComicInk ink, int fill) {
        return mix(fill | 0xFF000000, ink.ink, 0.62f);
    }

    private static void edge(ComicInk ink, float weight, int fill) {
        ink.lineOnly(weight, hold(ink, fill));
    }

    /** Snow cover: a ground or roof colour whitened when it snows. */
    private static int frost(ComicInk ink, int c, float k) {
        return snowy(ink) ? mix(c, ink.isNight() ? 0xFFB8C6E0 : 0xFFF1F5FA, k) : c;
    }

    private static void shapeH(ComicInk ink, int fill, float weight) {
        ink.fillOnly(fill);
        if (weight > 0) {
            edge(ink, weight, fill);
        }
    }

    private static void addRect(ComicInk ink, float l, float t, float r, float b) {
        ink.moveTo(l, t);
        ink.lineTo(r, t);
        ink.lineTo(r, b);
        ink.lineTo(l, b);
        ink.close();
    }

    private static void addOval(ComicInk ink, float l, float t, float r, float b) {
        float cx = (l + r) / 2f;
        float cy = (t + b) / 2f;
        float kx = (r - l) / 2f * 0.5523f;
        float ky = (b - t) / 2f * 0.5523f;
        ink.moveTo(cx, t);
        ink.cubicTo(cx + kx, t, r, cy - ky, r, cy);
        ink.cubicTo(r, cy + ky, cx + kx, b, cx, b);
        ink.cubicTo(cx - kx, b, l, cy + ky, l, cy);
        ink.cubicTo(l, cy - ky, cx - kx, t, cx, t);
        ink.close();
    }

    private static void addCircle(ComicInk ink, float cx, float cy, float r) {
        addOval(ink, cx - r, cy - r, cx + r, cy + r);
    }

    private static void box(ComicInk ink, float l, float t, float r, float b, int fill, float weight) {
        ink.begin();
        addRect(ink, l, t, r, b);
        shapeH(ink, fill, weight);
    }

    private static void disc(ComicInk ink, float cx, float cy, float r, int fill, float weight) {
        ink.begin();
        addCircle(ink, cx, cy, r);
        shapeH(ink, fill, weight);
    }

    private static void polyH(ComicInk ink, int fill, float weight, float... xy) {
        ink.begin();
        ink.moveTo(xy[0], xy[1]);
        for (int k = 2; k + 1 < xy.length; k += 2) {
            ink.lineTo(xy[k], xy[k + 1]);
        }
        ink.close();
        shapeH(ink, fill, weight);
    }

    private static void lineH(ComicInk ink, float x1, float y1, float x2, float y2, float weight, int colourOf) {
        ink.begin();
        ink.moveTo(x1, y1);
        ink.lineTo(x2, y2);
        edge(ink, weight, colourOf);
    }

    /** A shadow tone laid over a rectangle, COLOUR only. */
    private static void tint(ComicInk ink, float l, float t, float r, float b, int colour) {
        ink.begin();
        addRect(ink, l, t, r, b);
        ink.colourFill(colour);
    }

    /**
     * Overlapping circles read as one puffy silhouette: the outline goes down first, twice the
     * weight, and the fill covers its inner half, so only the outer edge survives.
     */
    private static void puff(ComicInk ink, float[] c, int n, int fill, float weight) {
        ink.begin();
        for (int i = 0; i < n; i++) {
            addCircle(ink, c[3 * i], c[3 * i + 1], c[3 * i + 2]);
        }
        if (weight > 0) {
            ink.lineOnly(weight * 2f, hold(ink, fill));
        }
        ink.fillOnly(fill);
    }

    /** One shadow tone inside each puff circle, offset (dx, dy) of its radius, COLOUR only. */
    private static void puffShade(ComicInk ink, float[] c, int n, float dx, float dy, float k, int colour) {
        ink.begin();
        for (int i = 0; i < n; i++) {
            float r = c[3 * i + 2];
            addCircle(ink, c[3 * i] + dx * r, c[3 * i + 1] + dy * r, r * k);
        }
        ink.colourFill(colour);
    }

    /** A soft light: five stacked ovals, COLOUR only. {@code strength} is the centre's alpha. */
    private static void glow(ComicInk ink, float cx, float cy, float rx, float ry, int colour, int strength) {
        float a = 1f - (float) Math.pow(1f - Math.min(250, strength) / 255f, 1f / 5f);
        int ai = Math.max(1, Math.round(a * 255));
        for (int k = 5; k >= 1; k--) {
            float f = (float) Math.sqrt(k / 5f);
            ink.begin();
            addOval(ink, cx - rx * f, cy - ry * f, cx + rx * f, cy + ry * f);
            ink.colourFill(alpha(colour, ai));
        }
    }

    /**
     * A palette pick that stays the same in every panel of this issue's place. {@code perPanel} is a
     * rand() draw made anyway (so passes stay in step); it only chooses among a stable few.
     */
    private static int placeIndex(ComicInk ink, int salt, int perPanel, int n, int spread) {
        int base = (int) (ink.place(salt) * n);
        int step = 1 + (int) (ink.place(salt + 1000) * (n - 1));
        if (n % step == 0 && step > 1) {
            step = 1;
        }
        return (base + (perPanel % spread) * step) % n;
    }

    /** One stable pick from {@code n} options for this issue's place. */
    private static int placePick(ComicInk ink, int salt, int n) {
        return Math.min(n - 1, (int) (ink.place(salt) * n));
    }

    /** Remembers a row of buildings so their reflections can be drawn after the water. */
    private static final class Row {
        final float[] x;
        final float[] wd;
        final float[] ht;
        final int[] col;
        int n;

        Row(int cap) {
            x = new float[cap];
            wd = new float[cap];
            ht = new float[cap];
            col = new int[cap];
        }

        boolean full() {
            return n >= x.length;
        }

        void add(float x0, float w0, float h0, int c) {
            if (n < x.length) {
                x[n] = x0;
                wd[n] = w0;
                ht[n] = h0;
                col[n] = c;
                n++;
            }
        }
    }

    /* ================================================================ sky */

    /** {top, middle (0 = none), bottom} for the sky at this time and weather. */
    private static int[] skyStops(ComicInk ink) {
        boolean storm = "storm".equals(ink.weather);
        boolean grey = !storm && !clearSky(ink);
        if (ink.isNight()) {
            if (storm) {
                return new int[]{0xFF0C0F18, 0, 0xFF282E3E};
            }
            return grey ? new int[]{0xFF151B2B, 0, 0xFF3B4559} : new int[]{0xFF081030, 0, 0xFF2E4676};
        }
        if (ink.isDusk()) {
            if (storm) {
                return new int[]{0xFF2B2940, 0, 0xFF6E5468};
            }
            return grey ? new int[]{0xFF4D4868, 0, 0xFFB89096} : new int[]{0xFF34407E, 0xFFD0708C, 0xFFFBBE6E};
        }
        if (storm) {
            return new int[]{0xFF4C5666, 0, 0xFF98A2AE};
        }
        return grey ? new int[]{0xFF8F9CAB, 0, 0xFFD6DCE2} : new int[]{0xFF4A9EDC, 0xFF86C3EC, 0xFFD8EFF8};
    }

    /** The sky colour at the horizon: distant things fade toward it. */
    private static int skyLow(ComicInk ink) {
        return skyStops(ink)[2];
    }

    private static void sky(ComicInk ink, float top, float bottom) {
        int[] c = skyStops(ink);
        if (c[1] != 0) {
            float mid = top + (bottom - top) * 0.5f;
            ink.begin();
            addRect(ink, -4, top - 4, ink.w + 4, mid + 1);
            ink.gradient(c[0], c[1], top, mid);
            ink.begin();
            addRect(ink, -4, mid, ink.w + 4, bottom);
            ink.gradient(c[1], c[2], mid, bottom);
        } else {
            ink.begin();
            addRect(ink, -4, top - 4, ink.w + 4, bottom);
            ink.gradient(c[0], c[2], top, bottom);
        }
    }

    /** Sun or moon above {@code horizon}. Returns {x, y, r, kind}: 0 hidden, 1 sun, 2 low sun, 3 moon. */
    private static float[] celestial(ComicInk ink, float horizon) {
        float x = ink.rand(0.1f, 0.9f) * ink.w;
        float ry = ink.rand();
        float rk = ink.rand();
        float u = ink.u;
        float z = zoom(ink);
        if (wet(ink) || snowy(ink)) {
            return new float[]{x, 0, 0, 0};
        }
        boolean fog = "fog".equals(ink.weather);
        if (ink.isNight()) {
            float r = 10.5f * u * (float) Math.sqrt(z);
            float y = horizon * (0.28f + 0.3f * ry);
            glow(ink, x, y, r * 3.6f, r * 3.6f, 0xFFDCE6FF, fog ? 40 : 80);
            moon(ink, x, y, r, rk);
            return new float[]{x, y, r, 3};
        }
        if (ink.isDusk()) {
            float r = 24f * u * (float) Math.pow(z, 0.75);
            float y = horizon - r * (0.05f + 0.5f * ry);
            glow(ink, x, y, r * 5f, r * 3.2f, 0xFFFFB45C, fog ? 70 : 150);
            disc(ink, x, y, r, 0xFFFFD677, 0);
            ink.lineOnly(1.3f, 0xFFE88A3A);
            return new float[]{x, y, r, 2};
        }
        float r = 12f * u * (float) Math.sqrt(z);
        float y = horizon * (0.36f + 0.24f * ry);
        glow(ink, x, y, r * 3.4f, r * 3.4f, WHITE, fog ? 60 : 140);
        disc(ink, x, y, r, 0xFFFFF7D2, 0);
        ink.lineOnly(1.2f, 0xFFF2BE4A);
        return new float[]{x, y, r, 1};
    }

    private static void moon(ComicInk ink, float x, float y, float r, float rk) {
        int col = 0xFFF4F0D8;
        int line = 0xFFB4AE94;
        if (rk < 0.45f) {
            float s = rk < 0.22f ? 1f : -1f;
            float k = 0.5523f;
            ink.begin();
            ink.moveTo(x, y - r);
            ink.cubicTo(x + s * r * k, y - r, x + s * r, y - r * k, x + s * r, y);
            ink.cubicTo(x + s * r, y + r * k, x + s * r * k, y + r, x, y + r);
            float ix = 0.42f * r;
            ink.cubicTo(x + s * ix * k, y + r, x + s * ix, y + r * k, x + s * ix, y);
            ink.cubicTo(x + s * ix, y - r * k, x + s * ix * k, y - r, x, y - r);
            ink.close();
            ink.fillOnly(col);
            ink.lineOnly(1.2f, line);
        } else {
            disc(ink, x, y, r, col, 0);
            ink.lineOnly(1.2f, line);
            ink.begin();
            addCircle(ink, x - r * 0.3f, y - r * 0.18f, r * 0.22f);
            addCircle(ink, x + r * 0.28f, y + r * 0.3f, r * 0.16f);
            addCircle(ink, x + r * 0.12f, y - r * 0.5f, r * 0.1f);
            ink.colourFill(0xFFDCD5BA);
        }
    }

    /** Stars: a loose cluster plus a scatter, thinner toward the horizon. COLOUR only. */
    private static void stars(ComicInk ink, float bottom, int n) {
        float cx = ink.rand() * ink.w;
        float cy = ink.rand(0.15f, 0.6f) * bottom;
        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] rs = new float[n];
        for (int i = 0; i < n; i++) {
            float a = ink.rand();
            float b = ink.rand();
            float c = ink.rand();
            float d = ink.rand();
            if (a < 0.3f) {
                xs[i] = cx + (b - 0.5f) * ink.w * 0.4f;
                ys[i] = cy + (c - 0.5f) * bottom * 0.45f;
            } else {
                xs[i] = b * ink.w;
                ys[i] = c * c * bottom * 0.95f;
            }
            rs[i] = ink.u * (0.45f + 1.1f * d * d * d);
        }
        ink.begin();
        for (int i = 0; i < n; i++) {
            addCircle(ink, xs[i], ys[i], rs[i]);
        }
        ink.colourFill(alpha(WHITE, 225));
        ink.begin();
        for (int i = 0; i < n; i++) {
            if (rs[i] > ink.u * 1.05f) {
                float s = rs[i] * 3.2f;
                float x = xs[i];
                float y = ys[i];
                ink.moveTo(x, y - s);
                ink.quadTo(x, y, x + s, y);
                ink.quadTo(x, y, x, y + s);
                ink.quadTo(x, y, x - s, y);
                ink.quadTo(x, y, x, y - s);
                ink.close();
            }
        }
        ink.colourFill(0xFFFFF4CF);
    }

    private static int[] cloudColours(ComicInk ink) {
        boolean storm = "storm".equals(ink.weather);
        boolean grey = !storm && !clearSky(ink);
        if (ink.isNight()) {
            return storm ? new int[]{0xFF2A3040, 0xFF1C212E} : grey ? new int[]{0xFF3E475C, 0xFF2D3446}
                    : new int[]{0xFF34456E, 0xFF25335A};
        }
        if (ink.isDusk()) {
            return storm ? new int[]{0xFF5A4A62, 0xFF3E3349} : grey ? new int[]{0xFFB59AA6, 0xFF8C7488}
                    : new int[]{0xFFFBB596, 0xFFB4708F};
        }
        return storm ? new int[]{0xFF6D7686, 0xFF4E5666} : grey ? new int[]{0xFFE6EAEE, 0xFFB7C0CB}
                : new int[]{0xFFFFFFFF, 0xFFCFE2F1};
    }

    /**
     * A cumulus: a flattened oval for the base, a row of puffs on it and one or two on top. The whole
     * silhouette is the shadow tone; the lit body is each puff again, nudged up and shrunk, so the
     * shadow shows as a scalloped band along the underside rather than a cut.
     */
    private static void cloud(ComicInk ink, float cx, float base, float cw, float ch, int fill, int shadow) {
        int n = 3 + ink.randInt(3);
        int top = 1 + ink.randInt(2);
        int m = n + top;
        float[] c = new float[m * 3];
        float bh = ch * ink.rand(0.32f, 0.42f);
        for (int i = 0; i < n; i++) {
            float t = (i + 0.5f + ink.rand(-0.18f, 0.18f)) / n;
            float bulge = (float) Math.sin(Math.PI * t);
            float r = ch * ink.rand(0.3f, 0.42f) * (0.7f + 0.55f * bulge);
            r = Math.max(r, cw / n * 0.55f);
            c[3 * i] = cx - cw / 2 + cw * (0.08f + 0.84f * t);
            c[3 * i + 1] = base - r - bh * ink.rand(0.08f, 0.3f);
            c[3 * i + 2] = r;
        }
        for (int i = n; i < m; i++) {
            float r = ch * ink.rand(0.36f, 0.52f);
            c[3 * i] = cx + ink.rand(-0.22f, 0.22f) * cw;
            c[3 * i + 1] = base - ch + r;
            c[3 * i + 2] = r;
        }
        float bl = c[0] - c[2] * 0.8f;
        float br = c[3 * (n - 1)] + c[3 * (n - 1) + 2] * 0.8f;
        int line = mix(shadow, ink.ink, 0.35f);
        ink.begin();
        for (int i = 0; i < m; i++) {
            addCircle(ink, c[3 * i], c[3 * i + 1], c[3 * i + 2]);
        }
        addOval(ink, bl, base - bh, br, base);
        ink.lineOnly(2.4f, line);
        ink.fillOnly(fill);
        ink.begin();
        addOval(ink, bl, base - bh, br, base);
        ink.colourFill(shadow);
        ink.begin();
        for (int i = 0; i < n; i++) {
            float r = c[3 * i + 2];
            addCircle(ink, c[3 * i], c[3 * i + 1] - r * 0.16f, r * 0.86f);
        }
        ink.colourFill(fill);
    }

    /** Stars at night, clouds by weather. Clouds sit between 30% and 85% of {@code horizon}. */
    private static void skyDetail(ComicInk ink, float horizon, int clouds) {
        boolean clear = clearSky(ink);
        if (ink.isNight() && (clear || "fog".equals(ink.weather))) {
            stars(ink, horizon, isClose(ink) ? 40 : 70);
        } else if (ink.isDusk() && clear) {
            stars(ink, horizon * 0.3f, 8);
        }
        int n = clouds + (clear ? 0 : 2) + ("storm".equals(ink.weather) ? 1 : 0);
        int[] cc = cloudColours(ink);
        float z = zoom(ink);
        for (int i = 0; i < n; i++) {
            float cw = ink.rand(80f, 170f) * ink.u * (float) Math.sqrt(z) * (clear ? 1f : 1.5f);
            float ch = cw * ink.rand(0.3f, 0.42f);
            float cx = ink.rand(-0.05f, 1.05f) * ink.w;
            float base = horizon * ink.rand(0.32f, 0.85f);
            if (!clear) {
                base = horizon * ink.rand(0.2f, 0.6f);
            }
            if (ink.isDusk() && clear) {
                ch *= 0.7f;
            }
            cloud(ink, cx, base, cw, ch, cc[0], cc[1]);
        }
    }

    /** A wash of fog over the far distance, drawn between the far and near layers. */
    private static void mist(ComicInk ink, float top, float bottom) {
        if (!"fog".equals(ink.weather)) {
            return;
        }
        int fc = fogColour(ink);
        tint(ink, -4, top, ink.w + 4, bottom, alpha(fc, 150));
    }

    private static int fogColour(ComicInk ink) {
        return ink.isNight() ? 0xFF5B6884 : ink.isDusk() ? 0xFFE3C4CB : 0xFFEDF1F4;
    }

    /** A few far birds: little "m" marks in a loose flock. */
    private static void birds(ComicInk ink, float horizon, int n) {
        float z = (float) Math.sqrt(zoom(ink));
        float cx = ink.rand(0.15f, 0.85f) * ink.w;
        float cy = horizon * ink.rand(0.45f, 0.8f);
        ink.begin();
        for (int i = 0; i < n; i++) {
            float x = cx + ink.rand(-60f, 60f) * ink.u * z;
            float y = cy + ink.rand(-18f, 18f) * ink.u * z;
            float s = ink.rand(3.5f, 6.5f) * ink.u * z;
            ink.moveTo(x - s, y - s * 0.1f);
            ink.quadTo(x - s * 0.5f, y - s * 0.75f, x, y);
            ink.quadTo(x + s * 0.5f, y - s * 0.75f, x + s, y - s * 0.1f);
        }
        ink.lineOnly(1.2f, 0xFF3A4150);
    }

    /* ================================================================ land shapes */

    /** A skyline of hills or peaks as x,y pairs from x0 to x1, by midpoint displacement. */
    private static float[] ridge(ComicInk ink, float x0, float x1, int coarse, float yHigh, float yLow,
                                 int levels, float rough) {
        float[] p = new float[(coarse + 1) * 2];
        for (int i = 0; i <= coarse; i++) {
            float t = i / (float) coarse;
            if (i > 0 && i < coarse) {
                t += ink.rand(-0.3f, 0.3f) / coarse;
            }
            p[2 * i] = x0 + (x1 - x0) * t;
            p[2 * i + 1] = ink.rand(yHigh, yLow);
        }
        for (int l = 0; l < levels; l++) {
            int m = p.length / 2;
            float[] q = new float[(2 * m - 1) * 2];
            for (int i = 0; i < m; i++) {
                q[4 * i] = p[2 * i];
                q[4 * i + 1] = p[2 * i + 1];
                if (i < m - 1) {
                    float dx = p[2 * i + 2] - p[2 * i];
                    q[4 * i + 2] = p[2 * i] + dx * ink.rand(0.38f, 0.62f);
                    q[4 * i + 3] = (p[2 * i + 1] + p[2 * i + 3]) / 2f + ink.rand(-1f, 1f) * rough * dx;
                }
            }
            p = q;
        }
        return p;
    }

    private static void ridgePath(ComicInk ink, float[] p, float bottom, boolean smooth, boolean closed) {
        int m = p.length / 2;
        ink.begin();
        if (closed) {
            ink.moveTo(p[0], bottom);
            ink.lineTo(p[0], p[1]);
        } else {
            ink.moveTo(p[0], p[1]);
        }
        if (smooth) {
            for (int i = 1; i < m; i++) {
                float mx = (p[2 * i - 2] + p[2 * i]) / 2f;
                float my = (p[2 * i - 1] + p[2 * i + 1]) / 2f;
                ink.quadTo(p[2 * i - 2], p[2 * i - 1], mx, my);
            }
            ink.lineTo(p[2 * m - 2], p[2 * m - 1]);
        } else {
            for (int i = 1; i < m; i++) {
                ink.lineTo(p[2 * i], p[2 * i + 1]);
            }
        }
        if (closed) {
            ink.lineTo(p[2 * m - 2], bottom);
            ink.close();
        }
    }

    /** Fills a ridge down to {@code bottom} and lines only its crest. */
    private static void hills(ComicInk ink, float[] p, float bottom, int fill, float weight, boolean smooth) {
        ridgePath(ink, p, bottom, smooth, true);
        ink.fillOnly(fill);
        if (weight > 0) {
            ridgePath(ink, p, bottom, smooth, false);
            edge(ink, weight, fill);
        }
    }

    /** The ridge mirrored about {@code axis}, as a translucent reflection. COLOUR only. */
    private static void ridgeReflection(ComicInk ink, float[] p, float axis, int colour, float squash) {
        float[] q = new float[p.length];
        for (int i = 0; i < p.length; i += 2) {
            q[i] = p[i];
            q[i + 1] = axis + (axis - p[i + 1]) * squash;
        }
        ridgePath(ink, q, axis, false, true);
        ink.colourFill(colour);
    }

    /**
     * A band of overlapping circles along {@code base}, filled down to {@code bottom}: a treeline,
     * a hedge, a cloud bank. One outer outline; {@code shadow} (if not 0) shades it below base.
     */
    private static void bumpBand(ComicInk ink, float x0, float x1, float base, float rMin, float rMax,
                                 float bottom, int fill, int shadow, float weight) {
        int cap = 90;
        float[] c = new float[cap * 3];
        int n = 0;
        float x = x0;
        while (x < x1 && n < cap) {
            float r = ink.rand(rMin, rMax);
            c[3 * n] = x + r * 0.4f;
            c[3 * n + 1] = base - r * ink.rand(0.15f, 0.6f);
            c[3 * n + 2] = r;
            n++;
            x += r * ink.rand(0.6f, 1.2f);
        }
        ink.begin();
        for (int i = 0; i < n; i++) {
            addCircle(ink, c[3 * i], c[3 * i + 1], c[3 * i + 2]);
        }
        addRect(ink, x0 - 10, base, x1 + 10, bottom);
        if (weight > 0) {
            ink.lineOnly(weight * 2f, hold(ink, fill));
        }
        ink.fillOnly(fill);
        if (shadow != 0) {
            ink.begin();
            addRect(ink, x0 - 10, base, x1 + 10, bottom);
            ink.colourFill(shadow);
            ink.begin();
            for (int i = 0; i < n; i++) {
                float r = c[3 * i + 2];
                addCircle(ink, c[3 * i] - r * 0.05f, c[3 * i + 1] - r * 0.16f, r * 0.86f);
            }
            ink.colourFill(fill);
        }
    }

    /** A tiered pine: tips jittered so a stand of them never looks stamped. */
    private static void conifer(ComicInk ink, float x, float base, float ht, int col, float weight) {
        float wd = ht * ink.rand(0.34f, 0.46f);
        int tiers = 3 + ink.randInt(2);
        float trunkH = ht * 0.09f;
        float[] ty = new float[tiers];
        float[] tw = new float[tiers];
        for (int k = 0; k < tiers; k++) {
            float f = (k + 1f) / tiers;
            ty[k] = base - ht + (ht - trunkH) * f * ink.rand(0.93f, 1f);
            tw[k] = wd / 2 * (0.38f + 0.62f * f) * ink.rand(0.85f, 1.1f);
        }
        float bw = Math.max(ink.u * 0.8f, wd * 0.07f);
        box(ink, x - bw, ty[tiers - 1] - trunkH, x + bw, base, ink.lit(0xFF6B4A33), weight * 0.8f);
        float top = x + ink.rand(-0.02f, 0.02f) * wd;
        ink.begin();
        ink.moveTo(top, base - ht);
        for (int k = 0; k < tiers; k++) {
            ink.lineTo(x + tw[k], ty[k]);
            if (k < tiers - 1) {
                ink.lineTo(x + tw[k] * 0.42f, ty[k] - ht * 0.035f);
            }
        }
        ink.lineTo(x - tw[tiers - 1], ty[tiers - 1]);
        for (int k = tiers - 2; k >= 0; k--) {
            ink.lineTo(x - tw[k] * 0.42f, ty[k] - ht * 0.035f);
            ink.lineTo(x - tw[k], ty[k]);
        }
        ink.close();
        shapeH(ink, col, weight);
        ink.begin();
        ink.moveTo(top, base - ht);
        for (int k = 0; k < tiers; k++) {
            ink.lineTo(x + tw[k], ty[k]);
            if (k < tiers - 1) {
                ink.lineTo(x + tw[k] * 0.42f, ty[k] - ht * 0.035f);
            }
        }
        ink.lineTo(x + tw[0] * 0.1f, ty[tiers - 1]);
        ink.close();
        ink.colourFill(alpha(0xFF0B1A24, 55));
        if (snowy(ink)) {
            ink.begin();
            for (int k = 0; k < tiers; k++) {
                float y0 = k == 0 ? base - ht : ty[k - 1] - ht * 0.035f;
                float x0 = k == 0 ? top : x;
                float hw = k == 0 ? 0 : tw[k - 1] * 0.42f;
                ink.moveTo(x0 - hw, y0);
                ink.lineTo(x0 + hw, y0);
                ink.lineTo(x + tw[k] * 0.55f, y0 + (ty[k] - y0) * 0.45f);
                ink.lineTo(x - tw[k] * 0.55f, y0 + (ty[k] - y0) * 0.45f);
                ink.close();
            }
            ink.colourFill(alpha(0xFFF4F7FB, 230));
        }
    }

    /** A broadleaf tree: trunk and a puffy canopy with one shadow tone and a highlight. */
    private static void roundTree(ComicInk ink, float x, float base, float ht, int leaf, float weight) {
        int bark = ink.lit(0xFF6E4B34);
        float tw = ht * 0.045f;
        polyH(ink, bark, weight, x - tw * 1.4f, base, x - tw * 0.8f, base - ht * 0.55f,
                x + tw * 0.8f, base - ht * 0.55f, x + tw * 1.4f, base);
        float cr = ht * 0.25f;
        float cy = base - ht + cr * 1.25f;
        int n = 5;
        float[] c = new float[n * 3];
        c[0] = x + ink.rand(-0.1f, 0.1f) * cr;
        c[1] = cy - cr * 0.25f;
        c[2] = cr * ink.rand(0.85f, 1f);
        for (int i = 1; i < n; i++) {
            double a = Math.PI * (0.9f + 1.2f * (i - 1) / (n - 2f)) + ink.rand(-0.3f, 0.3f);
            float d = cr * ink.rand(0.55f, 0.8f);
            c[3 * i] = x + (float) Math.cos(a) * d * 1.15f;
            c[3 * i + 1] = cy + (float) Math.sin(a) * d * 0.7f + cr * 0.15f;
            c[3 * i + 2] = cr * ink.rand(0.55f, 0.75f);
        }
        puff(ink, c, n, leaf, weight);
        puffShade(ink, c, n, 0.18f, 0.2f, 0.72f, alpha(0xFF0B2A1A, 50));
        if (isDay(ink)) {
            puffShade(ink, c, 1, -0.3f, -0.35f, 0.34f, alpha(WHITE, 30));
        }
        if (snowy(ink)) {
            puffShade(ink, c, n, 0f, -0.45f, 0.5f, alpha(0xFFF4F7FB, 200));
        }
    }

    /** Grass tufts: little fans of strokes, clustered. */
    private static void tufts(ComicInk ink, float y0, float y1, int n, int colourOf, float scale) {
        float u = ink.u;
        float cx = ink.rand() * ink.w;
        ink.begin();
        for (int i = 0; i < n; i++) {
            float x = ink.rand() < 0.4f ? cx + ink.rand(-90f, 90f) * u : ink.rand() * ink.w;
            float y = y0 + (y1 - y0) * ink.rand();
            float d = (y - y0) / Math.max(1f, y1 - y0);
            float s = (2.5f + 5f * d) * u * scale;
            ink.moveTo(x - s * 0.8f, y - s * 1.4f);
            ink.quadTo(x - s * 0.3f, y - s * 0.4f, x, y);
            ink.moveTo(x + ink.rand(-0.2f, 0.2f) * s, y - s * 2f);
            ink.lineTo(x, y);
            ink.moveTo(x + s * 0.9f, y - s * 1.2f);
            ink.quadTo(x + s * 0.3f, y - s * 0.4f, x, y);
        }
        edge(ink, 1f, colourOf);
    }

    /* ================================================================ water */

    /** {far, near} water: kind 0 sea, 1 harbour, 2 river, 3 lake. */
    private static int[] waterColours(ComicInk ink, int kind) {
        int far;
        int near;
        if (ink.isNight()) {
            far = 0xFF2F4A72;
            near = 0xFF122444;
        } else if (ink.isDusk()) {
            far = 0xFFE3A38C;
            near = 0xFF394571;
        } else {
            far = 0xFF8ACCDC;
            near = 0xFF1D6A9B;
        }
        int t = kind == 1 ? 0xFF2F7F78 : kind == 2 ? 0xFF4F7F5A : kind == 3 ? 0xFF2D6E8E : 0;
        if (t != 0) {
            near = mix(near, ink.lit(t), 0.45f);
            far = mix(far, ink.lit(mix(t, WHITE, 0.5f)), 0.3f);
        }
        if (!clearSky(ink)) {
            int s = skyLow(ink);
            far = mix(far, s, 0.55f);
            near = mix(near, shade(s, -0.55f), 0.35f);
        }
        return new int[]{far, near};
    }

    private static void waterBody(ComicInk ink, float top, float bottom, int far, int near) {
        ink.begin();
        addRect(ink, -4, top, ink.w + 4, bottom + 4);
        ink.gradient(far, near, top, bottom);
        ink.begin();
        ink.moveTo(-4, top);
        ink.lineTo(ink.w + 4, top);
        edge(ink, 1.3f, far);
    }

    /** Short ripple strokes, small and dense near the horizon, longer near the viewer. */
    private static void ripples(ComicInk ink, float top, float bottom, int n, int far, int near) {
        float z = (float) Math.sqrt(zoom(ink));
        float u = ink.u;
        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] ls = new float[n];
        int[] kind = new int[n];
        for (int i = 0; i < n; i++) {
            float t = ink.rand();
            float d = t * t;
            ys[i] = top + 2 * u + (bottom - top) * d;
            xs[i] = ink.rand() * ink.w;
            ls[i] = (4f + 46f * d) * u * z * ink.rand(0.6f, 1.3f);
            float k = ink.rand();
            kind[i] = k < 0.45f ? 0 : k < 0.86f ? 1 : (d > 0.12f ? 2 : 1);
        }
        for (int pass = 0; pass < 3; pass++) {
            ink.begin();
            for (int i = 0; i < n; i++) {
                if (kind[i] == pass) {
                    float l = ls[i];
                    ink.moveTo(xs[i] - l / 2, ys[i]);
                    ink.quadTo(xs[i], ys[i] - l * 0.07f, xs[i] + l / 2, ys[i]);
                }
            }
            if (pass == 0) {
                ink.colourLine(1.3f * z, alpha(mix(far, WHITE, 0.5f), 210));
            } else if (pass == 1) {
                ink.colourLine(1.2f * z, alpha(shade(near, -0.3f), 200));
            } else {
                ink.lineOnly(0.9f * z, hold(ink, near));
            }
        }
    }

    /** One wind-driven crest: a long low back rising to a crest, then a short steep front. */
    private static void crestPath(ComicInk ink, float x, float y, float l, float c) {
        ink.moveTo(x - l / 2, y);
        ink.cubicTo(x - 0.25f * l, y + 0.02f * l, x - 0.06f * l, y - 0.1f * l * c, x + 0.12f * l, y - 0.1f * l * c);
        ink.quadTo(x + 0.25f * l, y - 0.095f * l * c, x + 0.3f * l, y - 0.01f * l * c);
    }

    /** Wave crests: a darker face under each, an inked crest on the nearer ones, foam on top. */
    private static void waves(ComicInk ink, float top, float bottom, int n, int far, int near, float chop) {
        float z = (float) Math.pow(zoom(ink), 0.6);
        float u = ink.u;
        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] ls = new float[n];
        float[] ds = new float[n];
        for (int i = 0; i < n; i++) {
            float t = ink.rand();
            float d = 0.03f + 0.97f * t * t;
            ds[i] = d;
            ys[i] = top + (bottom - top) * d;
            xs[i] = ink.rand(-0.03f, 1.03f) * ink.w;
            ls[i] = (10f + 95f * d) * u * z * ink.rand(0.65f, 1.35f);
        }
        ink.begin();
        for (int i = 0; i < n; i++) {
            float x = xs[i];
            float y = ys[i];
            float l = ls[i];
            crestPath(ink, x, y, l, chop);
            ink.quadTo(x + 0.34f * l, y + 0.03f * l, x + 0.2f * l, y + 0.045f * l);
            ink.quadTo(x - 0.15f * l, y + 0.05f * l, x - l / 2, y);
            ink.close();
        }
        ink.colourFill(alpha(shade(near, -0.25f), 150));
        for (int b = 0; b < 3; b++) {
            ink.begin();
            for (int i = 0; i < n; i++) {
                float d = ds[i];
                int band = d < 0.12f ? -1 : d < 0.35f ? 0 : d < 0.65f ? 1 : 2;
                if (band == b) {
                    crestPath(ink, xs[i], ys[i], ls[i], chop);
                }
            }
            ink.lineOnly((0.8f + 0.35f * b) * z, hold(ink, near));
        }
        int foam = alpha(mix(far, WHITE, 0.8f), 240);
        ink.begin();
        for (int i = 0; i < n; i++) {
            if (ds[i] > 0.06f) {
                float x = xs[i];
                float y = ys[i];
                float l = ls[i];
                ink.moveTo(x - 0.12f * l, y - 0.075f * l * chop);
                ink.quadTo(x + 0.08f * l, y - 0.125f * l * chop, x + 0.24f * l, y - 0.075f * l * chop);
            }
        }
        ink.colourLine(1.6f * z, foam);
        ink.begin();
        for (int i = 0; i < n; i++) {
            if (ds[i] > 0.3f) {
                float x = xs[i];
                float y = ys[i];
                float l = ls[i];
                int k = 2 + (int) (ds[i] * 3);
                for (int j = 0; j < k; j++) {
                    float fx = x + l * (0.14f + 0.18f * j / k) + ink.rand(-0.02f, 0.02f) * l;
                    float fy = y - l * 0.07f * chop + l * 0.06f * j / k;
                    float fr = l * ink.rand(0.012f, 0.026f);
                    addOval(ink, fx - fr * 1.6f, fy - fr, fx + fr * 1.6f, fy + fr);
                }
            }
        }
        ink.colourFill(foam);
    }

    /** Broad darker swells across the sea, COLOUR only. */
    private static void swell(ComicInk ink, float top, float bottom, int near) {
        float u = ink.u;
        float z = zoom(ink);
        int c = alpha(shade(near, -0.25f), 50);
        for (int k = 0; k < 3; k++) {
            float y = top + (bottom - top) * (0.16f + 0.27f * k + ink.rand(0f, 0.1f));
            float bh = (bottom - top) * ink.rand(0.05f, 0.1f) * (1 + k * 0.5f);
            ink.begin();
            ink.moveTo(-4, y);
            float x = -4;
            while (x < ink.w + 4) {
                float seg = ink.rand(60f, 140f) * u * z * (1 + k * 0.4f);
                ink.quadTo(x + seg / 2, y - ink.rand(-1f, 1f) * bh * 0.5f, x + seg, y);
                x += seg;
            }
            ink.lineTo(x, y + bh);
            while (x > -4) {
                float seg = ink.rand(60f, 140f) * u * z * (1 + k * 0.4f);
                ink.quadTo(x - seg / 2, y + bh + ink.rand(-1f, 1f) * bh * 0.5f, x - seg, y + bh);
                x -= seg;
            }
            ink.close();
            ink.colourFill(c);
        }
    }

    /** The sun's or moon's road on the water: broken dashes, wider toward the viewer. */
    private static void glitter(ComicInk ink, float[] sun, float top, float bottom) {
        if (sun[3] == 0) {
            return;
        }
        int col = sun[3] == 1 ? alpha(WHITE, 215) : sun[3] == 2 ? 0xFFFFD27A : alpha(0xFFF1EED6, 215);
        float x = sun[0];
        float r = Math.max(sun[2], 8 * ink.u);
        if (sun[3] == 2) {
            glow(ink, x, top + 4 * ink.u, r * 4f, r * 0.9f, 0xFFFFB45C, 90);
        }
        int n = 16;
        ink.begin();
        for (int k = 0; k < n; k++) {
            float t = (k + ink.rand(0f, 0.8f)) / n;
            float y = top + 2 * ink.u + (bottom - top) * t * t * 0.9f;
            float half = r * (0.5f + 1.6f * t) * ink.rand(0.4f, 1.2f);
            float off = ink.rand(-0.4f, 0.4f) * r * (1 + t);
            float th = ink.u * (0.9f + 2.2f * t);
            addRect(ink, x + off - half, y, x + off + half, y + th);
        }
        ink.colourFill(col);
    }

    /** Reeds and a cattail or two, rooted on {@code base}. */
    private static void reeds(ComicInk ink, float x, float base, float ht, int n) {
        int green = frost(ink, ink.lit(0xFF5E8C46), 0.4f);
        ink.begin();
        float[] tips = new float[n * 2];
        for (int i = 0; i < n; i++) {
            float bx = x + ink.rand(-0.35f, 0.35f) * ht;
            float hh = ht * ink.rand(0.55f, 1f);
            float lean = ink.rand(-0.3f, 0.3f) * hh;
            ink.moveTo(bx, base);
            ink.quadTo(bx + lean * 0.2f, base - hh * 0.6f, bx + lean, base - hh);
            tips[2 * i] = bx + lean;
            tips[2 * i + 1] = base - hh;
        }
        ink.lineOnly(1.6f * (float) Math.sqrt(zoom(ink)), hold(ink, green));
        ink.begin();
        for (int i = 0; i < n; i += 3) {
            float tx = tips[2 * i];
            float ty = tips[2 * i + 1];
            float s = ht * 0.05f;
            addOval(ink, tx - s * 0.5f, ty + s * 0.6f, tx + s * 0.5f, ty + s * 3.2f);
        }
        shapeH(ink, ink.lit(0xFF7A4A2E), 1f);
    }

    /* ================================================================ sea */

    private static void sea(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float hz = ink.horizonY();
        sky(ink, 0, hz + 2 * ink.u);
        float[] sun = celestial(ink, hz);
        skyDetail(ink, hz, 1 + ink.randInt(3));
        float pick = ink.rand();
        float fx = ink.rand(0.08f, 0.92f) * w;
        if (pick < 0.32f) {
            island(ink, fx, hz);
        } else if (pick < 0.55f) {
            farShip(ink, fx, hz);
        }
        mist(ink, 0, hz);
        int[] wc = waterColours(ink, 0);
        waterBody(ink, hz, h, wc[0], wc[1]);
        glitter(ink, sun, hz, h);
        swell(ink, hz, h, wc[1]);
        waves(ink, hz, h, isClose(ink) ? 24 : 44, wc[0], wc[1], 1.15f);
        if (!ink.isNight() && clearSky(ink)) {
            birds(ink, hz, ink.randInt(4));
        }
    }

    private static void island(ComicInk ink, float x, float hz) {
        float u = ink.u;
        float z = zoom(ink);
        float wd = ink.rand(70f, 160f) * u * z;
        float ht = wd * ink.rand(0.12f, 0.22f);
        float peak = ink.rand(-0.2f, 0.2f);
        int col = frost(ink, mix(ink.lit(0xFF6E9C78), skyLow(ink), 0.4f), 0.5f);
        ink.begin();
        ink.moveTo(x - wd / 2, hz + u);
        ink.cubicTo(x - wd * 0.32f, hz - ht * 0.5f, x + wd * (peak - 0.2f), hz - ht, x + wd * peak, hz - ht);
        ink.cubicTo(x + wd * (peak + 0.2f), hz - ht, x + wd * 0.3f, hz - ht * 0.45f, x + wd / 2, hz + u);
        ink.close();
        shapeH(ink, col, 1.2f);
        if (ink.rand() < 0.6f) {
            palm(ink, x + wd * peak, hz - ht + u, ht * 1.6f, ink.rand(-0.5f, 0.5f), col);
        }
    }

    private static void farShip(ComicInk ink, float x, float hz) {
        float u = ink.u;
        float z = zoom(ink);
        float l = ink.rand(40f, 70f) * u * z;
        float hh = l * 0.12f;
        boolean flip = ink.rand() < 0.5f;
        float d = flip ? -1 : 1;
        int col = mix(ink.lit(0xFF59626E), skyLow(ink), 0.45f);
        polyH(ink, col, 1.1f, x - d * l / 2, hz - hh, x + d * l / 2, hz - hh * 1.3f, x + d * l * 0.42f, hz,
                x - d * l * 0.45f, hz);
        polyH(ink, mix(col, WHITE, 0.25f), 1.1f, x - d * l * 0.4f, hz - hh, x - d * l * 0.4f, hz - hh * 2.4f,
                x - d * l * 0.15f, hz - hh * 2.4f, x - d * l * 0.15f, hz - hh);
        polyH(ink, col, 1.1f, x - d * l * 0.32f, hz - hh * 2.4f, x - d * l * 0.3f, hz - hh * 3.4f,
                x - d * l * 0.22f, hz - hh * 3.4f, x - d * l * 0.22f, hz - hh * 2.4f);
    }

    private static void palm(ComicInk ink, float x, float base, float ht, float lean, int tintTo) {
        int bark = mix(frost(ink, ink.lit(0xFF9C7A52), 0.2f), tintTo, tintTo == 0 ? 0 : 0.4f);
        int leaf = mix(frost(ink, ink.lit(0xFF4F9A4A), 0.45f), tintTo, tintTo == 0 ? 0 : 0.4f);
        float tx = x + lean * ht * 0.4f;
        float ty = base - ht;
        float tw = ht * 0.035f;
        float cx = x + lean * ht * 0.05f;
        ink.begin();
        ink.moveTo(x - tw * 1.4f, base);
        ink.quadTo(cx - tw, base - ht * 0.6f, tx - tw * 0.7f, ty);
        ink.lineTo(tx + tw * 0.7f, ty);
        ink.quadTo(cx + tw, base - ht * 0.6f, x + tw * 1.4f, base);
        ink.close();
        shapeH(ink, bark, 1.4f);
        ink.begin();
        for (int k = 1; k < 7; k++) {
            float f = k / 7f;
            float yy = base - ht * f;
            float xx = x + (tx - x) * f * f + (cx - x) * 2 * f * (1 - f) * 0.5f;
            float hw = tw * (1.4f - 0.7f * f);
            ink.moveTo(xx - hw, yy + hw * 0.2f);
            ink.quadTo(xx, yy - hw * 0.5f, xx + hw, yy + hw * 0.2f);
        }
        edge(ink, 0.8f, bark);
        int n = 8;
        int steps = 9;
        float[] up = new float[(steps + 1) * 2];
        float[] dn = new float[(steps + 1) * 2];
        float[] mid = new float[(steps + 1) * 2];
        for (int k = 0; k < n; k++) {
            double th = Math.PI * (k + ink.rand(0.15f, 0.85f)) / n;
            float l = ht * ink.rand(0.42f, 0.58f);
            float ca = (float) Math.cos(th);
            float sa = (float) Math.sin(th);
            float p1x = tx + ca * l * 0.5f;
            float p1y = ty - l * (0.18f + 0.3f * sa);
            float p2x = tx + ca * l;
            float p2y = ty - sa * l * 0.28f + l * ink.rand(0.25f, 0.45f);
            float wmax = l * ink.rand(0.1f, 0.13f);
            for (int s = 0; s <= steps; s++) {
                float t = s / (float) steps;
                float mt = 1 - t;
                float bx = mt * mt * tx + 2 * mt * t * p1x + t * t * p2x;
                float by = mt * mt * ty + 2 * mt * t * p1y + t * t * p2y;
                float dx = 2 * mt * (p1x - tx) + 2 * t * (p2x - p1x);
                float dy = 2 * mt * (p1y - ty) + 2 * t * (p2y - p1y);
                float len = (float) Math.sqrt(dx * dx + dy * dy) + 0.001f;
                float nx = -dy / len;
                float ny = dx / len;
                if (ny > 0) {
                    nx = -nx;
                    ny = -ny;
                }
                float wd = wmax * (float) Math.pow(Math.sin(Math.PI * Math.min(1f, t * 1.15f)), 0.6) + 0.001f;
                float notch = (s % 2 == 1) ? 0.35f : 1.15f;
                mid[2 * s] = bx;
                mid[2 * s + 1] = by;
                up[2 * s] = bx + nx * wd * 0.75f;
                up[2 * s + 1] = by + ny * wd * 0.75f;
                dn[2 * s] = bx - nx * wd * notch;
                dn[2 * s + 1] = by - ny * wd * notch;
            }
            int col = (k & 1) == 0 ? shade(leaf, -0.1f) : leaf;
            ink.begin();
            ink.moveTo(tx, ty);
            for (int s = 1; s <= steps; s++) {
                ink.lineTo(up[2 * s], up[2 * s + 1]);
            }
            for (int s = steps - 1; s >= 1; s--) {
                ink.lineTo(dn[2 * s], dn[2 * s + 1]);
            }
            ink.close();
            shapeH(ink, col, 1.1f);
            ink.begin();
            ink.moveTo(tx, ty);
            for (int s = 1; s <= steps; s++) {
                ink.lineTo(mid[2 * s], mid[2 * s + 1]);
            }
            for (int s = steps - 1; s >= 1; s--) {
                ink.lineTo(dn[2 * s], dn[2 * s + 1]);
            }
            ink.close();
            ink.colourFill(alpha(0xFF0B2A1A, 55));
            ink.begin();
            ink.moveTo(tx, ty);
            for (int s = 1; s < steps; s++) {
                ink.lineTo(mid[2 * s], mid[2 * s + 1]);
            }
            edge(ink, 0.7f, col);
        }
        ink.begin();
        addCircle(ink, tx - tw * 0.8f, ty + tw * 1.4f, tw * 1.1f);
        addCircle(ink, tx + tw * 0.9f, ty + tw * 1.2f, tw * 1.1f);
        addCircle(ink, tx + tw * 0.1f, ty + tw * 2.1f, tw * 1f);
        shapeH(ink, ink.lit(0xFF6B4A2E), 1f);
    }

    /* ================================================================ harbour */

    private static void harbour(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz + 2 * u);
        float[] sun = celestial(ink, hz);
        skyDetail(ink, hz * 0.85f, 1 + ink.randInt(2));
        int low = skyLow(ink);
        float quay = hz - 2 * u * z;
        int hillC = frost(ink, mix(ink.lit(0xFF79A487), low, 0.45f), 0.6f);
        float[] hp = ridge(ink, -20, w + 20, 3 + ink.randInt(3), quay - 0.2f * h * z, quay - 0.07f * h * z, 2, 0.12f);
        hills(ink, hp, quay + 2 * u, hillC, 1.2f, true);
        mist(ink, 0, quay);
        Row town = town(ink, quay, low);
        int stone = frost(ink, ink.lit(0xFFA59A8B), 0.3f);
        float wt = hz + 5 * u * z;
        box(ink, -4, quay, w + 4, wt, stone, 1.3f);
        ink.begin();
        float jx = ink.rand(10f, 40f) * u * z;
        while (jx < w) {
            ink.moveTo(jx, quay + (wt - quay) * 0.5f);
            ink.lineTo(jx, wt);
            jx += ink.rand(25f, 70f) * u * z;
        }
        ink.moveTo(-4, quay + (wt - quay) * 0.5f);
        ink.lineTo(w + 4, quay + (wt - quay) * 0.5f);
        ink.colourLine(0.9f, shade(stone, -0.25f));
        float edgeY = shoreEdge(ink);
        int[] wc = waterColours(ink, 1);
        waterBody(ink, wt, h, wc[0], wc[1]);
        reflect(ink, town, wt, (edgeY - wt) * 0.45f);
        glitter(ink, sun, wt, edgeY);
        ripples(ink, wt, edgeY, isClose(ink) ? 30 : 55, wc[0], wc[1]);
        int lamps = 2 + ink.randInt(3);
        for (int i = 0; i < lamps; i++) {
            float lx = ink.rand(0.03f, 0.97f) * w;
            lampPost(ink, lx, quay, 24f * u * z, !isDay(ink));
            if (!isDay(ink)) {
                glitterColumn(ink, lx, wt, wt + (h - wt) * 0.35f, 5f * u * z, alpha(LAMP, 200));
            }
        }
        int boats = isWide(ink) ? 1 + ink.randInt(3) : isClose(ink) ? 0 : ink.randInt(2);
        for (int i = 0; i < boats; i++) {
            float y = wt + ink.rand(0.1f, 0.5f) * (edgeY - wt);
            float s = (30f + 0.3f * (y - wt) / u) * u * z;
            float x = ink.rand(0.05f, 0.95f) * w;
            mooredBoat(ink, x, y, s, ink.rand() < 0.6f, BOAT[placePick(ink, 11 + i, BOAT.length)],
                    ink.rand() < 0.5f);
        }
        nearQuay(ink, edgeY, stone);
    }

    private static Row town(ComicInk ink, float base, int low) {
        float u = ink.u;
        float z = zoom(ink);
        Row row = new Row(40);
        float x = -ink.rand(0f, 30f) * u * z;
        while (x < ink.w + 6 && !row.full()) {
            float wd = ink.rand(26f, 58f) * u * z;
            float r = ink.rand();
            float ht = ink.rand(22f, 54f) * u * z;
            int c = mix(ink.lit(HOUSE[placeIndex(ink, 41, ink.randInt(HOUSE.length), HOUSE.length, 5)]), low, 0.15f);
            if (r < 0.1f) {
                x += wd * 0.6f;
                continue;
            }
            if (r > 0.93f) {
                ht *= 1.7f;
            }
            house(ink, x, base, wd, ht, c);
            row.add(x, wd, ht, c);
            x += wd + ink.rand(-2f, 2.5f) * u * z;
        }
        return row;
    }

    private static void house(ComicInk ink, float x, float base, float wd, float ht, int col) {
        float u = ink.u;
        float z = zoom(ink);
        float top = base - ht;
        int roofType = ink.randInt(3);
        float rh = wd * ink.rand(0.3f, 0.5f);
        int roof = frost(ink, ink.lit(ROOF[placeIndex(ink, 42, ink.randInt(ROOF.length), ROOF.length, 2)]), 0.85f);
        ink.begin();
        if (roofType == 2) {
            ink.moveTo(x, base);
            ink.lineTo(x, top);
            ink.cubicTo(x + wd * 0.05f, top - rh * 0.55f, x + wd * 0.32f, top - rh * 0.45f, x + wd * 0.5f, top - rh);
            ink.cubicTo(x + wd * 0.68f, top - rh * 0.45f, x + wd * 0.95f, top - rh * 0.55f, x + wd, top);
            ink.lineTo(x + wd, base);
            ink.close();
        } else {
            addRect(ink, x, top, x + wd, base);
        }
        shapeH(ink, col, 1.3f);
        tint(ink, x + wd * 0.8f, top, x + wd, base, alpha(0xFF241A3A, 36));
        if (roofType == 0) {
            polyH(ink, roof, 1.3f, x - 2 * u * z, top + u, x + wd * 0.5f, top - rh, x + wd + 2 * u * z, top + u);
        } else if (roofType == 1) {
            box(ink, x - 1.5f * u * z, top - 3.5f * u * z, x + wd + 1.5f * u * z, top + u, roof, 1.2f);
        } else {
            disc(ink, x + wd / 2, top - rh * 0.42f, Math.min(rh * 0.15f, wd * 0.1f), windowColour(ink), 0.9f);
        }
        windows(ink, x, top + 4 * u * z, wd, ht - 6 * u * z, 13f * u * z, 15f * u * z, 4.6f * u * z, 6.4f * u * z);
    }

    private static int windowColour(ComicInk ink) {
        return ink.lit(0xFF34465E);
    }

    /** A grid of windows in a facade, some missing, some lit after dark. */
    private static void windows(ComicInk ink, float x, float top, float wd, float ht, float cellW, float cellH,
                                float ww, float wh) {
        int rows = Math.max(1, (int) (ht / cellH));
        int cols = Math.max(1, (int) (wd / cellW));
        int n = rows * cols;
        float cw = wd / cols;
        float rhh = ht / rows;
        float litOdds = ink.isNight() ? 0.55f : ink.isDusk() ? 0.3f : 0f;
        boolean[] skip = new boolean[n];
        boolean[] lit = new boolean[n];
        for (int i = 0; i < n; i++) {
            skip[i] = ink.rand() < 0.1f;
            lit[i] = ink.rand() < litOdds;
        }
        for (int pass = 0; pass < 2; pass++) {
            ink.begin();
            for (int i = 0; i < n; i++) {
                if (skip[i] || lit[i] != (pass == 1)) {
                    continue;
                }
                float cx = x + cw * (i % cols + 0.5f);
                float cy = top + rhh * (i / cols + 0.5f);
                addRect(ink, cx - ww / 2, cy - wh / 2, cx + ww / 2, cy + wh / 2);
            }
            shapeH(ink, pass == 1 ? LAMP : windowColour(ink), 0.9f);
        }
    }

    private static void reflect(ComicInk ink, Row row, float top, float depth) {
        float u = ink.u;
        float z = zoom(ink);
        for (int i = 0; i < row.n; i++) {
            ink.begin();
            float d = Math.min(depth, row.ht[i] * 0.9f);
            for (int k = 0; k < 6; k++) {
                float y0 = top + d * k / 6f;
                float off = ink.rand(-2.5f, 2.5f) * u * z;
                addRect(ink, row.x[i] + off + u, y0, row.x[i] + row.wd[i] + off - u, y0 + d / 6f * 0.62f);
            }
            ink.colourFill(alpha(row.col[i], 85));
        }
    }

    /** A vertical column of light dashes on water (a lamp's reflection). */
    private static void glitterColumn(ComicInk ink, float x, float top, float bottom, float half, int col) {
        ink.begin();
        for (int k = 0; k < 7; k++) {
            float t = (k + ink.rand(0f, 0.7f)) / 7f;
            float y = top + (bottom - top) * t;
            float hw = half * ink.rand(0.4f, 1.2f) * (1 - t * 0.4f);
            float off = ink.rand(-0.5f, 0.5f) * half;
            addRect(ink, x + off - hw, y, x + off + hw, y + ink.u * 1.4f);
        }
        ink.colourFill(col);
    }

    private static void lampPost(ComicInk ink, float x, float base, float ht, boolean lit) {
        float u = ink.u;
        float z = zoom(ink);
        int iron = ink.lit(0xFF3A4048);
        float pw = 1.4f * u * z;
        float hy = base - ht;
        if (lit) {
            glow(ink, x, hy - 6 * u * z, 34 * u * z, 34 * u * z, LAMP, 150);
        }
        box(ink, x - pw, hy, x + pw, base, iron, 1.1f);
        box(ink, x - pw * 2.2f, base - 5 * u * z, x + pw * 2.2f, base, iron, 1.1f);
        polyH(ink, lit ? LAMP : 0xFFD3DEE6, 1.2f, x - 5 * u * z, hy, x + 5 * u * z, hy,
                x + 3.6f * u * z, hy - 10 * u * z, x - 3.6f * u * z, hy - 10 * u * z);
        polyH(ink, iron, 1.1f, x - 6 * u * z, hy - 10 * u * z, x + 6 * u * z, hy - 10 * u * z, x, hy - 15 * u * z);
    }

    private static void mooredBoat(ComicInk ink, float x, float y, float s, boolean sail, int hullCol, boolean flip) {
        float u = ink.u;
        float d = flip ? -1 : 1;
        float hh = s * 0.17f;
        int hull = ink.lit(hullCol);
        tint(ink, x - s * 0.42f, y + u, x + s * 0.42f, y + hh * 1.5f, alpha(hull, 70));
        if (sail) {
            float mx = x - d * s * 0.05f;
            float top = y - hh - s * 1.05f;
            int cloth = ink.lit(0xFFF3EEE2);
            polyH(ink, cloth, 1.1f, mx, top + s * 0.06f, mx, y - hh - s * 0.08f, mx - d * s * 0.42f, y - hh - s * 0.08f);
            polyH(ink, cloth, 1.1f, mx + d * s * 0.03f, top + s * 0.18f, mx + d * s * 0.42f, y - hh * 1.2f,
                    mx + d * s * 0.03f, y - hh * 1.2f);
            lineH(ink, mx, y - hh, mx, top, 1.3f, 0xFF8A7A66);
        } else {
            polyH(ink, ink.lit(0xFFF2EFE6), 1.1f, x - d * s * 0.25f, y - hh, x - d * s * 0.25f, y - hh - s * 0.2f,
                    x + d * s * 0.08f, y - hh - s * 0.2f, x + d * s * 0.16f, y - hh);
        }
        ink.begin();
        ink.moveTo(x - d * s * 0.5f, y - hh);
        ink.lineTo(x + d * s * 0.5f, y - hh * 1.25f);
        ink.quadTo(x + d * s * 0.45f, y - hh * 0.2f, x + d * s * 0.3f, y);
        ink.lineTo(x - d * s * 0.44f, y);
        ink.quadTo(x - d * s * 0.5f, y - hh * 0.3f, x - d * s * 0.5f, y - hh);
        ink.close();
        shapeH(ink, hull, 1.3f);
        ink.begin();
        ink.moveTo(x - d * s * 0.48f, y - hh * 0.72f);
        ink.lineTo(x + d * s * 0.46f, y - hh * 0.95f);
        ink.colourLine(1.2f, hullCol == 0xFFF2EFE6 ? 0xFF2F6FB8 : alpha(WHITE, 220));
    }

    /**
     * The near edge of the foreground people stand on in harbour and lighthouse panels: just above
     * the feet in a wide shot (so a boat at the ground line lies against it), low in the frame in a
     * medium shot, at the bottom in a close one.
     */
    private static float shoreEdge(ComicInk ink) {
        if (isClose(ink)) {
            return ink.h * 0.93f;
        }
        return "medium".equals(ink.shot) ? ink.h * 0.84f : ink.groundY() - 5 * ink.u;
    }

    /** A stone quay across the foreground: coping stones at the edge, paving, bollards, a ladder. */
    private static void nearQuay(ComicInk ink, float edge, int stone) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = zoom(ink);
        float cope = 7f * u * z;
        int pave = frost(ink, shade(stone, -0.06f), 0.75f);
        box(ink, -4, edge, w + 4, h + 4, pave, 1.4f);
        if (wet(ink)) {
            ink.begin();
            for (int i = 0; i < 4; i++) {
                float px = ink.rand() * w;
                float py = edge + cope + (h - edge - cope) * ink.rand(0.2f, 0.9f);
                float r = ink.rand(20f, 46f) * u * z;
                addOval(ink, px - r, py - r * 0.14f, px + r, py + r * 0.14f);
            }
            ink.colourFill(alpha(skyLow(ink), 120));
        }
        if (h - edge > cope * 2.2f) {
            floorLines(ink, edge + cope, ink.rand(0.3f, 0.7f) * w, 8, 0, mix(pave, ink.ink, 0.25f), true);
        }
        int top = frost(ink, shade(stone, 0.1f), 0.85f);
        box(ink, -4, edge - 1.5f * u * z, w + 4, edge + cope, top, 1.4f);
        ink.begin();
        float jx = -ink.rand(0f, 40f) * u * z;
        while (jx < w) {
            jx += ink.rand(34f, 80f) * u * z;
            ink.moveTo(jx, edge - 1.5f * u * z);
            ink.lineTo(jx + ink.rand(-2f, 2f) * u * z, edge + cope);
        }
        edge(ink, 1f, top);
        tint(ink, -4, edge + cope, w + 4, edge + cope + 3f * u * z, alpha(0xFF1A1830, 40));
        int iron = ink.lit(0xFF3B3F48);
        int bollards = isClose(ink) ? ink.randInt(2) : 1 + ink.randInt(2);
        for (int i = 0; i < bollards; i++) {
            float bx = (i == 0 ? ink.rand(0.04f, 0.3f) : ink.rand(0.7f, 0.96f)) * w;
            float bw = 7f * u * z;
            float bt = edge + cope * 0.4f - 13f * u * z;
            ink.begin();
            ink.moveTo(bx - bw * 0.75f, edge + cope * 0.5f);
            ink.lineTo(bx - bw * 0.6f, bt + bw * 0.6f);
            ink.quadTo(bx - bw * 1.1f, bt + bw * 0.2f, bx - bw * 0.9f, bt);
            ink.lineTo(bx + bw * 0.9f, bt);
            ink.quadTo(bx + bw * 1.1f, bt + bw * 0.2f, bx + bw * 0.6f, bt + bw * 0.6f);
            ink.lineTo(bx + bw * 0.75f, edge + cope * 0.5f);
            ink.close();
            shapeH(ink, iron, 1.4f);
            ink.begin();
            addOval(ink, bx - bw * 0.9f, bt - bw * 0.3f, bx + bw * 0.9f, bt + bw * 0.3f);
            shapeH(ink, shade(iron, 0.15f), 1.1f);
            tint(ink, bx + bw * 0.2f, bt + bw * 0.3f, bx + bw * 0.7f, edge + cope * 0.5f, alpha(WHITE, 30));
        }
        if (ink.rand() < 0.6f && !isClose(ink)) {
            float lx = ink.rand(0.35f, 0.65f) * w;
            float lw = 9f * u * z;
            ink.begin();
            for (int s = -1; s <= 1; s += 2) {
                float rx = lx + s * lw;
                ink.moveTo(rx, edge + cope * 0.5f);
                ink.cubicTo(rx, edge - 9f * u * z, rx, edge - 9f * u * z, rx + s * 4f * u * z, edge - 9f * u * z);
            }
            ink.lineOnly(2.2f * (float) Math.sqrt(z), hold(ink, iron));
            ink.colourLine(1.2f * (float) Math.sqrt(z), shade(iron, 0.25f));
        }
    }

    /** A rocky ledge across the foreground: rounded tops at the edge, cracks, a tide pool, weed, spray. */
    private static void nearLedge(ComicInk ink, float edge, int[] wc) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = zoom(ink);
        int rock = frost(ink, ink.lit(0xFF77706A), 0.6f);
        int cap = 40;
        float[] tx = new float[cap * 3];
        float[] ty = new float[cap * 3];
        int m = 0;
        float x = -6;
        tx[m] = x;
        ty[m] = edge;
        m++;
        while (x < w + 6 && m + 2 < tx.length) {
            float seg = ink.rand(30f, 90f) * u * z;
            float lift = ink.rand(2f, 9f) * u * z;
            tx[m] = x + seg * 0.5f;
            ty[m] = edge - lift;
            tx[m + 1] = x + seg;
            ty[m + 1] = edge + ink.rand(-1f, 3f) * u * z;
            m += 2;
            x += seg;
        }
        for (int pass = 0; pass < 2; pass++) {
            ink.begin();
            ink.moveTo(tx[0], ty[0] + pass * 2.5f * u * z);
            for (int i = 1; i + 1 < m; i += 2) {
                float x0 = tx[i - 1];
                float x1 = tx[i + 1];
                float off = pass * 2.5f * u * z;
                ink.quadTo(x0 + (x1 - x0) * 0.15f, ty[i] + off, tx[i], ty[i] + off);
                ink.quadTo(x0 + (x1 - x0) * 0.85f, ty[i] + off, x1, ty[i + 1] + off);
            }
            if (pass == 0) {
                ink.lineTo(x, h + 6);
                ink.lineTo(-6, h + 6);
                ink.close();
                ink.fillOnly(rock);
                ink.lineOnly(1.5f, hold(ink, rock));
            } else {
                ink.colourLine(2.2f, alpha(shade(rock, 0.25f), 150));
            }
        }
        ink.begin();
        for (int i = 0; i < 7; i++) {
            float cx = ink.rand() * w;
            float cy = edge + (h - edge) * ink.rand(0.15f, 0.8f);
            ink.moveTo(cx, cy);
            ink.lineTo(cx + ink.rand(-14f, 14f) * u * z, cy + ink.rand(5f, 14f) * u * z);
            ink.lineTo(cx + ink.rand(-20f, 20f) * u * z, cy + ink.rand(16f, 30f) * u * z);
        }
        edge(ink, 1f, rock);
        int weed = frost(ink, ink.lit(0xFF6B6A34), 0.7f);
        ink.begin();
        for (int i = 0; i < 4; i++) {
            float cx = ink.rand() * w;
            float cw = ink.rand(18f, 44f) * u * z;
            for (int k = 0; k < 4; k++) {
                float px = cx + ink.rand(-0.5f, 0.5f) * cw;
                float pw = cw * ink.rand(0.2f, 0.34f);
                float py = edge + ink.rand(-1f, 5f) * u * z;
                addOval(ink, px - pw, py - pw * 0.35f, px + pw, py + pw * 0.45f);
            }
        }
        ink.lineOnly(1.8f, hold(ink, weed));
        ink.fillOnly(weed);
        if (h - edge > 20 * u) {
            float px = ink.rand(0.25f, 0.75f) * w;
            float py = edge + (h - edge) * ink.rand(0.4f, 0.7f);
            float pw = ink.rand(30f, 60f) * u * z;
            ink.begin();
            addOval(ink, px - pw, py - pw * 0.16f, px + pw, py + pw * 0.16f);
            shapeH(ink, snowy(ink) ? ink.lit(0xFFDCE6EE) : wc[0], 1.1f);
            ink.begin();
            ink.moveTo(px - pw * 0.5f, py - pw * 0.04f);
            ink.lineTo(px + pw * 0.2f, py - pw * 0.04f);
            ink.colourLine(1.3f, alpha(WHITE, 170));
        }
        ink.begin();
        for (int i = 0; i < 26; i++) {
            float cx = ink.rand() * w;
            float cy = edge + (h - edge) * ink.rand(0.05f, 0.95f);
            addCircle(ink, cx, cy, ink.rand(0.6f, 1.3f) * u * (float) Math.sqrt(z));
        }
        ink.colourFill(alpha(0xFFEDE6DA, 150));
        int spray = 2 + ink.randInt(3);
        float[] c = new float[spray * 5 * 3];
        int n = 0;
        ink.begin();
        for (int i = 0; i < spray; i++) {
            float sx = ink.rand(-0.02f, 1.02f) * w;
            for (int k = 0; k < 5; k++) {
                float r = ink.rand(1.5f, 5.5f) * u * z;
                c[3 * n] = sx + ink.rand(-14f, 14f) * u * z;
                c[3 * n + 1] = edge - 6 * u * z - ink.rand(0f, 8f) * u * z;
                c[3 * n + 2] = r;
                n++;
                addCircle(ink, sx + ink.rand(-22f, 22f) * u * z, edge - ink.rand(14f, 30f) * u * z,
                        ink.rand(0.6f, 1.4f) * u * z);
            }
        }
        ink.colourFill(alpha(WHITE, 210));
        puff(ink, c, n, ink.lit(0xFFF4FAFF), 0.7f);
    }

    /* ================================================================ lighthouse */

    private static void lighthouse(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz + 2 * u);
        float[] sun = celestial(ink, hz);
        skyDetail(ink, hz, 1 + ink.randInt(2));
        int low = skyLow(ink);
        boolean left = ink.rand() < 0.5f;
        float lx = (left ? ink.rand(0.13f, 0.24f) : ink.rand(0.76f, 0.87f)) * w;
        float c0 = left ? w * ink.rand(0.5f, 0.7f) : -20;
        float c1 = left ? w + 20 : w * ink.rand(0.3f, 0.5f);
        float[] cp = ridge(ink, c0, c1, 3, hz - 0.07f * h * z, hz - 0.025f * h * z, 2, 0.1f);
        if (left) {
            cp[1] = hz + u;
        } else {
            cp[cp.length - 1] = hz + u;
        }
        hills(ink, cp, hz + 2 * u, frost(ink, mix(ink.lit(0xFF6F9A7C), low, 0.5f), 0.6f), 1.1f, true);
        mist(ink, 0, hz);
        float edgeY = shoreEdge(ink);
        int[] wc = waterColours(ink, 0);
        waterBody(ink, hz, h, wc[0], wc[1]);
        glitter(ink, sun, hz, edgeY);
        swell(ink, hz, edgeY, wc[1]);
        waves(ink, hz, edgeY, isClose(ink) ? 14 : 28, wc[0], wc[1], 1f);
        float yb = hz + (isWide(ink) ? 0.07f * h : 0.03f * h * z);
        float rw = (isWide(ink) ? 92f : 62f) * u * z * ink.rand(1f, 1.3f);
        float rh = (isWide(ink) ? 24f : 20f) * u * z;
        float baseY = rocks(ink, lx, yb, rw, rh);
        float bw = 15f * u * (float) Math.pow(z, 0.85);
        float gallery = h * 0.1f + 30f * u * (float) Math.pow(z, 0.85);
        float lanternY = tower(ink, lx, baseY, bw, gallery);
        foam(ink, lx, yb, rw);
        if (!isDay(ink)) {
            beam(ink, lx, lanternY, left);
        }
        nearLedge(ink, edgeY, wc);
    }

    /** A rock pile on the water; returns the y of its flat top. */
    private static float rocks(ComicInk ink, float cx, float yb, float rw, float rh) {
        int rock = frost(ink, ink.lit(0xFF7F7A72), 0.6f);
        int n = 7;
        float[] xy = new float[(n + 2) * 2];
        xy[0] = cx - rw / 2;
        xy[1] = yb + ink.u;
        for (int i = 0; i < n; i++) {
            float t = (i + 0.5f) / n;
            float bump = (float) Math.sin(Math.PI * t);
            xy[2 + 2 * i] = cx - rw / 2 + rw * (t + ink.rand(-0.04f, 0.04f));
            xy[3 + 2 * i] = yb - rh * (0.25f + 0.75f * bump) * ink.rand(0.75f, 1.1f);
        }
        xy[2 + 2 * n] = cx + rw / 2;
        xy[3 + 2 * n] = yb + ink.u;
        polyH(ink, rock, 1.5f, xy);
        ink.begin();
        int mid = n / 2 + 1;
        ink.moveTo(xy[2 * mid], xy[2 * mid + 1]);
        for (int i = mid + 1; i < n + 2; i++) {
            ink.lineTo(xy[2 * i], xy[2 * i + 1]);
        }
        float kx = xy[2 * mid] + rw * 0.06f;
        ink.lineTo(kx, yb);
        ink.lineTo(kx + rw * 0.04f, yb - rh * 0.4f);
        ink.close();
        ink.colourFill(alpha(0xFF1A1830, 60));
        ink.begin();
        ink.moveTo(xy[2 * mid], xy[2 * mid + 1]);
        ink.lineTo(kx + rw * 0.04f, yb - rh * 0.4f);
        ink.lineTo(kx, yb);
        ink.moveTo(cx - rw * 0.3f, yb - rh * 0.3f);
        ink.lineTo(cx - rw * 0.22f, yb - rh * 0.05f);
        edge(ink, 0.9f, rock);
        return yb - rh * 0.8f;
    }

    /** Surf breaking on the rocks: lumpy clusters at the two ends and the front, and thrown spray. */
    private static void foam(ComicInk ink, float cx, float yb, float rw) {
        float u = ink.u;
        float z = zoom(ink);
        int n = 12;
        float[] c = new float[n * 3];
        for (int i = 0; i < n; i++) {
            float pick = ink.rand();
            float t = pick < 0.38f ? ink.rand(-0.62f, -0.36f) : pick < 0.76f ? ink.rand(0.34f, 0.62f)
                    : ink.rand(-0.3f, 0.3f);
            float big = 1f - Math.min(1f, Math.abs(Math.abs(t) - 0.5f) * 4f);
            float r = ink.rand(1.8f, 4f) * u * z * (0.7f + 0.9f * big * ink.rand());
            c[3 * i] = cx + rw * t;
            c[3 * i + 1] = yb - r * ink.rand(0.05f, 0.7f) + ink.rand(0f, 2.5f) * u * z;
            c[3 * i + 2] = r;
        }
        puff(ink, c, n, ink.lit(0xFFF4FAFF), 0.7f);
        puffShade(ink, c, n, 0.1f, 0.35f, 0.6f, alpha(0xFF6F93AE, 70));
        ink.begin();
        for (int i = 0; i < 9; i++) {
            float side = ink.rand() < 0.5f ? -1 : 1;
            float x = cx + side * rw * ink.rand(0.4f, 0.65f);
            float y = yb - ink.rand(4f, 16f) * u * z;
            float r = ink.rand(0.6f, 1.6f) * u * z;
            addCircle(ink, x, y, r);
        }
        ink.colourFill(alpha(WHITE, 220));
        ink.begin();
        float x = cx - rw * 0.7f;
        ink.moveTo(x, yb + 2 * u * z);
        while (x < cx + rw * 0.7f) {
            float seg = ink.rand(6f, 14f) * u * z;
            ink.quadTo(x + seg / 2, yb + ink.rand(0.5f, 3.5f) * u * z, x + seg, yb + 2 * u * z);
            x += seg;
        }
        ink.colourLine(1.4f * z, alpha(WHITE, 200));
    }

    /** The tower, gallery, lantern and dome; returns the lantern's centre y. */
    private static float tower(ComicInk ink, float x, float base, float bw, float gallery) {
        float u = ink.u;
        float z = (float) Math.pow(zoom(ink), 0.85);
        float tw = bw * 0.68f;
        int white = ink.lit(0xFFF4F1EA);
        int red = ink.lit(0xFFD8433A);
        int dark = ink.lit(0xFF3A2E35);
        float hgt = base - gallery;
        polyH(ink, white, 1.7f, x - bw, base, x - tw, gallery, x + tw, gallery, x + bw, base);
        ink.begin();
        for (int k = 0; k < 3; k++) {
            float y0 = gallery + hgt * (0.14f + k * 0.3f);
            float y1 = y0 + hgt * 0.14f;
            float h0 = tw + (bw - tw) * (y0 - gallery) / hgt;
            float h1 = tw + (bw - tw) * (y1 - gallery) / hgt;
            ink.moveTo(x - h0, y0);
            ink.lineTo(x + h0, y0);
            ink.lineTo(x + h1, y1);
            ink.lineTo(x - h1, y1);
            ink.close();
        }
        shapeH(ink, red, 1.2f);
        ink.begin();
        ink.moveTo(x + tw * 0.3f, gallery);
        ink.lineTo(x + tw, gallery);
        ink.lineTo(x + bw, base);
        ink.lineTo(x + bw * 0.3f, base);
        ink.close();
        ink.colourFill(alpha(0xFF1E2140, 45));
        float dw = bw * 0.28f;
        ink.begin();
        ink.moveTo(x - dw, base);
        ink.lineTo(x - dw, base - bw * 0.9f);
        ink.quadTo(x, base - bw * 1.25f, x + dw, base - bw * 0.9f);
        ink.lineTo(x + dw, base);
        ink.close();
        shapeH(ink, 0xFF22202A, 1.1f);
        box(ink, x - dw * 0.6f, gallery + hgt * 0.36f, x + dw * 0.6f, gallery + hgt * 0.36f + bw * 0.6f,
                0xFF22202A, 1f);
        float gh = 3f * u * z;
        float rail = gallery - gh - 6f * u * z;
        ink.begin();
        ink.moveTo(x - tw * 1.4f, rail);
        ink.lineTo(x + tw * 1.4f, rail);
        float[] posts = {-1.35f, -0.62f, 0.1f, 0.75f, 1.35f};
        for (float p : posts) {
            ink.moveTo(x + tw * p, rail);
            ink.lineTo(x + tw * p, gallery - gh);
        }
        edge(ink, 1.1f, dark);
        float lh = 15f * u * z;
        float lw = tw * 0.85f;
        float lt = gallery - gh - lh;
        boolean lit = !isDay(ink);
        if (lit) {
            glow(ink, x, lt + lh / 2, 30 * u * z, 30 * u * z, LAMP, 200);
        }
        box(ink, x - lw, lt, x + lw, gallery - gh, lit ? LAMP : 0xFFBFD9E6, 1.4f);
        ink.begin();
        ink.moveTo(x - lw * 0.33f, lt);
        ink.lineTo(x - lw * 0.33f, gallery - gh);
        ink.moveTo(x + lw * 0.33f, lt);
        ink.lineTo(x + lw * 0.33f, gallery - gh);
        edge(ink, 1f, dark);
        box(ink, x - tw * 1.5f, gallery - gh, x + tw * 1.5f, gallery, dark, 1.3f);
        ink.begin();
        ink.moveTo(x - lw * 1.15f, lt);
        ink.cubicTo(x - lw * 1.1f, lt - lw * 1.25f, x + lw * 1.1f, lt - lw * 1.25f, x + lw * 1.15f, lt);
        ink.close();
        shapeH(ink, shade(red, -0.15f), 1.3f);
        lineH(ink, x, lt - lw * 0.9f, x, lt - lw * 1.5f, 1.2f, dark);
        disc(ink, x, lt - lw * 1.5f, lw * 0.14f, dark, 0.8f);
        return lt + lh / 2;
    }

    private static void beam(ComicInk ink, float x, float y, boolean towardRight) {
        float u = ink.u;
        float z = zoom(ink);
        float d = towardRight ? 1 : -1;
        float ex = x + d * ink.w * 1.1f;
        float spread = ink.rand(30f, 48f) * u * z;
        float tilt = ink.rand(-0.04f, 0.1f) * ink.h;
        ink.begin();
        ink.moveTo(x, y - 3 * u * z);
        ink.lineTo(ex, y + tilt - spread);
        ink.lineTo(ex, y + tilt + spread);
        ink.lineTo(x, y + 3 * u * z);
        ink.close();
        ink.colourFill(alpha(0xFFFFF3C0, 50));
        ink.begin();
        ink.moveTo(x, y - 2 * u * z);
        ink.lineTo(ex, y + tilt - spread * 0.4f);
        ink.lineTo(ex, y + tilt + spread * 0.4f);
        ink.lineTo(x, y + 2 * u * z);
        ink.close();
        ink.colourFill(alpha(0xFFFFF7D6, 60));
    }

    /* ================================================================ beach */

    private static void beach(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz + 2 * u);
        float[] sun = celestial(ink, hz);
        skyDetail(ink, hz, 1 + ink.randInt(3));
        float headland = ink.rand();
        if (headland < 0.5f) {
            boolean left = headland < 0.25f;
            float[] hp = ridge(ink, left ? -20 : w * 0.72f, left ? w * 0.28f : w + 20, 2,
                    hz - 0.08f * h * z, hz - 0.03f * h * z, 2, 0.15f);
            if (left) {
                hp[hp.length - 1] = hz + u;
            } else {
                hp[1] = hz + u;
            }
            hills(ink, hp, hz + 2 * u, frost(ink, mix(ink.lit(0xFF7FA37A), skyLow(ink), 0.45f), 0.6f), 1.1f, true);
        }
        mist(ink, 0, hz);
        float shore = hz + (h - hz) * 0.3f;
        int[] wc = waterColours(ink, 0);
        int shallow = mix(wc[1], ink.lit(0xFF3FB8B0), 0.45f);
        waterBody(ink, hz, shore + 6 * u * z, wc[0], shallow);
        glitter(ink, sun, hz, shore);
        waves(ink, hz, shore, isClose(ink) ? 12 : 20, wc[0], shallow, 0.8f);
        if (ink.rand() < 0.4f && isWide(ink)) {
            float sx = ink.rand(0.1f, 0.9f) * w;
            float sh = 12 * u;
            polyH(ink, ink.lit(0xFFF7F2E6), 1f, sx, hz - sh * 1.6f, sx, hz - u, sx + sh, hz - u);
            box(ink, sx - sh * 0.3f, hz - u, sx + sh * 1.1f, hz + u, ink.lit(0xFFD9483B), 1f);
        }
        int sand = frost(ink, ink.lit(0xFFF0D29A), 0.85f);
        int wetSand = frost(ink, ink.lit(0xFFC9A774), 0.6f);
        ink.begin();
        addRect(ink, -4, shore, w + 4, h + 4);
        ink.gradient(wetSand, sand, shore, shore + (h - shore) * 0.4f);
        ink.begin();
        ink.moveTo(-4, shore);
        ink.lineTo(w + 4, shore);
        edge(ink, 1f, wetSand);
        ink.begin();
        ink.moveTo(-4, shore - 2 * u * z);
        float x = -4;
        while (x < w + 4) {
            float seg = ink.rand(30f, 80f) * u * z;
            ink.quadTo(x + seg / 2, shore - ink.rand(1f, 4f) * u * z, x + seg, shore - 2 * u * z);
            x += seg;
        }
        float lace = shore + ink.rand(5f, 9f) * u * z;
        ink.lineTo(x, lace);
        while (x > -4) {
            float seg = ink.rand(12f, 34f) * u * z;
            ink.quadTo(x - seg / 2, lace + ink.rand(1f, 5f) * u * z, x - seg, lace + ink.rand(-2f, 2f) * u * z);
            x -= seg;
        }
        ink.close();
        shapeH(ink, ink.lit(0xFFF2FAFC), 1f);
        tint(ink, -4, lace + 2 * u * z, w + 4, lace + 9 * u * z, alpha(skyLow(ink), 70));
        ink.begin();
        float cx = ink.rand() * w;
        for (int i = 0; i < (isClose(ink) ? 8 : 22); i++) {
            float rx = ink.rand() < 0.5f ? cx + ink.rand(-140f, 140f) * u : ink.rand() * w;
            float t = ink.rand();
            float ry = lace + 12 * u * z + (h - lace) * t;
            float l = (8f + 22f * t) * u * z;
            ink.moveTo(rx - l / 2, ry);
            ink.quadTo(rx, ry - l * 0.16f, rx + l / 2, ry);
        }
        edge(ink, 0.9f, sand);
        ink.begin();
        for (int i = 0; i < 9; i++) {
            float px = ink.rand() * w;
            float py = lace + (h - lace) * ink.rand(0.2f, 1f);
            float r = ink.rand(1.2f, 2.6f) * u * z;
            addOval(ink, px - r, py - r * 0.6f, px + r, py + r * 0.6f);
        }
        shapeH(ink, ink.lit(0xFFE8E0D2), 0.8f);
        float side = ink.rand();
        boolean left = ink.rand() < 0.5f;
        float ex = left ? ink.rand(0.02f, 0.09f) * w : ink.rand(0.91f, 0.98f) * w;
        boolean warm = ink.place(21) < 0.3f && !ink.isNight() && !snowy(ink)
                && !"fog".equals(ink.weather) && !"storm".equals(ink.weather);
        if (ink.rand() < 0.55f) {
            float dx = (left ? ink.rand(0.45f, 0.8f) : ink.rand(0.2f, 0.55f)) * w;
            driftwood(ink, dx, lace + (h - lace) * ink.rand(0.35f, 0.75f), ink.rand(70f, 120f) * u * z);
        }
        if (warm && side < 0.35f) {
            palm(ink, ex, h * 0.98f, (hz + (h - hz) * 0.75f) * ink.rand(0.85f, 1f), left ? 0.5f : -0.5f, 0);
        } else if (side < 0.72f) {
            duneGrass(ink, ex, h + 2, 70f * u * z, sand);
        } else {
            int stone = frost(ink, ink.lit(0xFF8A847C), 0.5f);
            int k = 2 + ink.randInt(2);
            for (int i = 0; i < k; i++) {
                boulder(ink, ex + ink.rand(-40f, 40f) * u * z, h * ink.rand(0.94f, 1.02f), ink.rand(16f, 34f) * u * z, stone);
            }
        }
    }

    /** A bleached log lying on the sand, a broken branch stub at one end and its shadow beneath. */
    private static void driftwood(ComicInk ink, float x, float y, float l) {
        int wood = frost(ink, ink.lit(0xFFC2B29A), 0.5f);
        float r = l * ink.rand(0.06f, 0.08f);
        float tilt = ink.rand(-0.06f, 0.06f) * l;
        ink.begin();
        addOval(ink, x - l * 0.55f, y - r * 0.2f, x + l * 0.55f, y + r * 0.9f);
        ink.colourFill(alpha(0xFF5A4A3A, 50));
        ink.begin();
        ink.moveTo(x - l / 2, y - r - tilt);
        ink.quadTo(x, y - r * 1.25f, x + l / 2, y - r * 0.7f + tilt);
        ink.quadTo(x + l / 2 + r * 0.7f, y + tilt, x + l / 2, y + r * 0.6f + tilt);
        ink.quadTo(x, y + r * 1.1f, x - l / 2, y + r - tilt);
        ink.quadTo(x - l / 2 - r * 0.5f, y - tilt, x - l / 2, y - r - tilt);
        ink.close();
        float bx = x + l * 0.3f;
        ink.moveTo(bx - r * 0.4f, y - r * 0.9f);
        ink.lineTo(bx + r * 0.8f, y - r * 3f);
        ink.lineTo(bx + r * 1.3f, y - r * 2.7f);
        ink.lineTo(bx + r * 0.6f, y - r * 0.8f);
        ink.close();
        ink.lineOnly(2.4f, hold(ink, wood));
        ink.fillOnly(wood);
        ink.begin();
        for (int k = 0; k < 3; k++) {
            float gy = y - r * 0.5f + k * r * 0.5f;
            float gx = x - l * ink.rand(0.3f, 0.4f);
            ink.moveTo(gx, gy);
            ink.quadTo(x, gy - r * 0.2f, x + l * ink.rand(0.15f, 0.4f), gy + r * 0.1f);
        }
        edge(ink, 0.8f, wood);
        ink.begin();
        addOval(ink, x - l / 2 - r * 0.3f, y - r * 0.7f - tilt, x - l / 2 + r * 0.7f, y + r * 0.7f - tilt);
        ink.colourFill(shade(wood, -0.15f));
    }

    private static void duneGrass(ComicInk ink, float x, float base, float rw, int sand) {
        ink.begin();
        ink.moveTo(x - rw, base);
        ink.quadTo(x - rw * 0.4f, base - rw * 0.45f, x + rw * 0.1f, base - rw * 0.4f);
        ink.quadTo(x + rw * 0.6f, base - rw * 0.35f, x + rw, base);
        ink.close();
        shapeH(ink, shade(sand, -0.06f), 1.2f);
        int grass = frost(ink, ink.lit(0xFF8FA857), 0.3f);
        ink.begin();
        for (int i = 0; i < 14; i++) {
            float bx = x + ink.rand(-0.6f, 0.6f) * rw;
            float by = base - rw * 0.38f * (1 - Math.abs(bx - x) / rw);
            float hh = rw * ink.rand(0.25f, 0.6f);
            float lean = ink.rand(-0.4f, 0.4f) * hh;
            ink.moveTo(bx, by);
            ink.quadTo(bx + lean * 0.3f, by - hh * 0.6f, bx + lean, by - hh);
        }
        ink.lineOnly(1.4f, hold(ink, grass));
    }

    /* ================================================================ river */

    private static void river(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz + 2 * u);
        float[] sun = celestial(ink, hz);
        skyDetail(ink, hz * 0.8f, ink.randInt(3));
        int low = skyLow(ink);
        int farLeaf = frost(ink, mix(ink.lit(0xFF6E9D68), low, 0.45f), 0.55f);
        bumpBand(ink, -10, w + 10, hz - 0.07f * h * z, 10 * u * z, 24 * u * z, hz + 2 * u, farLeaf, 0, 1.1f);
        mist(ink, 0, hz);
        float bank = hz - 2 * u * z;
        int[] leaves = {0xFF4E8A4A, 0xFF6A9A45, 0xFF3F7A55, 0xFF7FA84E};
        int trees = isClose(ink) ? 3 : 5 + ink.randInt(4);
        float[] tx = new float[trees];
        float[] th = new float[trees];
        float cl = ink.rand(0.1f, 0.9f) * w;
        for (int i = 0; i < trees; i++) {
            tx[i] = ink.rand() < 0.5f ? cl + ink.rand(-0.18f, 0.18f) * w : ink.rand(-0.05f, 1.05f) * w;
            th[i] = h * ink.rand(0.16f, 0.3f) * (float) Math.pow(z, 0.8);
        }
        boolean shed = ink.rand() < 0.4f && !isClose(ink);
        float sx = ink.rand(0.1f, 0.9f) * w;
        for (int i = 0; i < trees; i++) {
            int leaf = frost(ink, ink.lit(leaves[ink.randInt(leaves.length)]), 0.5f);
            if (ink.rand() < 0.3f) {
                conifer(ink, tx[i], bank + u, th[i] * 1.15f, shade(leaf, -0.1f), 1.3f);
            } else {
                roundTree(ink, tx[i], bank + u, th[i], leaf, 1.3f);
            }
        }
        if (shed) {
            boathouse(ink, sx, bank + 2 * u * z, 60 * u * z);
        }
        int grass = frost(ink, ink.lit(0xFF7FA650), 0.85f);
        float wt = hz + 4 * u * z;
        int bush = frost(ink, ink.lit(0xFF4C7F45), 0.5f);
        int groups = isClose(ink) ? 2 : 3 + ink.randInt(3);
        for (int g = 0; g < groups; g++) {
            float gx = ink.rand(-0.05f, 1.05f) * w;
            float gw = ink.rand(40f, 120f) * u * (float) Math.sqrt(z);
            bumpBand(ink, gx - gw / 2, gx + gw / 2, bank + u, 4 * u * z, 10 * u * z, wt, bush, 0, 1.1f);
        }
        box(ink, -4, bank, w + 4, wt, grass, 1.2f);
        tint(ink, -4, wt - 2 * u * z, w + 4, wt, alpha(ink.lit(0xFF6B4A33), 120));
        int clumps = isClose(ink) ? 2 : 4;
        for (int i = 0; i < clumps; i++) {
            reeds(ink, ink.rand(-0.02f, 1.02f) * w, wt, ink.rand(10f, 18f) * u * z, 6);
        }
        int[] wc = waterColours(ink, 2);
        waterBody(ink, wt, h, wc[0], wc[1]);
        ink.begin();
        for (int i = 0; i < trees; i++) {
            float r = th[i] * 0.3f;
            float depth = th[i] * 0.6f;
            int slices = 5 + ink.randInt(3);
            for (int k = 0; k < slices; k++) {
                float t = (k + ink.rand(0f, 0.5f)) / slices;
                float sw = r * (1.1f - 0.6f * t) * ink.rand(0.6f, 1.1f);
                float sy = wt + 2 * u + depth * t;
                float sh = ink.rand(1.5f, 3.2f) * u * (float) Math.sqrt(z);
                float off = ink.rand(-0.25f, 0.25f) * r;
                addRect(ink, tx[i] + off - sw, sy, tx[i] + off + sw, sy + sh);
            }
        }
        ink.colourFill(alpha(ink.lit(0xFF2F5A3A), 80));
        glitter(ink, sun, wt, h);
        ink.begin();
        for (int i = 0; i < (isClose(ink) ? 8 : 16); i++) {
            float t = ink.rand();
            float y = wt + (h - wt) * (0.1f + 0.9f * t);
            float x = ink.rand(-0.1f, 1f) * w;
            float l = (40f + 160f * t) * u * z;
            ink.moveTo(x, y);
            ink.quadTo(x + l * 0.5f, y - ink.rand(-2f, 2f) * u, x + l, y);
        }
        ink.colourLine(1.2f, alpha(mix(wc[0], WHITE, 0.5f), 150));
        ripples(ink, wt, h, isClose(ink) ? 30 : 55, wc[0], wc[1]);
        if (!isClose(ink)) {
            reeds(ink, -2 * u, h + 2, 60 * u * z, 9);
            reeds(ink, w + 2 * u, h + 2, 54 * u * z, 8);
        }
    }

    private static void boathouse(ComicInk ink, float x, float base, float s) {
        int wall = ink.lit(0xFFB5503E);
        int roof = frost(ink, ink.lit(0xFF4E5664), 0.85f);
        float top = base - s * 0.55f;
        box(ink, x - s / 2, top, x + s / 2, base, wall, 1.3f);
        polyH(ink, roof, 1.3f, x - s * 0.6f, top + ink.u, x, top - s * 0.35f, x + s * 0.6f, top + ink.u);
        ink.begin();
        ink.moveTo(x - s * 0.3f, base);
        ink.lineTo(x - s * 0.3f, top + s * 0.18f);
        ink.quadTo(x, top + s * 0.02f, x + s * 0.3f, top + s * 0.18f);
        ink.lineTo(x + s * 0.3f, base);
        ink.close();
        shapeH(ink, 0xFF1F2430, 1.1f);
        tint(ink, x + s * 0.32f, top, x + s / 2, base, alpha(0xFF241A3A, 40));
    }

    /* ================================================================ lake */

    private static void lake(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz + 2 * u);
        float[] sun = celestial(ink, hz);
        skyDetail(ink, hz * 0.8f, ink.randInt(3));
        int low = skyLow(ink);
        int mtn = frost(ink, mix(ink.lit(0xFF7F8FB0), low, 0.4f), 0.5f);
        int farM = mix(mtn, low, 0.45f);
        float zs = (float) Math.sqrt(z);
        float[] fp = ridge(ink, -20, w + 20, 4 + ink.randInt(2), hz - 0.2f * h * zs, hz - 0.07f * h, 3, 0.26f);
        range(ink, fp, hz + 2 * u, farM, 1f, hz - 0.15f * h * zs);
        boolean nearLeft = ink.rand() < 0.5f;
        float span = w * ink.rand(0.5f, 0.75f);
        float[] mp = ridge(ink, nearLeft ? -20 : w - span, nearLeft ? span : w + 20, 3 + ink.randInt(2),
                hz - 0.32f * h * zs, hz - 0.1f * h, 0, 0.28f);
        if (nearLeft) {
            mp[mp.length - 1] = hz + u;
            mp[mp.length - 2] += span * 0.2f;
        } else {
            mp[1] = hz + u;
            mp[0] -= span * 0.2f;
        }
        mp = displace(ink, mp, 3, 0.12f);
        range(ink, mp, hz + 2 * u, mtn, 1.1f, hz - 0.22f * h * zs);
        mist(ink, 0, hz);
        int pine = frost(ink, mix(ink.lit(0xFF3F6E55), low, 0.25f), 0.4f);
        int cap = 80;
        float[] px = new float[cap];
        float[] ph = new float[cap];
        int n = 0;
        int clusters = 3 + ink.randInt(3);
        for (int c = 0; c < clusters; c++) {
            float ccx = ink.rand(-0.05f, 1.05f) * w;
            float ccw = ink.rand(50f, 150f) * u * z;
            int k = (isClose(ink) ? 3 : 5) + ink.randInt(isClose(ink) ? 4 : 9);
            for (int i = 0; i < k && n < cap; i++) {
                float d = ink.rand(-0.5f, 0.5f);
                px[n] = ccx + d * ccw;
                ph[n] = ink.rand(14f, 40f) * u * z * (0.55f + 0.45f * (1f - Math.abs(d) * 2f));
                n++;
            }
        }
        for (int i = 0; i < 10 && n < cap; i++) {
            px[n] = ink.rand(-0.02f, 1.02f) * w;
            ph[n] = ink.rand(8f, 22f) * u * z;
            n++;
        }
        ink.begin();
        for (int i = 0; i < n; i++) {
            float bw = ph[i] * 0.3f;
            float x = px[i];
            float y = hz - ph[i];
            ink.moveTo(x, y);
            ink.lineTo(x + bw * 0.42f, y + ph[i] * 0.34f);
            ink.lineTo(x + bw * 0.22f, y + ph[i] * 0.34f);
            ink.lineTo(x + bw * 0.72f, y + ph[i] * 0.68f);
            ink.lineTo(x + bw * 0.4f, y + ph[i] * 0.68f);
            ink.lineTo(x + bw, hz + u);
            ink.lineTo(x - bw, hz + u);
            ink.lineTo(x - bw * 0.4f, y + ph[i] * 0.68f);
            ink.lineTo(x - bw * 0.72f, y + ph[i] * 0.68f);
            ink.lineTo(x - bw * 0.22f, y + ph[i] * 0.34f);
            ink.lineTo(x - bw * 0.42f, y + ph[i] * 0.34f);
            ink.close();
        }
        float bx = -8;
        while (bx < w + 8) {
            float r = ink.rand(3f, 8f) * u * z;
            addCircle(ink, bx, hz - r * ink.rand(0.2f, 0.7f), r);
            bx += r * ink.rand(0.8f, 1.5f);
        }
        addRect(ink, -4, hz - 3 * u * z, w + 4, hz + 2 * u);
        ink.lineOnly(2f, hold(ink, pine));
        ink.fillOnly(pine);
        ink.begin();
        for (int i = 0; i < n; i++) {
            float bw = ph[i] * 0.3f;
            float x = px[i];
            ink.moveTo(x, hz - ph[i]);
            ink.lineTo(x + bw, hz + u);
            ink.lineTo(x + bw * 0.15f, hz + u);
            ink.close();
        }
        addRect(ink, -4, hz - 2 * u * z, w + 4, hz + 2 * u);
        ink.colourFill(alpha(0xFF0B1A24, 45));
        int[] wc = waterColours(ink, 3);
        float wt = hz + 2 * u;
        waterBody(ink, wt, h, wc[0], wc[1]);
        ridgeReflection(ink, fp, wt, alpha(farM, 55), 0.7f);
        ridgeReflection(ink, mp, wt, alpha(mtn, 70), 0.7f);
        ink.begin();
        for (int i = 0; i < n; i++) {
            float bw = ph[i] * 0.3f;
            ink.moveTo(px[i] - bw, wt);
            ink.lineTo(px[i], wt + ph[i] * 0.8f);
            ink.lineTo(px[i] + bw, wt);
            ink.close();
        }
        addRect(ink, -4, wt, w + 4, wt + 4 * u * z);
        ink.colourFill(alpha(pine, 120));
        glitter(ink, sun, wt, h);
        ink.begin();
        for (int i = 0; i < 10; i++) {
            float y = wt + (h - wt) * ink.rand(0.02f, 0.5f);
            float xx = ink.rand(-0.1f, 0.9f) * w;
            float l = ink.rand(60f, 220f) * u * z;
            ink.moveTo(xx, y);
            ink.lineTo(xx + l, y);
        }
        ink.colourLine(1.1f, alpha(mix(wc[0], WHITE, 0.6f), 170));
        ripples(ink, wt, h, isClose(ink) ? 16 : 30, wc[0], wc[1]);
        float feature = ink.rand();
        boolean left = ink.rand() < 0.5f;
        if (feature < 0.55f && !isClose(ink)) {
            jetty(ink, left, wt + (h - wt) * 0.12f, z);
        } else if (feature < 0.85f) {
            lilies(ink, left, wt, h);
        }
    }

    /**
     * A mountain range: the ridge filled, snow on every peak above {@code snowLine}, then the lee
     * (right) face of each peak in shadow - which also shades the snow on that side.
     */
    private static void range(ComicInk ink, float[] p, float bottom, int rock, float weight, float snowLine) {
        hills(ink, p, bottom, rock, weight, false);
        int m = p.length / 2;
        if (snowLine > 0) {
            int snow = ink.lit(0xFFF4F7FB);
            int last = -1;
            ink.begin();
            for (int i = 1; i < m - 1; i++) {
                float y = p[2 * i + 1];
                if (y < snowLine && y <= p[2 * i - 1] && y <= p[2 * i + 3] && i > last) {
                    float depth = Math.min((snowLine - y) * 0.75f + 3 * ink.u, (bottom - y) * 0.32f);
                    last = snowCap(ink, p, i, y + depth, depth);
                }
            }
            if (last >= 0) {
                ink.fillOnly(snow);
                edge(ink, 0.9f, rock);
            }
        }
        ink.begin();
        int win = Math.max(2, m / 12);
        for (int i = 1; i < m - 1; i++) {
            float y = p[2 * i + 1];
            if (!isPeak(p, i, win) || bottom - y < 8 * ink.u) {
                continue;
            }
            int j = i + 1;
            while (j < m - 1 && !isPeak(p, j, win)) {
                j++;
            }
            int v = i + 1;
            for (int k = i + 1; k <= j; k++) {
                if (p[2 * k + 1] > p[2 * v + 1]) {
                    v = k;
                }
            }
            float px = p[2 * i];
            float vx = p[2 * v];
            float vy = p[2 * v + 1];
            ink.moveTo(px, y);
            for (int k = i + 1; k <= v; k++) {
                ink.lineTo(p[2 * k], p[2 * k + 1]);
            }
            float fx = px + (vx - px) * ink.rand(0.12f, 0.3f);
            ink.lineTo(fx, Math.max(vy, bottom - 2 * ink.u));
            float my = y + (bottom - y) * ink.rand(0.3f, 0.5f);
            ink.lineTo(px + (fx - px) * 0.4f + (vx - px) * ink.rand(0.02f, 0.1f), my);
            ink.lineTo(px + (fx - px) * 0.15f, y + (my - y) * 0.4f);
            ink.close();
        }
        ink.colourFill(alpha(0xFF1E2246, 52));
    }

    /** Highest point (smallest y) within {@code win} points either side. */
    private static boolean isPeak(float[] p, int i, int win) {
        int m = p.length / 2;
        float y = p[2 * i + 1];
        for (int k = Math.max(0, i - win); k <= Math.min(m - 1, i + win); k++) {
            if (k != i && p[2 * k + 1] < y) {
                return false;
            }
        }
        return true;
    }

    /**
     * Adds one snow cap to the current path: along the ridge from where it crosses {@code line} left
     * of peak {@code i} to where it crosses it on the right, back along a ragged lower edge. Returns
     * the index of the last ridge point used, so a neighbouring peak under the same cap is skipped.
     */
    private static int snowCap(ComicInk ink, float[] p, int i, float line, float depth) {
        int m = p.length / 2;
        int a = i;
        while (a > 0 && p[2 * a - 1] < line) {
            a--;
        }
        int b = i;
        while (b < m - 1 && p[2 * b + 3] < line) {
            b++;
        }
        float x0 = edgeX(p, a, line, true);
        float x1 = edgeX(p, b, line, false);
        ink.moveTo(x0, line);
        for (int k = a; k <= b; k++) {
            if (p[2 * k + 1] < line) {
                ink.lineTo(p[2 * k], p[2 * k + 1]);
            }
        }
        ink.lineTo(x1, line);
        int teeth = 3 + ink.randInt(4);
        float span = x1 - x0;
        float x = x1;
        for (int k = 0; k < teeth; k++) {
            float nx = x1 - span * (k + 1f) / (teeth + 0.4f) + ink.rand(-0.06f, 0.06f) * span;
            float dip = depth * ink.rand(0.25f, 0.55f);
            float rise = depth * ink.rand(0.05f, 0.3f);
            ink.lineTo((x + nx) / 2 + ink.rand(-0.03f, 0.03f) * span, line + dip);
            ink.lineTo(nx, line - rise);
            x = nx;
        }
        ink.close();
        return b;
    }

    /** Where the ridge segment beside point {@code k} crosses {@code y}: leftward or rightward. */
    private static float edgeX(float[] p, int k, float y, boolean leftward) {
        int m = p.length / 2;
        int j = leftward ? k - 1 : k + 1;
        if (j < 0 || j >= m) {
            return p[2 * k];
        }
        float ya = p[2 * k + 1];
        float yb = p[2 * j + 1];
        if (Math.abs(yb - ya) < 0.001f) {
            return p[2 * k];
        }
        float t = Math.max(0f, Math.min(1f, (y - ya) / (yb - ya)));
        return p[2 * k] + (p[2 * j] - p[2 * k]) * t;
    }

    private static void jetty(ComicInk ink, boolean left, float y, float z) {
        float u = ink.u;
        float w = ink.w;
        float len = w * 0.3f;
        float x0 = left ? -10 : w + 10;
        float x1 = left ? len : w - len;
        int wood = ink.lit(0xFF9C7350);
        float th = 4f * u * z;
        float post = 12f * u * z;
        ink.begin();
        float x = Math.min(x0, x1) + ink.rand(4f, 12f) * u;
        while (x < Math.max(x0, x1)) {
            addRect(ink, x, y - th, x + 2.4f * u * z, y + post);
            x += ink.rand(26f, 44f) * u * z;
        }
        shapeH(ink, shade(wood, -0.2f), 1.1f);
        box(ink, Math.min(x0, x1), y - th, Math.max(x0, x1), y, wood, 1.3f);
        tint(ink, Math.min(x0, x1), y + post * 0.2f, Math.max(x0, x1), y + post * 0.9f, alpha(wood, 60));
    }

    private static void lilies(ComicInk ink, boolean left, float top, float h) {
        float u = ink.u;
        float z = zoom(ink);
        int pad = ink.lit(0xFF5F9E4E);
        float cx = left ? ink.rand(0.05f, 0.2f) * ink.w : ink.rand(0.8f, 0.95f) * ink.w;
        for (int i = 0; i < 4; i++) {
            float x = cx + ink.rand(-60f, 60f) * u * z;
            float y = top + (h - top) * ink.rand(0.55f, 0.95f);
            float r = ink.rand(8f, 14f) * u * z;
            ink.begin();
            ink.moveTo(x, y);
            ink.lineTo(x + r, y - r * 0.08f);
            ink.cubicTo(x + r, y - r * 0.5f, x + r * 0.4f, y - r * 0.38f, x, y - r * 0.38f);
            ink.cubicTo(x - r, y - r * 0.38f, x - r, y + r * 0.38f, x, y + r * 0.38f);
            ink.cubicTo(x + r * 0.6f, y + r * 0.38f, x + r, y + r * 0.3f, x + r, y + r * 0.05f);
            ink.close();
            shapeH(ink, pad, 1.1f);
            if (i == 1) {
                disc(ink, x - r * 0.2f, y - r * 0.05f, r * 0.22f, ink.lit(0xFFF4B6C8), 1f);
            }
        }
    }

    /* ================================================================ city */

    private static void city(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        float zf = isWide(ink) ? 1f : isClose(ink) ? 1.6f : 1.3f;
        sky(ink, 0, hz);
        celestial(ink, hz * 0.75f);
        skyDetail(ink, hz * 0.6f, ink.randInt(2));
        int low = skyLow(ink);
        farSkyline(ink, hz, h * 0.2f * zf, h * 0.42f * zf, mix(ink.lit(0xFF8FA3B8), low, 0.5f));
        mist(ink, 0, hz);
        float x = -ink.rand(10f, 60f) * u * z;
        while (x < w) {
            float bw = ink.rand(70f, 150f) * u * z;
            float bh = Math.min(hz - h * 0.12f, h * ink.rand(0.2f, 0.34f) * zf);
            int col = frost(ink, ink.lit(FACADE[placeIndex(ink, 43, ink.randInt(FACADE.length), FACADE.length, 5)]), 0.1f);
            building(ink, x, hz, bw, bh, col);
            x += bw + ink.rand(0f, 3f) * u * z;
        }
        street(ink, hz);
    }

    /** A pale row of far towers, some with spires; lit windows after dark. */
    private static void farSkyline(ComicInk ink, float base, float minH, float maxH, int col) {
        float u = ink.u;
        float z = zoom(ink);
        Row row = new Row(30);
        float x = -ink.rand(0f, 40f) * u * z;
        while (x < ink.w && !row.full()) {
            float bw = ink.rand(26f, 64f) * u * z;
            float bh = ink.rand(minH, maxH) * (ink.rand() < 0.2f ? 0.55f : 1f);
            if (ink.rand() < 0.1f) {
                x += bw * 0.5f;
                continue;
            }
            row.add(x, bw, bh, ink.randInt(4));
            x += bw * ink.rand(0.8f, 1.05f);
        }
        ink.begin();
        for (int i = 0; i < row.n; i++) {
            float l = row.x[i];
            float r = l + row.wd[i];
            float t = base - row.ht[i];
            addRect(ink, l, t, r, base + 2);
            if (row.col[i] == 0) {
                addRect(ink, l + row.wd[i] * 0.2f, t - row.ht[i] * 0.08f, r - row.wd[i] * 0.2f, t + 1);
                addRect(ink, l + row.wd[i] * 0.47f, t - row.ht[i] * 0.2f, l + row.wd[i] * 0.53f, t + 1);
            } else if (row.col[i] == 1) {
                ink.moveTo(l, t + 1);
                ink.lineTo(l + row.wd[i] / 2, t - row.wd[i] * 0.4f);
                ink.lineTo(r, t + 1);
                ink.close();
            }
        }
        ink.lineOnly(2.2f, hold(ink, col));
        ink.fillOnly(col);
        ink.begin();
        boolean night = !isDay(ink);
        for (int i = 0; i < row.n; i++) {
            float l = row.x[i];
            float t = base - row.ht[i];
            int cols = Math.max(2, (int) (row.wd[i] / (9f * u * z)));
            float cw = row.wd[i] / cols;
            for (int c = 0; c < cols; c++) {
                if (night) {
                    for (float y = t + 6 * u * z; y < base - 4 * u * z; y += 7 * u * z) {
                        if (ink.rand() < 0.3f) {
                            addRect(ink, l + cw * (c + 0.3f), y, l + cw * (c + 0.7f), y + 3 * u * z);
                        }
                    }
                } else if ((c & 1) == 0) {
                    addRect(ink, l + cw * (c + 0.35f), t + 5 * u * z, l + cw * (c + 0.65f), base);
                }
            }
        }
        ink.colourFill(night ? alpha(LAMP, 190) : alpha(WHITE, 45));
    }

    private static void building(ComicInk ink, float x, float base, float bw, float bh, int col) {
        float u = ink.u;
        float z = zoom(ink);
        float top = base - bh;
        box(ink, x, top, x + bw, base, col, 1.5f);
        tint(ink, x + bw * 0.86f, top, x + bw, base, alpha(0xFF241A3A, 40));
        int corn = frost(ink, shade(col, -0.2f), 0.7f);
        box(ink, x - 2 * u * z, top - 4 * u * z, x + bw + 2 * u * z, top + u * z, corn, 1.3f);
        float rr = ink.rand();
        float rx = x + bw * ink.rand(0.2f, 0.7f);
        if (rr < 0.3f) {
            waterTank(ink, rx, top - 4 * u * z, 16f * u * z);
        } else if (rr < 0.5f) {
            ink.begin();
            ink.moveTo(rx, top - 4 * u * z);
            ink.lineTo(rx, top - 34 * u * z);
            ink.moveTo(rx - 5 * u * z, top - 24 * u * z);
            ink.lineTo(rx + 5 * u * z, top - 24 * u * z);
            ink.moveTo(rx - 3 * u * z, top - 30 * u * z);
            ink.lineTo(rx + 3 * u * z, top - 30 * u * z);
            edge(ink, 1.1f, 0xFF5A6070);
        } else if (rr < 0.7f) {
            box(ink, rx, top - 11 * u * z, rx + 14 * u * z, top - 4 * u * z, frost(ink, ink.lit(0xFFB8BEC6), 0.7f), 1.1f);
        }
        float gf = Math.min(bh * 0.3f, 32f * u * z);
        float wdw = ink.rand(7f, 11f) * u * z;
        windows(ink, x + 4 * u * z, top + 8 * u * z, bw - 10 * u * z, bh - gf - 12 * u * z,
                wdw * 2.2f, wdw * 2.6f, wdw, wdw * 1.5f);
        int aw = ink.lit(AWNING[placeIndex(ink, 44, ink.randInt(AWNING.length), AWNING.length, 3)]);
        float sl = x + bw * 0.08f;
        float sr = x + bw * 0.92f;
        float at = base - gf;
        boolean lit = !isDay(ink);
        box(ink, sl, at + gf * 0.25f, sr - bw * 0.22f, base, lit ? ink.lit(0xFFE8B45A) : windowColour(ink), 1.2f);
        box(ink, sr - bw * 0.18f, at + gf * 0.2f, sr, base, ink.lit(0xFF5A3E2E), 1.2f);
        ink.begin();
        ink.moveTo(sl - 3 * u * z, at);
        ink.lineTo(sr + 3 * u * z, at);
        ink.lineTo(sr + 5 * u * z, at + gf * 0.28f);
        int sc = Math.max(3, (int) ((sr - sl) / (9 * u * z)));
        float sw = (sr - sl + 10 * u * z) / sc;
        for (int k = 0; k < sc; k++) {
            float ax = sr + 5 * u * z - sw * k;
            ink.quadTo(ax - sw / 2, at + gf * 0.4f, ax - sw, at + gf * 0.28f);
        }
        ink.close();
        shapeH(ink, frost(ink, aw, 0.5f), 1.2f);
    }

    private static void waterTank(ComicInk ink, float x, float base, float s) {
        int wood = frost(ink, ink.lit(0xFF8C5E3C), 0.6f);
        int iron = ink.lit(0xFF4A505A);
        ink.begin();
        ink.moveTo(x - s * 0.4f, base);
        ink.lineTo(x - s * 0.3f, base - s * 0.5f);
        ink.moveTo(x + s * 0.4f, base);
        ink.lineTo(x + s * 0.3f, base - s * 0.5f);
        ink.moveTo(x - s * 0.35f, base - s * 0.25f);
        ink.lineTo(x + s * 0.35f, base - s * 0.25f);
        edge(ink, 1.1f, iron);
        box(ink, x - s * 0.45f, base - s * 1.3f, x + s * 0.45f, base - s * 0.5f, wood, 1.2f);
        polyH(ink, frost(ink, iron, 0.85f), 1.2f, x - s * 0.5f, base - s * 1.3f, x, base - s * 1.65f,
                x + s * 0.5f, base - s * 1.3f);
    }

    /** Far pavement, the road, the near pavement where the cast stands, a lamp at one edge. */
    private static void street(ComicInk ink, float hz) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = zoom(ink);
        int pave = frost(ink, ink.lit(0xFFC2BCB1), 0.8f);
        int road = frost(ink, ink.lit(0xFF5E636B), 0.55f);
        float fs = hz + 5f * u * z;
        box(ink, -4, hz, w + 4, fs, pave, 1.2f);
        float rb = hz + (h - hz) * (isWide(ink) ? 0.45f : 0.55f);
        box(ink, -4, fs, w + 4, rb, road, 0);
        if (wet(ink)) {
            tint(ink, -4, fs, w + 4, rb, alpha(skyLow(ink), 50));
        }
        float y = (fs + rb) / 2;
        ink.begin();
        float x = -ink.rand(0f, 40f) * u * z;
        while (x < w) {
            addRect(ink, x, y - 1.2f * u * z, x + 26 * u * z, y + 1.2f * u * z);
            x += 50 * u * z;
        }
        ink.colourFill(alpha(snowy(ink) ? WHITE : 0xFFF2E6B0, 220));
        int curb = frost(ink, ink.lit(0xFFA8A296), 0.8f);
        box(ink, -4, rb, w + 4, rb + 3.5f * u * z, curb, 1.3f);
        ink.begin();
        addRect(ink, -4, rb + 3.5f * u * z, w + 4, h + 4);
        ink.gradient(pave, shade(pave, -0.08f), rb, h);
        ink.begin();
        float j1 = rb + (h - rb) * ink.rand(0.3f, 0.4f);
        ink.moveTo(-4, j1);
        ink.lineTo(w + 4, j1);
        float jx = ink.rand(20f, 60f) * u * z;
        while (jx < w) {
            float lean = (jx - w / 2) * 0.12f;
            ink.moveTo(jx, rb + 3.5f * u * z);
            ink.lineTo(jx + lean, h + 4);
            jx += ink.rand(70f, 130f) * u * z;
        }
        edge(ink, 0.8f, pave);
        if (wet(ink)) {
            ink.begin();
            for (int i = 0; i < 4; i++) {
                float px = ink.rand() * w;
                float py = rb + (h - rb) * ink.rand(0.3f, 0.9f);
                float r = ink.rand(20f, 45f) * u * z;
                addOval(ink, px - r, py - r * 0.18f, px + r, py + r * 0.18f);
            }
            ink.colourFill(alpha(skyLow(ink), 150));
        }
        if (isWide(ink) || ink.rand() < 0.5f) {
            boolean left = ink.rand() < 0.5f;
            float lx = left ? ink.rand(0.03f, 0.08f) * w : ink.rand(0.92f, 0.97f) * w;
            lampPost(ink, lx, rb + (h - rb) * 0.25f, (rb - h * 0.12f) * 0.9f, !isDay(ink));
        }
    }

    /* ================================================================ rooftop */

    private static void rooftop(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        float zs = (float) Math.sqrt(z);
        sky(ink, 0, hz);
        celestial(ink, hz * 0.7f);
        skyDetail(ink, hz * 0.6f, ink.randInt(3));
        int low = skyLow(ink);
        float deck = hz + 3 * u * z;
        float par = hz - 20f * u * z;
        if (!isDay(ink)) {
            glow(ink, w / 2, par, w * 0.7f, 0.12f * h, 0xFFFFB86B, 70);
        }
        farSkyline(ink, par - 12 * u * z, 0.1f * h, 0.32f * h, mix(ink.lit(0xFF8A9AB4), low, 0.55f));
        mist(ink, 0, par);
        float x = -ink.rand(0f, 50f) * u * z;
        while (x < w) {
            float bw = ink.rand(55f, 130f) * u * z;
            float bh = ink.rand(14f, 75f) * u * z;
            int col = mix(ink.lit(FACADE[placeIndex(ink, 45, ink.randInt(FACADE.length), FACADE.length, 4)]), low, 0.3f);
            float top = par - bh;
            box(ink, x, top, x + bw, par + 2 * u, col, 1.2f);
            tint(ink, x + bw * 0.82f, top, x + bw, par + 2 * u, alpha(0xFF1A1830, 35));
            box(ink, x - 1.5f * u * z, top - 3f * u * z, x + bw + 1.5f * u * z, top + u, frost(ink, shade(col, -0.2f), 0.8f), 1.1f);
            windows(ink, x + 4 * u * z, top + 6 * u * z, bw - 8 * u * z, Math.max(8 * u * z, bh - 6 * u * z),
                    15f * u * z, 17f * u * z, 7f * u * z, 9f * u * z);
            if (ink.rand() < 0.35f) {
                waterTank(ink, x + bw * ink.rand(0.2f, 0.8f), top - 3f * u * z, 16f * u * zs);
            }
            x += bw + ink.rand(6f, 40f) * u * z;
        }
        int brick = frost(ink, ink.lit(0xFFA9573F), 0.2f);
        int coping = frost(ink, ink.lit(0xFFC9C2B6), 0.85f);
        box(ink, -4, par, w + 4, deck, brick, 1.4f);
        float course = 4.5f * u * z;
        ink.begin();
        int row = 0;
        for (float y = par + 3 * u * z + course; y < deck - u; y += course, row++) {
            ink.moveTo(-4, y);
            ink.lineTo(w + 4, y);
            float bl = 11f * u * z;
            for (float bx = -4 + (row % 2) * bl * 0.5f; bx < w; bx += bl * ink.rand(0.9f, 1.1f)) {
                ink.moveTo(bx, y - course);
                ink.lineTo(bx, y);
            }
        }
        ink.colourLine(0.8f, alpha(shade(brick, -0.35f), 150));
        tint(ink, -4, par, w + 4, par + 5 * u * z, alpha(0xFF1A1830, 50));
        box(ink, -4, par - 3.5f * u * z, w + 4, par + 3f * u * z, coping, 1.4f);
        int tar = frost(ink, ink.lit(0xFF8C8884), 0.85f);
        ink.begin();
        addRect(ink, -4, deck, w + 4, h + 4);
        ink.gradient(shade(tar, -0.12f), tar, deck, h);
        tint(ink, -4, deck, w + 4, deck + 7 * u * z, alpha(0xFF1A1830, 40));
        floorLines(ink, deck, w * ink.rand(0.35f, 0.65f), 7, 0, mix(tar, ink.ink, 0.3f), true);
        ink.begin();
        for (int i = 0; i < 30; i++) {
            float gx = ink.rand() * w;
            float t = ink.rand();
            float gy = deck + (h - deck) * t;
            float r = (0.6f + 1.6f * t) * u * z * ink.rand(0.6f, 1.2f);
            addCircle(ink, gx, gy, r);
        }
        ink.colourFill(alpha(shade(tar, -0.35f), 120));
        if (wet(ink)) {
            ink.begin();
            for (int i = 0; i < 3; i++) {
                float px = ink.rand() * w;
                float py = deck + (h - deck) * ink.rand(0.25f, 0.9f);
                float r = ink.rand(24f, 50f) * u * z;
                addOval(ink, px - r, py - r * 0.16f, px + r, py + r * 0.16f);
            }
            ink.colourFill(alpha(low, 140));
        }
        boolean left = ink.rand() < 0.5f;
        float side = left ? 1 : -1;
        int metal = frost(ink, ink.lit(0xFFB4BAC2), 0.8f);
        int door = ink.lit(0xFF5E6C7A);
        float hx = left ? ink.rand(0.02f, 0.12f) * w : ink.rand(0.88f, 0.98f) * w;
        float hb = deck + (h - deck) * 0.3f;
        float hw = 70f * u * zs;
        float hh = 62f * u * zs;
        box(ink, hx - hw / 2, hb - hh, hx + hw / 2, hb, brick, 1.5f);
        box(ink, hx - hw * 0.58f, hb - hh - 5 * u * zs, hx + hw * 0.58f, hb - hh + u, coping, 1.4f);
        float dw = hw * 0.36f;
        float dx = hx - side * hw * 0.12f;
        box(ink, dx - dw / 2, hb - hh * 0.72f, dx + dw / 2, hb, door, 1.2f);
        disc(ink, dx + side * dw * 0.3f, hb - hh * 0.36f, 1.4f * u * zs, metal, 0.7f);
        float lx = dx;
        float ly = hb - hh * 0.82f;
        if (!isDay(ink)) {
            glow(ink, lx, ly, 26 * u * zs, 20 * u * zs, LAMP, 120);
        }
        box(ink, lx - 4 * u * zs, ly - 2 * u * zs, lx + 4 * u * zs, ly + 2 * u * zs, isDay(ink) ? metal : LAMP, 0.9f);
        ink.begin();
        if (left) {
            addRect(ink, hx + hw * 0.2f, hb - hh, hx + hw / 2, hb);
        } else {
            addRect(ink, hx - hw / 2, hb - hh, hx - hw * 0.2f, hb);
        }
        ink.colourFill(alpha(0xFF1A1830, 45));
        float ax = left ? ink.rand(0.82f, 0.95f) * w : ink.rand(0.05f, 0.18f) * w;
        float ab = deck + (h - deck) * 0.22f;
        float aw = 46f * u * zs;
        float ah = 30f * u * zs;
        box(ink, ax - aw / 2, ab - ah, ax + aw / 2, ab, metal, 1.4f);
        disc(ink, ax - aw * 0.18f, ab - ah * 0.5f, ah * 0.36f, shade(metal, -0.25f), 1f);
        ink.begin();
        for (int k = 0; k < 4; k++) {
            float yy = ab - ah * (0.2f + 0.2f * k);
            ink.moveTo(ax + aw * 0.12f, yy);
            ink.lineTo(ax + aw * 0.42f, yy);
        }
        edge(ink, 0.8f, metal);
        tint(ink, ax + aw * 0.3f, ab - ah, ax + aw / 2, ab, alpha(0xFF1A1830, 40));
        int vents = 1 + ink.randInt(3);
        for (int k = 0; k < vents; k++) {
            float vx = ax + side * -1 * ink.rand(40f, 120f) * u * zs;
            float vb = deck + (h - deck) * ink.rand(0.08f, 0.18f);
            float vw = ink.rand(4f, 7f) * u * zs;
            float vh = ink.rand(12f, 26f) * u * zs;
            box(ink, vx - vw / 2, vb - vh, vx + vw / 2, vb, metal, 1.1f);
            ink.begin();
            addOval(ink, vx - vw, vb - vh - vw * 0.7f, vx + vw, vb - vh + vw * 0.3f);
            shapeH(ink, metal, 1.1f);
        }
        if (!isDay(ink)) {
            float x0 = hx + side * hw * 0.5f;
            float y0 = hb - hh - 3 * u * zs;
            float x1 = ax;
            float y1 = ab - ah - 26 * u * zs;
            lineH(ink, x1, ab - ah, x1, y1, 1.1f, 0xFF6A6F7A);
            float sag = 26 * u * zs;
            ink.begin();
            ink.moveTo(x0, y0);
            ink.quadTo((x0 + x1) / 2, Math.max(y0, y1) + sag, x1, y1);
            ink.lineOnly(0.9f, 0xFF3A3A44);
            int bulbs = 9 + ink.randInt(4);
            for (int k = 1; k < bulbs; k++) {
                float t = k / (float) bulbs;
                float bx = (1 - t) * (1 - t) * x0 + 2 * (1 - t) * t * (x0 + x1) / 2 + t * t * x1;
                float by = (1 - t) * (1 - t) * y0 + 2 * (1 - t) * t * (Math.max(y0, y1) + sag) + t * t * y1;
                glow(ink, bx, by + 2 * u, 7 * u * zs, 7 * u * zs, LAMP, 90);
            }
            ink.begin();
            for (int k = 1; k < bulbs; k++) {
                float t = k / (float) bulbs;
                float bx = (1 - t) * (1 - t) * x0 + 2 * (1 - t) * t * (x0 + x1) / 2 + t * t * x1;
                float by = (1 - t) * (1 - t) * y0 + 2 * (1 - t) * t * (Math.max(y0, y1) + sag) + t * t * y1;
                addCircle(ink, bx, by + 2 * u, 1.6f * u * zs);
            }
            shapeH(ink, LAMP, 0.6f);
        }
    }

    /* ================================================================ forest */

    private static void forest(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz);
        celestial(ink, hz * 0.7f);
        skyDetail(ink, hz * 0.6f, ink.randInt(2));
        int low = skyLow(ink);
        int far = frost(ink, mix(ink.lit(0xFF6F9F78), low, 0.5f), 0.5f);
        bumpBand(ink, -10, w + 10, hz - 0.1f * h * z, 12 * u * z, 30 * u * z, hz + 2 * u, far, 0, 1.1f);
        float zp = (float) Math.pow(z, 0.7);
        ink.begin();
        int clusters = 3 + ink.randInt(3);
        for (int c = 0; c < clusters; c++) {
            float ccx = ink.rand(-0.05f, 1.05f) * w;
            float ccw = ink.rand(60f, 170f) * u * zp;
            int k = 3 + ink.randInt(isClose(ink) ? 3 : 7);
            for (int i = 0; i < k; i++) {
                float d = ink.rand(-0.5f, 0.5f);
                float sh = ink.rand(30f, 70f) * u * zp * (0.6f + 0.4f * (1f - Math.abs(d) * 2f));
                spire(ink, ccx + d * ccw, hz + u, sh);
            }
        }
        for (int i = 0; i < 6; i++) {
            spire(ink, ink.rand(-0.02f, 1.02f) * w, hz + u, ink.rand(22f, 45f) * u * zp);
        }
        int far2 = mix(far, ink.lit(0xFF3F6E55), 0.35f);
        ink.lineOnly(2f, hold(ink, far2));
        ink.fillOnly(far2);
        mist(ink, 0, hz);
        int ground = frost(ink, ink.lit(0xFF6E9A4E), 0.85f);
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(ground, 0.1f), ground, hz, h);
        ink.begin();
        ink.moveTo(-4, hz);
        ink.lineTo(w + 4, hz);
        edge(ink, 1.1f, ground);
        int dirt = frost(ink, ink.lit(0xFFC9A673), 0.7f);
        float px = ink.rand(0.35f, 0.65f) * w;
        float bend = ink.rand(-0.25f, 0.25f) * w;
        float bl = ink.rand(0.15f, 0.3f) * w;
        float br = ink.rand(0.7f, 0.85f) * w;
        ink.begin();
        ink.moveTo(px - 4 * u * z, hz);
        ink.cubicTo(px + bend, hz + (h - hz) * 0.35f, bl - bend * 0.5f, h - (h - hz) * 0.3f, bl, h + 4);
        ink.lineTo(br, h + 4);
        ink.cubicTo(br - bend * 0.3f, h - (h - hz) * 0.3f, px + bend + 30 * u * z, hz + (h - hz) * 0.35f,
                px + 4 * u * z, hz);
        ink.close();
        shapeH(ink, dirt, 1.2f);
        int[] leaves = {0xFF4E8A4A, 0xFF6A9A45, 0xFF3F7A55, 0xFF2F6A4A};
        int trees = isClose(ink) ? 4 : 7 + ink.randInt(4);
        float cl = ink.rand(0.15f, 0.85f) * w;
        for (int i = 0; i < trees; i++) {
            float tx = ink.rand() < 0.45f ? cl + ink.rand(-0.15f, 0.15f) * w : ink.rand(-0.05f, 1.05f) * w;
            float th = h * ink.rand(0.26f, 0.42f) * (float) Math.pow(z, 0.7);
            float tb = hz + ink.rand(0f, 6f) * u * z;
            int leaf = frost(ink, ink.lit(leaves[ink.randInt(leaves.length)]), 0.4f);
            if (ink.rand() < 0.55f) {
                conifer(ink, tx, tb, th * 1.15f, leaf, 1.4f);
            } else {
                roundTree(ink, tx, tb, th, shade(leaf, 0.08f), 1.4f);
            }
        }
        tufts(ink, hz + 6 * u, h, isClose(ink) ? 10 : 26, ground, (float) Math.sqrt(z));
        if (!isClose(ink)) {
            for (int s = 0; s < 2; s++) {
                float bx = s == 0 ? ink.rand(-0.04f, 0.06f) * w : ink.rand(0.94f, 1.04f) * w;
                float tw = ink.rand(16f, 26f) * u * z;
                int bark = ink.lit(0xFF5E4030);
                ink.begin();
                ink.moveTo(bx - tw, h + 4);
                ink.quadTo(bx - tw * 0.8f, h * 0.5f, bx - tw * 0.7f, -4);
                ink.lineTo(bx + tw * 0.7f, -4);
                ink.quadTo(bx + tw * 0.8f, h * 0.5f, bx + tw, h + 4);
                ink.close();
                shapeH(ink, bark, 1.8f);
                ink.begin();
                for (int k = 0; k < 5; k++) {
                    float yy = ink.rand(0.1f, 0.9f) * h;
                    float xx = bx + ink.rand(-0.4f, 0.3f) * tw;
                    ink.moveTo(xx, yy);
                    ink.quadTo(xx + tw * 0.1f, yy + 12 * u * z, xx, yy + ink.rand(18f, 40f) * u * z);
                }
                edge(ink, 1f, bark);
                tint(ink, bx + tw * 0.25f, -4, bx + tw, h + 4, alpha(0xFF140C10, 50));
                int leaf = frost(ink, ink.lit(0xFF3F7A45), 0.4f);
                int n = 6;
                float[] c = new float[n * 3];
                for (int k = 0; k < n; k++) {
                    c[3 * k] = bx + ink.rand(-1.6f, 1.6f) * tw * 3;
                    c[3 * k + 1] = ink.rand(-0.06f, 0.08f) * h;
                    c[3 * k + 2] = ink.rand(22f, 40f) * u * z;
                }
                puff(ink, c, n, leaf, 1.4f);
                puffShade(ink, c, n, 0.15f, 0.3f, 0.65f, alpha(0xFF0B2A1A, 60));
                bushes(ink, bx + (s == 0 ? tw * 2 : -tw * 2), h + 2, 30 * u * z, ground);
            }
        }
        if (isDay(ink) && clearSky(ink)) {
            for (int k = 0; k < 3; k++) {
                float sx = ink.rand(0.15f, 0.85f) * w;
                float sw = ink.rand(14f, 34f) * u * z;
                ink.begin();
                ink.moveTo(sx, -4);
                ink.lineTo(sx + sw, -4);
                ink.lineTo(sx + sw * 2.4f + 0.2f * h, h * 0.95f);
                ink.lineTo(sx + sw * 0.6f + 0.2f * h, h * 0.95f);
                ink.close();
                ink.colourFill(alpha(0xFFFFF6C8, 34));
            }
        }
        if (ink.isNight() && !wet(ink) && !snowy(ink)) {
            fireflies(ink, hz - 0.15f * h, h * 0.95f, isClose(ink) ? 8 : 16);
        }
    }

    /** Adds one far spruce silhouette to the current path: a narrow spire with two ragged tiers. */
    private static void spire(ComicInk ink, float x, float base, float ht) {
        float bw = ht * ink.rand(0.2f, 0.28f);
        float y = base - ht;
        ink.moveTo(x, y);
        ink.lineTo(x + bw * 0.42f, y + ht * 0.34f);
        ink.lineTo(x + bw * 0.22f, y + ht * 0.34f);
        ink.lineTo(x + bw * 0.72f, y + ht * 0.68f);
        ink.lineTo(x + bw * 0.4f, y + ht * 0.68f);
        ink.lineTo(x + bw, base);
        ink.lineTo(x - bw, base);
        ink.lineTo(x - bw * 0.4f, y + ht * 0.68f);
        ink.lineTo(x - bw * 0.72f, y + ht * 0.68f);
        ink.lineTo(x - bw * 0.22f, y + ht * 0.34f);
        ink.lineTo(x - bw * 0.42f, y + ht * 0.34f);
        ink.close();
    }

    private static void bushes(ComicInk ink, float x, float base, float r, int ground) {
        int n = 4;
        float[] c = new float[n * 3];
        for (int k = 0; k < n; k++) {
            c[3 * k] = x + ink.rand(-1.4f, 1.4f) * r;
            c[3 * k + 2] = r * ink.rand(0.6f, 1f);
            c[3 * k + 1] = base - c[3 * k + 2] * ink.rand(0.3f, 0.7f);
        }
        int leaf = frost(ink, ink.lit(0xFF4F8A40), 0.4f);
        puff(ink, c, n, leaf, 1.4f);
        puffShade(ink, c, n, 0.2f, 0.25f, 0.65f, alpha(0xFF0B2A1A, 55));
    }

    private static void fireflies(ComicInk ink, float top, float bottom, int n) {
        float u = ink.u;
        for (int i = 0; i < n; i++) {
            float x = ink.rand() * ink.w;
            float y = top + (bottom - top) * ink.rand();
            float r = ink.rand(1f, 1.8f) * u;
            glow(ink, x, y, r * 6, r * 6, 0xFFE8FF7A, 140);
            ink.begin();
            addCircle(ink, x, y, r);
            ink.colourFill(0xFFF6FFB8);
        }
    }

    /* ================================================================ mountain */

    private static void mountain(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        float zs = (float) Math.sqrt(z);
        sky(ink, 0, hz);
        celestial(ink, hz * 0.6f);
        skyDetail(ink, hz * 0.55f, 1 + ink.randInt(2));
        int low = skyLow(ink);
        int farC = mix(ink.lit(0xFF8E9CC4), low, 0.5f);
        float[] fp = ridge(ink, -20, w + 20, 5, hz - 0.3f * h * zs, hz - 0.12f * h * zs, 3, 0.28f);
        range(ink, fp, hz + 2 * u, farC, 1f, hz - 0.22f * h * zs);
        float pk = ink.rand(0.25f, 0.75f) * w;
        float pkY = h * ink.rand(0.1f, 0.17f) + (isClose(ink) ? 0.1f * h : 0);
        float half = w * ink.rand(0.24f, 0.32f) * zs;
        massif(ink, pk, pkY, half, hz + 2 * u, mix(ink.lit(0xFF8A8898), low, 0.2f));
        mist(ink, 0, hz);
        int midC = frost(ink, mix(ink.lit(0xFF4F7A60), low, 0.25f), 0.7f);
        float[] mp = ridge(ink, -20, w + 20, 4, hz - 0.1f * h * z, hz - 0.03f * h * z, 2, 0.18f);
        hills(ink, mp, hz + 4 * u * z, midC, 1.3f, true);
        int pine = frost(ink, shade(midC, -0.2f), 0.4f);
        int groups = isClose(ink) ? 2 : 3 + ink.randInt(3);
        int mm = mp.length / 2;
        for (int g = 0; g < groups; g++) {
            int at = 1 + ink.randInt(mm - 2);
            int cnt = 2 + ink.randInt(4);
            for (int k = 0; k < cnt; k++) {
                int idx = Math.max(0, Math.min(mm - 1, at + k - cnt / 2));
                float tx = mp[2 * idx] + ink.rand(-6f, 6f) * u * z;
                float ty = mp[2 * idx + 1] + ink.rand(4f, 10f) * u * z;
                conifer(ink, tx, ty, ink.rand(16f, 30f) * u * z, pine, 1.1f);
            }
        }
        int meadow = frost(ink, ink.lit(0xFF8FAE68), 0.9f);
        float mt = hz + 3 * u * z;
        ink.begin();
        addRect(ink, -4, mt, w + 4, h + 4);
        ink.gradient(shade(meadow, 0.08f), shade(meadow, -0.05f), mt, h);
        ink.begin();
        ink.moveTo(-4, mt);
        ink.lineTo(w + 4, mt);
        edge(ink, 1.2f, meadow);
        ink.begin();
        for (int i = 0; i < 7; i++) {
            float t = ink.rand();
            float py = mt + (h - mt) * (0.08f + 0.9f * t);
            float pw = (30f + 120f * t) * u * zs * ink.rand(0.6f, 1.4f);
            float px = ink.rand(-0.05f, 1.05f) * w;
            addOval(ink, px - pw, py - pw * 0.08f, px + pw, py + pw * 0.08f);
        }
        ink.colourFill(alpha(shade(meadow, -0.25f), 60));
        int dirt = frost(ink, ink.lit(0xFFB89A72), 0.6f);
        float tx = ink.rand(0.25f, 0.75f) * w;
        float tb = ink.rand(0.2f, 0.8f) * w;
        trail(ink, tx, mt, tx + ink.rand(-0.35f, 0.35f) * w, mt + (h - mt) * ink.rand(0.3f, 0.6f), tb, h + 4,
                1.5f * u * z, 70f * u * z, dirt);
        tufts(ink, mt + 4 * u, h, isClose(ink) ? 8 : 22, meadow, zs);
        if (!snowy(ink)) {
            int[] petals = {0xFFF4E36B, 0xFFFFFFFF, 0xFFF29BB5, 0xFFB79BE8};
            for (int c = 0; c < 4; c++) {
                float cx = ink.rand(0.05f, 0.95f) * w;
                float cy = mt + (h - mt) * ink.rand(0.2f, 0.9f);
                float spread = ink.rand(30f, 80f) * u * zs;
                int col = ink.lit(petals[ink.randInt(petals.length)]);
                ink.begin();
                int k = 6 + ink.randInt(9);
                for (int i = 0; i < k; i++) {
                    float fx = cx + ink.rand(-1f, 1f) * spread;
                    float fy = cy + ink.rand(-0.25f, 0.25f) * spread;
                    addCircle(ink, fx, fy, ink.rand(1f, 2.2f) * u * zs);
                }
                ink.colourFill(col);
            }
        }
        int stone = frost(ink, ink.lit(0xFF9A968E), 0.6f);
        for (int s = 0; s < 2; s++) {
            if (ink.rand() < 0.75f) {
                float bx = s == 0 ? ink.rand(0f, 0.12f) * w : ink.rand(0.88f, 1f) * w;
                float bs = ink.rand(28f, 52f) * u * z;
                boulder(ink, bx, h * ink.rand(0.92f, 1f), bs, stone);
            }
        }
    }

    /**
     * A path running into the distance: a centre curve from (x0,y0) through (cx,cy) to (x1,y1),
     * {@code w0} wide at the far end and {@code w1} at the near end, widening with distance.
     */
    private static void trail(ComicInk ink, float x0, float y0, float cx, float cy, float x1, float y1,
                              float w0, float w1, int col) {
        int steps = 14;
        float[] lx = new float[(steps + 1) * 2];
        float[] rx = new float[(steps + 1) * 2];
        for (int s = 0; s <= steps; s++) {
            float t = s / (float) steps;
            float mt = 1 - t;
            float bx = mt * mt * x0 + 2 * mt * t * cx + t * t * x1;
            float by = mt * mt * y0 + 2 * mt * t * cy + t * t * y1;
            float hw = (w0 + (w1 - w0) * t * t) / 2f;
            lx[2 * s] = bx - hw;
            lx[2 * s + 1] = by;
            rx[2 * s] = bx + hw;
            rx[2 * s + 1] = by;
        }
        ink.begin();
        ink.moveTo(lx[0], lx[1]);
        for (int s = 1; s <= steps; s++) {
            ink.lineTo(lx[2 * s], lx[2 * s + 1]);
        }
        for (int s = steps; s >= 0; s--) {
            ink.lineTo(rx[2 * s], rx[2 * s + 1]);
        }
        ink.close();
        shapeH(ink, col, 1.1f);
        ink.begin();
        for (int i = 0; i < 10; i++) {
            float t = ink.rand(0.2f, 1f);
            int s = Math.min(steps - 1, (int) (t * steps));
            float a = ink.rand(0.15f, 0.85f);
            float x = lx[2 * s] + (rx[2 * s] - lx[2 * s]) * a;
            float y = lx[2 * s + 1];
            float r = (0.6f + 2.2f * t * t) * ink.u * ink.rand(0.7f, 1.3f);
            addOval(ink, x - r * 1.6f, y - r, x + r * 1.6f, y + r);
        }
        ink.colourFill(alpha(shade(col, -0.3f), 120));
    }

    /** Midpoint displacement over an existing polyline: {@code levels} halvings, {@code rough} of each span. */
    private static float[] displace(ComicInk ink, float[] p, int levels, float rough) {
        for (int l = 0; l < levels; l++) {
            int m = p.length / 2;
            float[] q = new float[(2 * m - 1) * 2];
            for (int i = 0; i < m; i++) {
                q[4 * i] = p[2 * i];
                q[4 * i + 1] = p[2 * i + 1];
                if (i < m - 1) {
                    float dx = p[2 * i + 2] - p[2 * i];
                    q[4 * i + 2] = p[2 * i] + dx * ink.rand(0.4f, 0.6f);
                    q[4 * i + 3] = (p[2 * i + 1] + p[2 * i + 3]) / 2f + ink.rand(-1f, 1f) * rough * Math.abs(dx);
                }
            }
            p = q;
        }
        return p;
    }

    /** The hero peak: shoulders either side, a summit, snow on its top third, a shadowed lee face. */
    private static void massif(ComicInk ink, float px, float py, float half, float base, int col) {
        float d = base - py;
        float[] p = {
                px - half * 1.9f, base,
                px - half * 1.05f, py + d * ink.rand(0.45f, 0.6f),
                px - half * 0.62f, py + d * ink.rand(0.36f, 0.46f),
                px - half * 0.25f, py + d * ink.rand(0.1f, 0.18f),
                px, py,
                px + half * 0.3f, py + d * ink.rand(0.14f, 0.24f),
                px + half * 0.7f, py + d * ink.rand(0.3f, 0.42f),
                px + half * 1.1f, py + d * ink.rand(0.5f, 0.62f),
                px + half * 2f, base};
        p = displace(ink, p, 3, 0.09f);
        range(ink, p, base, col, 1.4f, py + d * 0.34f);
    }

    private static void boulder(ComicInk ink, float x, float base, float s, int col) {
        polyH(ink, col, 1.5f, x - s, base, x - s * 0.8f, base - s * 0.55f, x - s * 0.2f, base - s * 0.8f,
                x + s * 0.5f, base - s * 0.7f, x + s, base - s * 0.2f, x + s * 1.05f, base);
        ink.begin();
        ink.moveTo(x + s * 0.05f, base - s * 0.78f);
        ink.lineTo(x + s * 0.2f, base - s * 0.3f);
        ink.lineTo(x + s * 0.1f, base);
        ink.lineTo(x + s * 1.05f, base);
        ink.lineTo(x + s, base - s * 0.2f);
        ink.lineTo(x + s * 0.5f, base - s * 0.7f);
        ink.close();
        ink.colourFill(alpha(0xFF1A1830, 55));
        ink.begin();
        ink.moveTo(x + s * 0.05f, base - s * 0.78f);
        ink.lineTo(x + s * 0.2f, base - s * 0.3f);
        ink.lineTo(x + s * 0.1f, base);
        edge(ink, 1f, col);
    }

    /* ================================================================ desert */

    private static void desert(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        sky(ink, 0, hz + 2 * u);
        if (isDay(ink) && clearSky(ink)) {
            ink.begin();
            addRect(ink, -4, hz * 0.6f, w + 4, hz + 2 * u);
            ink.gradient(alpha(0xFFF8E4C0, 0), alpha(0xFFF8E4C0, 200), hz * 0.6f, hz);
        }
        float[] sun = celestial(ink, hz);
        if (!clearSky(ink) || ink.rand() < 0.4f) {
            skyDetail(ink, hz * 0.7f, 1);
        } else if (ink.isNight()) {
            stars(ink, hz, 80);
        }
        int low = skyLow(ink);
        int mesa = frost(ink, mix(ink.lit(0xFFC97B5A), low, 0.45f), 0.5f);
        int count = isClose(ink) ? 1 : 2 + ink.randInt(2);
        for (int i = 0; i < count; i++) {
            float mx = ink.rand(0.05f, 0.95f) * w;
            float zp = (float) Math.pow(z, 0.75);
            float mw = ink.rand(60f, 150f) * u * zp;
            float mh = ink.rand(50f, 100f) * u * zp;
            butte(ink, mx, hz + 2 * u, mw, mh, mesa);
        }
        mist(ink, 0, hz);
        int[] sands = {0xFFF0C98A, 0xFFE8B874, 0xFFE1A964};
        float[] tops = {hz - 0.05f * h * z, hz + (h - hz) * 0.12f, hz + (h - hz) * 0.42f};
        for (int k = 0; k < 3; k++) {
            int sand = frost(ink, ink.lit(sands[k]), 0.85f);
            if (k == 0) {
                sand = mix(sand, low, 0.25f);
            }
            float[] p = ridge(ink, -30, w + 30, 2 + ink.randInt(2), tops[k] - 0.05f * h * z, tops[k] + 0.03f * h,
                    2, 0.08f);
            hills(ink, p, h + 4, sand, 1.2f + 0.2f * k, true);
            int m = p.length / 2;
            ink.begin();
            boolean any = false;
            for (int i = 1; i < m - 1; i++) {
                if (p[2 * i + 1] <= p[2 * i - 1] && p[2 * i + 1] <= p[2 * i + 3]) {
                    int j = i;
                    while (j < m - 1 && p[2 * j + 3] >= p[2 * j + 1]) {
                        j++;
                    }
                    float vx = p[2 * j];
                    float vy = p[2 * j + 1];
                    ink.moveTo(p[2 * i], p[2 * i + 1]);
                    for (int q = i + 1; q <= j; q++) {
                        ink.lineTo(p[2 * q], p[2 * q + 1]);
                    }
                    ink.quadTo(vx - (vx - p[2 * i]) * 0.5f, vy + (vy - p[2 * i + 1]) * 0.2f + 6 * u * z,
                            p[2 * i], p[2 * i + 1]);
                    ink.close();
                    any = true;
                }
            }
            if (any) {
                ink.colourFill(alpha(ink.lit(0xFFB0683E), 90));
            }
            if (k == 2) {
                ink.begin();
                for (int i = 0; i < (isClose(ink) ? 6 : 14); i++) {
                    float rx = ink.rand() * w;
                    float ry = tops[k] + 0.06f * h + (h - tops[k]) * ink.rand(0f, 0.8f);
                    float l = ink.rand(14f, 36f) * u * z;
                    ink.moveTo(rx - l / 2, ry);
                    ink.quadTo(rx, ry - l * 0.18f, rx + l / 2, ry);
                    ink.moveTo(rx - l * 0.4f, ry + 3 * u * z);
                    ink.quadTo(rx, ry + 3 * u * z - l * 0.14f, rx + l * 0.4f, ry + 3 * u * z);
                }
                edge(ink, 0.9f, sand);
            }
        }
        if (ink.rand() < 0.7f && !isClose(ink)) {
            boolean left = ink.rand() < 0.5f;
            float cx = left ? ink.rand(0.04f, 0.14f) * w : ink.rand(0.86f, 0.96f) * w;
            cactus(ink, cx, h * ink.rand(0.9f, 0.97f), ink.rand(0.32f, 0.42f) * h * (float) Math.sqrt(z));
        }
        if (ink.rand() < 0.5f && isWide(ink)) {
            cactus(ink, ink.rand(0.25f, 0.75f) * w, hz + 0.06f * h, 0.08f * h);
        }
        int rock = frost(ink, ink.lit(0xFFB08A6A), 0.6f);
        for (int i = 0; i < 3; i++) {
            float rx = ink.rand() * w;
            float ry = hz + (h - hz) * ink.rand(0.5f, 1f);
            float s = ink.rand(4f, 9f) * u * z;
            boulder(ink, rx, ry, s, rock);
        }
    }

    private static void butte(ComicInk ink, float x, float base, float wd, float ht, int col) {
        float u = ink.u;
        float t = base - ht;
        float[] xy = {x - wd * 0.75f, base, x - wd * 0.52f, t + ht * 0.45f, x - wd * 0.45f, t + ht * 0.1f,
                x - wd * 0.42f, t, x + wd * 0.38f, t + ink.rand(-2f, 2f) * u, x + wd * 0.44f, t + ht * 0.15f,
                x + wd * 0.5f, t + ht * 0.5f, x + wd * 0.8f, base};
        polyH(ink, col, 1.2f, xy);
        ink.begin();
        ink.moveTo(x + wd * 0.18f, t);
        ink.lineTo(x + wd * 0.38f, t);
        ink.lineTo(x + wd * 0.44f, t + ht * 0.15f);
        ink.lineTo(x + wd * 0.5f, t + ht * 0.5f);
        ink.lineTo(x + wd * 0.8f, base);
        ink.lineTo(x + wd * 0.3f, base);
        ink.lineTo(x + wd * 0.22f, t + ht * 0.4f);
        ink.close();
        ink.colourFill(alpha(0xFF5A2840, 60));
        ink.begin();
        for (int k = 0; k < 4; k++) {
            float f = 0.12f + 0.2f * k + ink.rand(-0.04f, 0.04f);
            float yy = t + ht * f;
            float half = wd * (0.42f + 0.12f * f * f) - wd * 0.04f;
            float x0 = x - half * ink.rand(0.7f, 0.98f);
            float x1 = x + half * ink.rand(0.3f, 0.95f);
            ink.moveTo(x0, yy);
            ink.lineTo(x1, yy + ink.rand(-1f, 1f) * u);
        }
        ink.colourLine(2.4f, alpha(shade(col, -0.18f), 170));
        ink.begin();
        ink.moveTo(x - wd * 0.42f, t + 1.5f * u);
        ink.lineTo(x + wd * 0.38f, t + 1.5f * u);
        ink.colourLine(1.4f, alpha(shade(col, 0.25f), 200));
    }

    private static void cactus(ComicInk ink, float x, float base, float ht) {
        int green = frost(ink, ink.lit(0xFF5E9A5A), 0.3f);
        float u = ink.u;
        float tw = ht * 0.09f;
        float armL = ht * ink.rand(0.35f, 0.55f);
        float armR = ht * ink.rand(0.45f, 0.65f);
        ink.begin();
        ink.roundRectPath(x - tw, base - ht, x + tw, base + tw, tw);
        ink.lineOnly(2.6f, hold(ink, green));
        ink.fillOnly(green);
        ink.begin();
        ink.moveTo(x - tw * 0.5f, base - armL);
        ink.lineTo(x - tw * 2.6f, base - armL);
        ink.quadTo(x - tw * 3.6f, base - armL, x - tw * 3.6f, base - armL - tw);
        ink.lineTo(x - tw * 3.6f, base - armL - ht * 0.28f);
        ink.quadTo(x - tw * 3.6f, base - armL - ht * 0.28f - tw, x - tw * 2.8f, base - armL - ht * 0.28f - tw);
        ink.quadTo(x - tw * 2f, base - armL - ht * 0.28f - tw, x - tw * 2f, base - armL - ht * 0.28f);
        ink.lineTo(x - tw * 2f, base - armL - tw * 1.6f);
        ink.lineTo(x - tw * 0.5f, base - armL - tw * 1.6f);
        ink.close();
        ink.moveTo(x + tw * 0.5f, base - armR);
        ink.lineTo(x + tw * 2.6f, base - armR);
        ink.quadTo(x + tw * 3.6f, base - armR, x + tw * 3.6f, base - armR - tw);
        ink.lineTo(x + tw * 3.6f, base - armR - ht * 0.22f);
        ink.quadTo(x + tw * 3.6f, base - armR - ht * 0.22f - tw, x + tw * 2.8f, base - armR - ht * 0.22f - tw);
        ink.quadTo(x + tw * 2f, base - armR - ht * 0.22f - tw, x + tw * 2f, base - armR - ht * 0.22f);
        ink.lineTo(x + tw * 2f, base - armR - tw * 1.6f);
        ink.lineTo(x + tw * 0.5f, base - armR - tw * 1.6f);
        ink.close();
        shapeH(ink, green, 1.3f);
        ink.begin();
        ink.roundRectPath(x - tw, base - ht, x + tw, base + tw, tw);
        ink.fillOnly(green);
        ink.begin();
        ink.moveTo(x - tw * 0.95f, base - armL + u);
        ink.lineTo(x - tw * 0.95f, base - armL - tw * 1.6f - u);
        ink.moveTo(x + tw * 0.95f, base - armR + u);
        ink.lineTo(x + tw * 0.95f, base - armR - tw * 1.6f - u);
        ink.colourLine(2.5f, green);
        ink.begin();
        ink.moveTo(x, base - ht + tw);
        ink.lineTo(x, base);
        ink.moveTo(x + tw * 0.5f, base - ht + tw * 1.4f);
        ink.lineTo(x + tw * 0.5f, base);
        ink.colourLine(1f, shade(green, -0.25f));
        tint(ink, x + tw * 0.35f, base - ht + tw, x + tw, base, alpha(0xFF0B2A1A, 45));
    }

    /* ================================================================ sky (up in the air) */

    private static void skyScene(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = (float) Math.sqrt(zoom(ink));
        sky(ink, 0, h);
        celestial(ink, hz);
        skyDetail(ink, hz * 1.1f, 1 + ink.randInt(3));
        int[] cc = cloudColours(ink);
        int far = mix(cc[0], skyLow(ink), 0.4f);
        bumpBand(ink, -10, w + 10, hz + 0.02f * h, 10 * u * z, 22 * u * z, h + 4, far, alpha(cc[1], 90), 1f);
        float mid = hz + (h - hz) * (isWide(ink) ? 0.4f : 0.5f);
        bumpBand(ink, -10, w + 10, mid, 18 * u * z, 40 * u * z, h + 4, mix(cc[0], far, 0.4f), alpha(cc[1], 120), 1.2f);
        float near = isWide(ink) ? ink.groundY() + 4 * u : h * 0.97f;
        bumpBand(ink, -10, w + 10, near, 26 * u * z, 60 * u * z, h + 4, cc[0], alpha(cc[1], 150), 1.4f);
        if (!ink.isNight() && clearSky(ink)) {
            birds(ink, hz, 2 + ink.randInt(3));
        }
    }

    /* ================================================================ space */

    private static void space(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = zoom(ink);
        int top;
        int bot;
        int neb;
        int neb2;
        if (ink.isNight()) {
            top = 0xFF05060F;
            bot = 0xFF0E1330;
            neb = 0xFF3A5BD9;
            neb2 = 0xFF2BB5B0;
        } else if (ink.isDusk()) {
            top = 0xFF150A26;
            bot = 0xFF2E0F3A;
            neb = 0xFFE0508A;
            neb2 = 0xFFF0A040;
        } else {
            top = 0xFF0C1230;
            bot = 0xFF221A48;
            neb = 0xFF8A5BE8;
            neb2 = 0xFF3FB8E0;
        }
        ink.begin();
        addRect(ink, -4, -4, w + 4, h + 4);
        ink.gradient(top, bot, 0, h);
        float ax = ink.rand(-0.1f, 0.4f) * w;
        float ay = ink.rand(0.1f, 0.6f) * h;
        float bx = ink.rand(0.6f, 1.1f) * w;
        float by = ink.rand(0.3f, 0.9f) * h;
        float qx = (ax + bx) / 2 + ink.rand(-0.2f, 0.2f) * w;
        float qy = (ay + by) / 2 + ink.rand(-0.35f, 0.35f) * h;
        float zs = (float) Math.sqrt(z);
        for (int k = 0; k < 11; k++) {
            float t = ink.rand();
            float mt = 1 - t;
            float cx = mt * mt * ax + 2 * mt * t * qx + t * t * bx + ink.rand(-26f, 26f) * u * zs;
            float cy = mt * mt * ay + 2 * mt * t * qy + t * t * by + ink.rand(-20f, 20f) * u * zs;
            float r = ink.rand(30f, 70f) * u * zs * (0.6f + 0.8f * (float) Math.sin(Math.PI * t));
            glow(ink, cx, cy, r * 1.5f, r * 0.75f, mix((k & 1) == 0 ? neb : neb2, WHITE, 0.15f), 46);
        }
        ink.begin();
        for (int k = 0; k < 40; k++) {
            float t = ink.rand();
            float mt = 1 - t;
            float cx = mt * mt * ax + 2 * mt * t * qx + t * t * bx + ink.rand(-30f, 30f) * u * zs;
            float cy = mt * mt * ay + 2 * mt * t * qy + t * t * by + ink.rand(-22f, 22f) * u * zs;
            addCircle(ink, cx, cy, ink.rand(0.4f, 1f) * u);
        }
        ink.colourFill(alpha(WHITE, 200));
        stars(ink, h * 1.05f, isClose(ink) ? 60 : 130);
        boolean ground = isWide(ink);
        float pr = ink.rand(0.16f, 0.3f) * h * (float) Math.pow(z, 0.6);
        float pxp = ink.rand() < 0.5f ? ink.rand(0.08f, 0.3f) * w : ink.rand(0.7f, 0.92f) * w;
        float pyp = ink.rand(0.22f, 0.42f) * h + (isClose(ink) ? 0.2f * h : 0);
        int[] pcols = {0xFFE09A5A, 0xFF6FB0E0, 0xFFC9A0E0, 0xFF7FD0A0, 0xFFE0C46A};
        int pc = pcols[placePick(ink, 51, pcols.length)];
        boolean rings = ink.place(52) < 0.45f;
        planet(ink, pxp, pyp, pr, pc, rings);
        float mr = ink.rand(0.03f, 0.06f) * h * z;
        float mx = pxp + (pxp < w / 2 ? 1 : -1) * ink.rand(0.25f, 0.45f) * w;
        float my = ink.rand(0.1f, 0.3f) * h;
        disc(ink, mx, my, mr, 0xFFCFCAC0, 1.2f);
        ink.begin();
        addCircle(ink, mx + mr * 0.33f, my + mr * 0.1f, mr * 0.62f);
        ink.colourFill(alpha(0xFF0A0A20, 60));
        if (ground) {
            int rock = ink.lit(0xFFB7B2AA);
            if (ink.isNight()) {
                rock = 0xFF6E7186;
            }
            float gy = ink.groundY() - 0.05f * h;
            ink.begin();
            ink.moveTo(-10, gy + 0.08f * h);
            ink.quadTo(w * 0.5f, gy - 0.07f * h, w + 10, gy + 0.08f * h);
            ink.lineTo(w + 10, h + 4);
            ink.lineTo(-10, h + 4);
            ink.close();
            shapeH(ink, rock, 1.5f);
            ink.begin();
            for (int i = 0; i < 7; i++) {
                float cx = ink.rand() * w;
                float cy = gy + (h - gy) * ink.rand(0.25f, 0.9f);
                float r = ink.rand(8f, 26f) * u;
                addOval(ink, cx - r, cy - r * 0.3f, cx + r, cy + r * 0.3f);
            }
            shapeH(ink, shade(rock, -0.15f), 1.1f);
            tint(ink, -10, gy + 0.06f * h, w + 10, h + 4, alpha(0xFF0A0A20, 30));
        }
    }

    private static void planet(ComicInk ink, float cx, float cy, float r, int col, boolean rings) {
        int c = col;
        int ringC = mix(c, WHITE, 0.35f);
        if (rings) {
            ring(ink, cx, cy, r, ringC);
        }
        disc(ink, cx, cy, r, c, 1.6f);
        int bands = 3;
        ink.begin();
        for (int k = 0; k < bands; k++) {
            float y0 = cy - r * 0.6f + k * r * 0.5f + ink.rand(-0.1f, 0.1f) * r;
            float y1 = y0 + r * ink.rand(0.12f, 0.22f);
            circleBand(ink, cx, cy, r, y0, y1);
        }
        ink.colourFill(alpha(shade(c, -0.25f), 120));
        ink.begin();
        int steps = 10;
        for (int i = 0; i <= steps; i++) {
            float yy = cy - r + 2 * r * i / steps;
            float dy = yy - cy;
            float hw = (float) Math.sqrt(Math.max(0, r * r - dy * dy));
            if (i == 0) {
                ink.moveTo(cx + hw * 0.35f, yy);
            } else {
                ink.lineTo(cx + hw * 0.35f, yy);
            }
        }
        for (int i = steps; i >= 0; i--) {
            float yy = cy - r + 2 * r * i / steps;
            float dy = yy - cy;
            float hw = (float) Math.sqrt(Math.max(0, r * r - dy * dy));
            ink.lineTo(cx + hw, yy);
        }
        ink.close();
        ink.colourFill(alpha(0xFF0A0820, 90));
        ink.begin();
        addCircle(ink, cx - r * 0.45f, cy - r * 0.45f, r * 0.16f);
        ink.colourFill(alpha(WHITE, 40));
        if (rings) {
            ink.pen.save();
            ink.pen.clipRect(cx - r * 2.3f, cy, cx + r * 2.3f, cy + r);
            ring(ink, cx, cy, r, ringC);
            ink.pen.restore();
        }
    }

    /** A planet's ring: a flat band between two ovals, with a darker gap line. */
    private static void ring(ComicInk ink, float cx, float cy, float r, int col) {
        ink.begin();
        addOval(ink, cx - r * 2f, cy - r * 0.42f, cx + r * 2f, cy + r * 0.42f);
        float l = cx - r * 1.45f;
        float rr = cx + r * 1.45f;
        float t = cy - r * 0.26f;
        float b = cy + r * 0.26f;
        float kx = (rr - l) / 2f * 0.5523f;
        float ky = (b - t) / 2f * 0.5523f;
        ink.moveTo(cx, t);
        ink.cubicTo(cx - kx, t, l, cy - ky, l, cy);
        ink.cubicTo(l, cy + ky, cx - kx, b, cx, b);
        ink.cubicTo(cx + kx, b, rr, cy + ky, rr, cy);
        ink.cubicTo(rr, cy - ky, cx + kx, t, cx, t);
        ink.close();
        shapeH(ink, col, 1.3f);
        ink.begin();
        addOval(ink, cx - r * 1.75f, cy - r * 0.35f, cx + r * 1.75f, cy + r * 0.35f);
        ink.colourLine(1.6f, alpha(shade(col, -0.3f), 150));
    }

    /** The part of a circle between two horizontal lines, as a polygon. */
    private static void circleBand(ComicInk ink, float cx, float cy, float r, float y0, float y1) {
        y0 = Math.max(y0, cy - r);
        y1 = Math.min(y1, cy + r);
        if (y1 <= y0) {
            return;
        }
        int steps = 6;
        for (int i = 0; i <= steps; i++) {
            float yy = y0 + (y1 - y0) * i / steps;
            float hw = (float) Math.sqrt(Math.max(0, r * r - (yy - cy) * (yy - cy)));
            if (i == 0) {
                ink.moveTo(cx - hw, yy);
            } else {
                ink.lineTo(cx - hw, yy);
            }
        }
        for (int i = steps; i >= 0; i--) {
            float yy = y0 + (y1 - y0) * i / steps;
            float hw = (float) Math.sqrt(Math.max(0, r * r - (yy - cy) * (yy - cy)));
            ink.lineTo(cx + hw, yy);
        }
        ink.close();
    }

    /* ================================================================ interiors: shared */

    /** Floor lines running to a vanishing point above the floor: boards, tiles or flagstones. */
    private static void floorLines(ComicInk ink, float top, float vpx, int across, int deep, int col,
                                   boolean staggered) {
        float w = ink.w;
        float h = ink.h;
        float vpy = top - (h - top) * 1.4f;
        float[] bx = new float[across + 1];
        ink.begin();
        for (int i = 0; i <= across; i++) {
            bx[i] = -w * 0.7f + w * 2.4f * (i + ink.rand(-0.12f, 0.12f)) / across;
            float tx = vpx + (bx[i] - vpx) * (top - vpy) / (h - vpy);
            ink.moveTo(tx, top);
            ink.lineTo(bx[i], h + 4);
        }
        if (staggered) {
            for (int i = 0; i < across; i++) {
                int ends = 1 + ink.randInt(2);
                for (int e = 0; e < ends; e++) {
                    float t = ink.rand(0.08f, 0.95f);
                    float y = top + (h - top) * t * t;
                    float f = (y - vpy) / (h - vpy);
                    ink.moveTo(vpx + (bx[i] - vpx) * f, y);
                    ink.lineTo(vpx + (bx[i + 1] - vpx) * f, y);
                }
            }
        } else {
            for (int k = 1; k <= deep; k++) {
                float t = (k + ink.rand(-0.15f, 0.15f)) / (deep + 0.5f);
                float y = top + (h - top) * t * t;
                ink.moveTo(-4, y);
                ink.lineTo(w + 4, y);
            }
        }
        edge(ink, 0.9f, col);
    }

    /** A window onto the outside: the sky for the time, a far skyline, the weather on the glass. */
    private static void windowView(ComicInk ink, float l, float t, float r, float b, int kind) {
        float u = ink.u;
        float z = zoom(ink);
        ink.pen.save();
        ink.pen.clipRect(l, t, r, b);
        int[] c = skyStops(ink);
        ink.begin();
        addRect(ink, l - 2, t - 2, r + 2, b + 2);
        ink.gradient(c[0], c[2], t, b);
        float mx = ink.rand(l + (r - l) * 0.2f, r - (r - l) * 0.2f);
        float my = t + (b - t) * ink.rand(0.15f, 0.35f);
        if (clearSky(ink)) {
            if (ink.isNight()) {
                glow(ink, mx, my, 16 * u * z, 16 * u * z, 0xFFDCE6FF, 70);
                moon(ink, mx, my, 5 * u * z, 0.6f);
            } else if (ink.isDusk()) {
                glow(ink, mx, b - (b - t) * 0.3f, 40 * u * z, 22 * u * z, 0xFFFFB45C, 140);
            }
        }
        float hb = b - (b - t) * ink.rand(0.18f, 0.32f);
        int low = c[2];
        if (kind == 0) {
            float x = l - ink.rand(0f, 10f) * u * z;
            ink.begin();
            while (x < r) {
                float bw = ink.rand(14f, 30f) * u * z;
                float bh = ink.rand(8f, 30f) * u * z;
                addRect(ink, x, hb - bh, x + bw, b + 2);
                x += bw + ink.rand(-2f, 3f) * u * z;
            }
            int col = mix(ink.lit(0xFF7E8AA0), low, 0.4f);
            ink.lineOnly(2f, hold(ink, col));
            ink.fillOnly(col);
            if (!isDay(ink)) {
                ink.begin();
                for (int k = 0; k < 10; k++) {
                    float wx = ink.rand(l, r);
                    float wy = ink.rand(hb - 20 * u * z, b);
                    addRect(ink, wx, wy, wx + 2.5f * u * z, wy + 3.5f * u * z);
                }
                ink.colourFill(alpha(LAMP, 200));
            }
        } else if (kind == 1) {
            float[] p = ridge(ink, l - 10, r + 10, 3, hb - 22 * u * z, hb, 1, 0.15f);
            hills(ink, p, b + 4, frost(ink, mix(ink.lit(0xFF6E9D68), low, 0.35f), 0.7f), 1f, true);
        } else {
            int[] wc = waterColours(ink, 2);
            box(ink, l - 2, hb, r + 2, b + 2, wc[0], 0);
            ink.begin();
            ink.moveTo(l - 2, hb);
            ink.lineTo(r + 2, hb);
            edge(ink, 1f, wc[0]);
            bumpBand(ink, l - 10, r + 10, hb - 6 * u * z, 5 * u * z, 11 * u * z, hb, frost(ink,
                    mix(ink.lit(0xFF5E8C50), low, 0.3f), 0.5f), 0, 1f);
            ink.begin();
            for (int k = 0; k < 6; k++) {
                float rx = ink.rand(l, r);
                float ry = ink.rand(hb + 3 * u, b);
                float rl = ink.rand(6f, 16f) * u * z;
                ink.moveTo(rx, ry);
                ink.lineTo(rx + rl, ry);
            }
            ink.colourLine(1f, alpha(WHITE, 160));
        }
        if (wet(ink)) {
            ink.begin();
            addRect(ink, l, t, r, b);
            ink.colourFill(alpha(0xFF52627A, 60));
            ink.begin();
            for (int k = 0; k < 28; k++) {
                float rx = ink.rand(l, r);
                float ry = ink.rand(t, b);
                float rl = ink.rand(6f, 14f) * u * z;
                ink.moveTo(rx, ry);
                ink.lineTo(rx - rl * 0.15f, ry + rl);
            }
            ink.colourLine(1f, alpha(WHITE, 150));
        } else if (snowy(ink)) {
            ink.begin();
            for (int k = 0; k < 30; k++) {
                addCircle(ink, ink.rand(l, r), ink.rand(t, b), ink.rand(0.6f, 1.6f) * u * z);
            }
            ink.colourFill(alpha(WHITE, 230));
        } else if ("fog".equals(ink.weather)) {
            ink.begin();
            addRect(ink, l, t, r, b);
            ink.colourFill(alpha(fogColour(ink), 150));
        }
        ink.pen.restore();
    }

    /** A rectangular window: frame, cross bar, sill, the view through it. */
    private static void window(ComicInk ink, float l, float t, float r, float b, int frame, int kind) {
        float u = ink.u;
        float z = zoom(ink);
        float f = 3.5f * u * z;
        box(ink, l - f, t - f, r + f, b + f, frame, 1.4f);
        windowView(ink, l, t, r, b, kind);
        ink.begin();
        addRect(ink, l, t, r, b);
        edge(ink, 1.2f, frame);
        ink.begin();
        addRect(ink, (l + r) / 2 - f * 0.4f, t, (l + r) / 2 + f * 0.4f, b);
        addRect(ink, l, (t + b) / 2 - f * 0.4f, r, (t + b) / 2 + f * 0.4f);
        shapeH(ink, frame, 1f);
        ink.begin();
        ink.moveTo(l + (r - l) * 0.12f, t + (b - t) * 0.1f);
        ink.lineTo(l + (r - l) * 0.3f, t + (b - t) * 0.04f);
        ink.colourLine(1.5f, alpha(WHITE, 120));
        box(ink, l - f * 2, b + f, r + f * 2, b + f * 2.6f, frame, 1.3f);
    }

    /* ================================================================ station */

    private static void station(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        boolean night = ink.isNight();
        int wall = ink.isDusk() ? 0xFFC9BBAE : night ? 0xFF4A5468 : 0xFFD6DCE3;
        int panel = shade(wall, -0.08f);
        int floor = ink.isDusk() ? 0xFF8A7E78 : night ? 0xFF3A4254 : 0xFF8F99A4;
        int ceil = shade(wall, -0.35f);
        int light = ink.isDusk() ? 0xFFFFC27A : night ? 0xFF4FD8E8 : 0xFFBFF4FF;
        box(ink, -4, -4, w + 4, hz, wall, 0);
        float ct = 0.07f * h;
        box(ink, -4, -4, w + 4, ct, ceil, 1.4f);
        glow(ink, w / 2, ct, w * 0.6f, 14 * u * z, light, night ? 90 : 60);
        box(ink, -4, ct, w + 4, ct + 2.5f * u * z, light, 1.1f);
        float x = -ink.rand(0f, 40f) * u * z;
        ink.begin();
        while (x < w) {
            float pw = ink.rand(55f, 130f) * u * z;
            ink.roundRectPath(x + 3 * u * z, ct + 8 * u * z, x + pw - 3 * u * z, hz - 10 * u * z, 5 * u * z);
            shapeH(ink, panel, 1.1f);
            if (ink.rand() < 0.35f) {
                float vy = ct + (hz - ct) * ink.rand(0.45f, 0.75f);
                float vx = x + pw * 0.3f;
                box(ink, vx, vy, vx + pw * 0.4f, vy + 12 * u * z, shade(wall, -0.25f), 1f);
                ink.begin();
                for (int k = 1; k < 4; k++) {
                    ink.moveTo(vx + 2 * u * z, vy + k * 3 * u * z);
                    ink.lineTo(vx + pw * 0.4f - 2 * u * z, vy + k * 3 * u * z);
                }
                edge(ink, 0.8f, wall);
            }
            x += pw;
        }
        float vw = Math.min(w * 0.48f, w * ink.rand(0.3f, 0.42f) * (float) Math.sqrt(z));
        float vx = ink.rand(0.25f, 0.75f) * w;
        float vt = 0.17f * h;
        float vb = hz - 0.12f * h;
        float rad = (vb - vt) * 0.3f;
        int frame = shade(wall, -0.3f);
        ink.roundRect(vx - vw / 2 - 6 * u * z, vt - 6 * u * z, vx + vw / 2 + 6 * u * z, vb + 6 * u * z,
                rad + 6 * u * z, frame, 1.5f);
        ink.pen.save();
        ink.pen.clipRect(vx - vw / 2, vt, vx + vw / 2, vb);
        ink.begin();
        addRect(ink, vx - vw / 2, vt, vx + vw / 2, vb);
        ink.gradient(0xFF05081A, 0xFF101640, vt, vb);
        float sx = vx - vw / 2;
        ink.begin();
        for (int k = 0; k < 40; k++) {
            addCircle(ink, sx + vw * ink.rand(), vt + (vb - vt) * ink.rand(), ink.rand(0.5f, 1.3f) * u);
        }
        ink.colourFill(alpha(WHITE, 220));
        float pr = (vb - vt) * ink.rand(0.5f, 0.9f);
        planet(ink, vx + vw * ink.rand(-0.35f, 0.35f), vb + pr * 0.35f, pr, ink.isDusk() ? 0xFFE09A5A : 0xFF6FB0E0,
                false);
        ink.begin();
        ink.moveTo(vx - vw * 0.35f, vt + (vb - vt) * 0.1f);
        ink.lineTo(vx - vw * 0.15f, vt + (vb - vt) * 0.1f);
        ink.moveTo(vx - vw * 0.4f, vt + (vb - vt) * 0.22f);
        ink.lineTo(vx - vw * 0.3f, vt + (vb - vt) * 0.22f);
        ink.colourLine(2f, alpha(WHITE, 90));
        ink.pen.restore();
        ink.begin();
        ink.roundRectPath(vx - vw / 2, vt, vx + vw / 2, vb, rad);
        edge(ink, 1.6f, frame);
        for (int s = 0; s < 2; s++) {
            if (s == 1 && ink.rand() < 0.4f) {
                continue;
            }
            float cx = s == 0 ? ink.rand(0.02f, 0.18f) * w : ink.rand(0.82f, 0.98f) * w;
            float cw = 70 * u * z;
            console(ink, cx, hz, cw, wall, light);
        }
        box(ink, -4, hz - 7 * u * z, w + 4, hz, shade(wall, -0.3f), 1.3f);
        ink.begin();
        float hx = -ink.rand(0f, 10f) * u * z;
        while (hx < w) {
            ink.moveTo(hx, hz);
            ink.lineTo(hx + 4 * u * z, hz - 7 * u * z);
            ink.lineTo(hx + 8 * u * z, hz - 7 * u * z);
            ink.lineTo(hx + 4 * u * z, hz);
            ink.close();
            hx += 8 * u * z;
        }
        ink.colourFill(alpha(0xFFF0B13A, 200));
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(floor, -0.1f), floor, hz, h);
        floorLines(ink, hz, w * ink.rand(0.4f, 0.6f), 9, 4, floor, false);
        if (night) {
            for (int k = 0; k < 3; k++) {
                float lx = ink.rand(0.1f, 0.9f) * w;
                float ly = ct + (hz - ct) * ink.rand(0.1f, 0.5f);
                int col = k == 0 ? 0xFFFF4A3A : 0xFF4FD8E8;
                glow(ink, lx, ly, 14 * u * z, 14 * u * z, col, 170);
                disc(ink, lx, ly, 2 * u * z, col, 0.8f);
            }
        }
    }

    private static void console(ComicInk ink, float cx, float floorY, float cw, int wall, int light) {
        float u = ink.u;
        float z = zoom(ink);
        int body = shade(wall, -0.2f);
        float top = floorY - cw * 0.75f;
        polyH(ink, body, 1.4f, cx - cw / 2, floorY, cx - cw / 2, top + cw * 0.2f, cx - cw * 0.35f, top,
                cx + cw * 0.35f, top, cx + cw / 2, top + cw * 0.2f, cx + cw / 2, floorY);
        float sl = cx - cw * 0.32f;
        float sr = cx + cw * 0.32f;
        float st = top - cw * 0.5f;
        float sb = top - cw * 0.06f;
        if (!isDay(ink)) {
            glow(ink, cx, (st + sb) / 2, cw * 0.7f, cw * 0.5f, light, 120);
        }
        ink.roundRect(sl, st, sr, sb, 3 * u * z, 0xFF16303A, 1.3f);
        ink.begin();
        float gx = sl + 3 * u * z;
        ink.moveTo(gx, sb - 6 * u * z);
        for (int k = 1; k <= 6; k++) {
            ink.lineTo(gx + (sr - sl - 6 * u * z) * k / 6f, sb - 6 * u * z - ink.rand(0f, 1f) * (sb - st - 10 * u * z));
        }
        ink.colourLine(1.5f, 0xFF5CF0C8);
        ink.begin();
        for (int k = 0; k < 5; k++) {
            float bx = cx - cw * 0.3f + cw * 0.6f * (k + ink.rand(0f, 0.5f)) / 5f;
            addCircle(ink, bx, top + cw * 0.1f, 2 * u * z);
        }
        shapeH(ink, ink.place(56) < 0.5f ? 0xFFF0B13A : 0xFFE8483B, 0.8f);
    }

    /* ================================================================ cave */

    private static void cave(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int rock = ink.lit(0xFF6E6258);
        int rockD = shade(rock, -0.3f);
        int floor = ink.lit(0xFF8A7C6E);
        box(ink, -4, -4, w + 4, hz + 4, rock, 0);
        ink.begin();
        for (int k = 0; k < 6; k++) {
            float y = hz * ink.rand(0.15f, 0.92f);
            float x = ink.rand(-0.1f, 0.6f) * w;
            float end = x + ink.rand(0.2f, 0.6f) * w;
            ink.moveTo(x, y);
            while (x < end) {
                float seg = ink.rand(20f, 60f) * u * z;
                ink.quadTo(x + seg / 2, y + ink.rand(-3f, 3f) * u * z, x + seg, y + ink.rand(-2f, 2f) * u * z);
                x += seg;
            }
        }
        ink.colourLine(1.2f, alpha(rockD, 120));
        ink.begin();
        for (int k = 0; k < 4; k++) {
            float cx = ink.rand() * w;
            float cy = ink.rand(0.15f, 0.8f) * hz;
            ink.moveTo(cx, cy);
            ink.lineTo(cx + ink.rand(-12f, 12f) * u * z, cy + ink.rand(8f, 20f) * u * z);
            ink.lineTo(cx + ink.rand(-14f, 14f) * u * z, cy + ink.rand(22f, 40f) * u * z);
        }
        edge(ink, 0.9f, rock);
        float ox = ink.rand(0.3f, 0.7f) * w;
        float ow = w * ink.rand(0.16f, 0.26f) * (float) Math.sqrt(z);
        float ot = hz - (hz - 0.2f * h) * ink.rand(0.65f, 0.95f);
        ink.begin();
        ink.moveTo(ox - ow / 2, hz + 2 * u);
        ink.cubicTo(ox - ow * 0.55f, hz - (hz - ot) * 0.6f, ox - ow * 0.4f, ot, ox - ow * 0.05f, ot);
        ink.cubicTo(ox + ow * 0.3f, ot - 4 * u, ox + ow * 0.55f, hz - (hz - ot) * 0.55f, ox + ow / 2, hz + 2 * u);
        ink.close();
        int[] c = skyStops(ink);
        ink.gradient(c[0], c[2], ot, hz);
        ink.pen.save();
        ink.pen.clipRect(ox - ow * 0.5f, ot - 4 * u, ox + ow * 0.5f, hz + 2 * u);
        float[] hp = ridge(ink, ox - ow, ox + ow, 3, hz - (hz - ot) * 0.35f, hz - (hz - ot) * 0.1f, 1, 0.12f);
        hills(ink, hp, hz + 4 * u, frost(ink, mix(ink.lit(0xFF6E9D68), c[2], 0.4f), 0.7f), 1f, true);
        ink.pen.restore();
        ink.begin();
        ink.moveTo(ox - ow / 2, hz + 2 * u);
        ink.cubicTo(ox - ow * 0.55f, hz - (hz - ot) * 0.6f, ox - ow * 0.4f, ot, ox - ow * 0.05f, ot);
        ink.cubicTo(ox + ow * 0.3f, ot - 4 * u, ox + ow * 0.55f, hz - (hz - ot) * 0.55f, ox + ow / 2, hz + 2 * u);
        edge(ink, 2f, rock);
        int out = isDay(ink) ? 0xFFFFF4D6 : ink.isDusk() ? 0xFFFFB86B : 0xFF8FA8E0;
        glow(ink, ox, hz, ow * 1.6f, (h - hz) * 0.8f, out, isDay(ink) ? 90 : 60);
        int wall = shade(rock, -0.16f);
        for (int side = 0; side < 2; side++) {
            float edgeX = side == 0 ? -6 : w + 6;
            float dir = side == 0 ? 1 : -1;
            float reach = w * ink.rand(0.08f, 0.16f) * (float) Math.sqrt(z);
            float foot = hz + (h - hz) * ink.rand(0.15f, 0.35f);
            int pts = 7;
            float[] xy = new float[(pts + 2) * 2];
            xy[0] = edgeX;
            xy[1] = -6;
            for (int i = 0; i < pts; i++) {
                float t = i / (pts - 1f);
                float bulge = 0.55f + 0.45f * (float) Math.sin(Math.PI * (0.2f + 0.8f * t));
                xy[2 + 2 * i] = edgeX + dir * reach * bulge * ink.rand(0.82f, 1.12f);
                xy[3 + 2 * i] = -6 + (foot + 6) * t;
            }
            xy[2 + 2 * pts] = edgeX;
            xy[3 + 2 * pts] = foot;
            ink.begin();
            ink.moveTo(xy[0], xy[1]);
            ink.lineTo(xy[2], xy[3]);
            for (int i = 1; i < pts; i++) {
                float mx = (xy[2 * i] + xy[2 + 2 * i]) / 2f;
                float my = (xy[2 * i + 1] + xy[3 + 2 * i]) / 2f;
                ink.quadTo(xy[2 * i], xy[2 * i + 1], mx, my);
            }
            ink.lineTo(xy[2 * pts], xy[2 * pts + 1]);
            ink.lineTo(xy[2 + 2 * pts], xy[3 + 2 * pts]);
            ink.close();
            shapeH(ink, wall, 1.6f);
            ink.begin();
            ink.moveTo(xy[2] - dir * 3 * u * z, xy[3]);
            for (int i = 1; i < pts; i++) {
                float mx = (xy[2 * i] + xy[2 + 2 * i]) / 2f - dir * 3 * u * z;
                float my = (xy[2 * i + 1] + xy[3 + 2 * i]) / 2f;
                ink.quadTo(xy[2 * i] - dir * 3 * u * z, xy[2 * i + 1], mx, my);
            }
            ink.colourLine(2f, alpha(shade(rock, 0.12f), 120));
        }
        float[] cp = ridge(ink, -20, w + 20, 6, 0.05f * h * (float) Math.sqrt(z), 0.15f * h * (float) Math.sqrt(z), 2, 0.2f);
        ridgePath(ink, cp, -6, false, true);
        ink.fillOnly(rockD);
        ridgePath(ink, cp, -6, false, false);
        edge(ink, 1.4f, rockD);
        int tites = isClose(ink) ? 5 : 11;
        ink.begin();
        for (int k = 0; k < tites; k++) {
            float side = ink.rand();
            float tx = side < 0.4f ? ink.rand(0f, 0.3f) * w : side < 0.8f ? ink.rand(0.7f, 1f) * w : ink.rand() * w;
            float tl = ink.rand(10f, 42f) * u * z * (side < 0.8f ? 1f : 0.5f);
            float tw = tl * ink.rand(0.2f, 0.32f);
            float ty = ceilingAt(cp, tx) - 2 * u;
            ink.moveTo(tx - tw, ty);
            ink.quadTo(tx - tw * 0.4f, ty + tl * 0.5f, tx + ink.rand(-0.1f, 0.1f) * tw, ty + tl);
            ink.quadTo(tx + tw * 0.4f, ty + tl * 0.5f, tx + tw, ty);
            ink.close();
        }
        shapeH(ink, shade(rock, -0.05f), 1.3f);
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(floor, -0.1f), floor, hz, h);
        ink.begin();
        float fx = -4;
        ink.moveTo(fx, hz);
        while (fx < w + 4) {
            float seg = ink.rand(30f, 80f) * u * z;
            ink.lineTo(fx + seg, hz + ink.rand(-3f, 3f) * u * z);
            fx += seg;
        }
        edge(ink, 1.3f, floor);
        ink.begin();
        for (int k = 0; k < 14; k++) {
            float t = ink.rand();
            float py = hz + (h - hz) * (0.06f + 0.94f * t);
            float pr = (1.5f + 6f * t) * u * (float) Math.sqrt(z) * ink.rand(0.6f, 1.3f);
            float px = ink.rand() < 0.6f ? (ink.rand() < 0.5f ? ink.rand(0f, 0.3f) : ink.rand(0.7f, 1f)) * w
                    : ink.rand() * w;
            addOval(ink, px - pr * 1.5f, py - pr * 0.7f, px + pr * 1.5f, py + pr * 0.5f);
        }
        shapeH(ink, shade(floor, -0.12f), 0.9f);
        ink.begin();
        for (int k = 0; k < 5; k++) {
            float t = ink.rand(0.1f, 1f);
            float y = hz + (h - hz) * t;
            float x = ink.rand(-0.1f, 0.8f) * w;
            float l = (40f + 160f * t) * u * z * ink.rand(0.5f, 1f);
            ink.moveTo(x, y);
            ink.quadTo(x + l / 2, y - ink.rand(-2f, 2f) * u, x + l, y);
        }
        ink.colourLine(1.1f, alpha(shade(floor, -0.3f), 110));
        if (ink.rand() < 0.6f) {
            float px = ink.rand(0.3f, 0.7f) * w;
            float py = hz + (h - hz) * ink.rand(0.3f, 0.6f);
            float pw = ink.rand(50f, 110f) * u * z;
            ink.begin();
            addOval(ink, px - pw, py - pw * 0.14f, px + pw, py + pw * 0.14f);
            shapeH(ink, mix(ink.lit(0xFF2F4A5E), out, 0.25f), 1.1f);
            ink.begin();
            ink.moveTo(px - pw * 0.4f, py);
            ink.lineTo(px + pw * 0.2f, py);
            ink.colourLine(1.4f, alpha(out, 160));
        }
        for (int s = 0; s < 2; s++) {
            float bx = s == 0 ? ink.rand(0f, 0.12f) * w : ink.rand(0.88f, 1f) * w;
            float bh = ink.rand(30f, 70f) * u * z;
            float bw = bh * 0.3f;
            float by = hz + (h - hz) * ink.rand(0.2f, 0.9f);
            ink.begin();
            ink.moveTo(bx - bw, by);
            ink.quadTo(bx - bw * 0.3f, by - bh * 0.5f, bx, by - bh);
            ink.quadTo(bx + bw * 0.3f, by - bh * 0.5f, bx + bw, by);
            ink.close();
            shapeH(ink, shade(rock, 0.12f), 1.4f);
        }
        float crystal = ink.rand();
        if (crystal < 0.6f || ink.isNight()) {
            boolean left = ink.rand() < 0.5f;
            float kx = left ? ink.rand(0.06f, 0.2f) * w : ink.rand(0.8f, 0.94f) * w;
            crystals(ink, kx, hz + (h - hz) * ink.rand(0.1f, 0.3f), ink.rand(26f, 40f) * u * z,
                    ink.place(53) < 0.5f ? 0xFF7FE0E8 : 0xFFC98AF0);
        }
    }

    /** The ceiling's y at x, read off its ridge. */
    private static float ceilingAt(float[] p, float x) {
        int m = p.length / 2;
        for (int i = 1; i < m; i++) {
            if (p[2 * i] >= x) {
                float t = (x - p[2 * i - 2]) / Math.max(0.001f, p[2 * i] - p[2 * i - 2]);
                return p[2 * i - 1] + (p[2 * i + 1] - p[2 * i - 1]) * t;
            }
        }
        return p[2 * m - 1];
    }

    private static void crystals(ComicInk ink, float x, float base, float s, int col) {
        glow(ink, x, base - s * 0.5f, s * 2.2f, s * 1.6f, col, ink.isNight() ? 160 : 90);
        int n = 4;
        for (int k = 0; k < n; k++) {
            float a = ink.rand(-0.6f, 0.6f);
            float l = s * ink.rand(0.5f, 1.1f);
            float bw = s * ink.rand(0.12f, 0.2f);
            float bx = x + ink.rand(-0.4f, 0.4f) * s;
            float tx = bx + a * l * 0.6f;
            float ty = base - l;
            polyH(ink, col, 1.2f, bx - bw, base, tx - bw * 0.8f, ty + bw, tx, ty, tx + bw * 0.8f, ty + bw, bx + bw, base);
            polyH(ink, mix(col, WHITE, 0.45f), 0, bx - bw * 0.2f, base, tx - bw * 0.1f, ty + bw * 0.6f, tx, ty,
                    tx + bw * 0.1f, ty + bw * 0.6f, bx + bw * 0.25f, base);
        }
    }

    /* ================================================================ castle */

    private static void castle(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int stone = ink.lit(0xFFA79E90);
        int mortar = shade(stone, -0.3f);
        box(ink, -4, -4, w + 4, hz, stone, 0);
        ink.begin();
        float y = hz;
        int course = 0;
        while (y > -4) {
            float ch = ink.rand(14f, 24f) * u * z;
            float x = -ink.rand(0f, 30f) * u * z;
            while (x < w) {
                float bw = ink.rand(22f, 48f) * u * z;
                if (ink.rand() < 0.16f) {
                    addRect(ink, x + u, y - ch + u, x + bw - u, y - u);
                }
                x += bw;
            }
            y -= ch;
            course++;
        }
        ink.colourFill(alpha(shade(stone, (course & 1) == 0 ? -0.12f : 0.1f), 120));
        ink.begin();
        y = hz;
        while (y > -4) {
            float ch = ink.rand(14f, 24f) * u * z;
            ink.moveTo(-4, y);
            ink.lineTo(w + 4, y + ink.rand(-1f, 1f) * u);
            float x = ink.rand(4f, 40f) * u * z;
            while (x < w) {
                ink.moveTo(x, y);
                ink.lineTo(x + ink.rand(-1f, 1f) * u, y - ch);
                x += ink.rand(24f, 52f) * u * z;
            }
            y -= ch;
        }
        ink.lineOnly(0.9f, mortar);
        int glass = 0;
        int nw = isClose(ink) ? 1 : 1 + ink.randInt(2);
        float[] wxs = new float[nw];
        for (int k = 0; k < nw; k++) {
            wxs[k] = nw == 1 ? ink.rand(0.3f, 0.7f) * w : (k == 0 ? ink.rand(0.2f, 0.38f) : ink.rand(0.62f, 0.8f)) * w;
        }
        float ww = 34f * u * z;
        float wt = 0.14f * h + (isClose(ink) ? 0 : 0);
        float wb = hz - 0.14f * h;
        for (int k = 0; k < nw; k++) {
            float cx = wxs[k];
            if (isDay(ink) || ink.isDusk()) {
                int lc = isDay(ink) ? 0xFFFFF6D8 : 0xFFFFB86B;
                ink.begin();
                ink.moveTo(cx - ww / 2, wb);
                ink.lineTo(cx + ww / 2, wb);
                ink.lineTo(cx + ww * 1.6f + 0.15f * w, h + 4);
                ink.lineTo(cx - ww * 0.4f + 0.15f * w, h + 4);
                ink.close();
                ink.colourFill(alpha(lc, 40));
            }
            archWindow(ink, cx, wt, wb, ww, stone);
        }
        if (!isClose(ink)) {
            for (int s = 0; s < 2; s++) {
                if (ink.rand() < 0.25f) {
                    continue;
                }
                float px = s == 0 ? ink.rand(0.02f, 0.1f) * w : ink.rand(0.9f, 0.98f) * w;
                pillar(ink, px, hz, 24 * u * z, stone);
            }
        }
        int banner = ink.place(54) < 0.5f ? ink.accent : ink.lit(0xFF3C5BB8);
        banner = ink.lit(banner);
        int nb = isClose(ink) ? 1 : 2;
        for (int k = 0; k < nb; k++) {
            float bx = ink.rand(0.08f, 0.92f) * w;
            boolean clash = false;
            for (float wx : wxs) {
                if (Math.abs(bx - wx) < ww * 1.4f) {
                    clash = true;
                }
            }
            if (!clash) {
                bannerAt(ink, bx, 0.04f * h, 26 * u * z, 0.32f * h, banner);
            }
        }
        float tx = ink.rand(0.1f, 0.9f) * w;
        boolean torchClash = false;
        for (float wx : wxs) {
            if (Math.abs(tx - wx) < ww * 1.2f) {
                torchClash = true;
            }
        }
        if (!torchClash) {
            torch(ink, tx, hz - 0.2f * h * (float) Math.sqrt(z), 8 * u * z);
        }
        int flag = ink.lit(0xFF8A8478);
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(flag, -0.1f), flag, hz, h);
        box(ink, -4, hz - 4 * u * z, w + 4, hz + u, shade(stone, -0.15f), 1.3f);
        float vpx = w * ink.rand(0.4f, 0.6f);
        floorLines(ink, hz, vpx, 9, 5, flag, false);
        int rug = ink.lit(0xFFA8323A);
        float rw0 = 40 * u * z;
        float rw1 = w * 0.22f * (float) Math.sqrt(z);
        polyH(ink, rug, 1.4f, vpx - rw0, hz, vpx + rw0, hz, vpx + rw1, h + 4, vpx - rw1, h + 4);
        ink.begin();
        ink.moveTo(vpx - rw0 * 0.8f, hz);
        ink.lineTo(vpx - rw1 * 0.85f, h + 4);
        ink.moveTo(vpx + rw0 * 0.8f, hz);
        ink.lineTo(vpx + rw1 * 0.85f, h + 4);
        ink.colourLine(2f, 0xFFE8B84A);
        if (ink.isNight()) {
            tint(ink, -4, -4, w + 4, h + 4, alpha(0xFF101A3A, 40));
        }
    }

    private static void archWindow(ComicInk ink, float cx, float t, float b, float ww, int stone) {
        float u = ink.u;
        float z = zoom(ink);
        float f = 6f * u * z;
        ink.begin();
        ink.moveTo(cx - ww / 2 - f, b + f);
        ink.lineTo(cx - ww / 2 - f, t + ww / 2);
        ink.quadTo(cx - ww / 2 - f, t - f, cx, t - f * 1.4f);
        ink.quadTo(cx + ww / 2 + f, t - f, cx + ww / 2 + f, t + ww / 2);
        ink.lineTo(cx + ww / 2 + f, b + f);
        ink.close();
        shapeH(ink, shade(stone, 0.12f), 1.4f);
        ink.pen.save();
        ink.pen.clipRect(cx - ww / 2, t - ww, cx + ww / 2, b);
        windowView(ink, cx - ww / 2, t - ww * 0.2f, cx + ww / 2, b, 1);
        ink.pen.restore();
        ink.begin();
        ink.moveTo(cx - ww / 2 - f, t - ww);
        ink.lineTo(cx + ww / 2 + f, t - ww);
        ink.lineTo(cx + ww / 2 + f, t + ww / 2);
        ink.quadTo(cx + ww / 2, t, cx, t - f * 0.3f);
        ink.quadTo(cx - ww / 2, t, cx - ww / 2 - f, t + ww / 2);
        ink.close();
        ink.fillOnly(shade(stone, 0.12f));
        ink.begin();
        ink.moveTo(cx - ww / 2, b);
        ink.lineTo(cx - ww / 2, t + ww / 2);
        ink.quadTo(cx - ww / 2, t, cx, t - f * 0.3f);
        ink.quadTo(cx + ww / 2, t, cx + ww / 2, t + ww / 2);
        ink.lineTo(cx + ww / 2, b);
        ink.moveTo(cx, t);
        ink.lineTo(cx, b);
        ink.moveTo(cx - ww / 2, (t + b) / 2 + ww * 0.2f);
        ink.lineTo(cx + ww / 2, (t + b) / 2 + ww * 0.2f);
        edge(ink, 1.4f, stone);
        tint(ink, cx - ww / 2 - f, t + ww / 2, cx - ww / 2, b + f, alpha(0xFF1A1830, 50));
        box(ink, cx - ww / 2 - f * 1.5f, b + f, cx + ww / 2 + f * 1.5f, b + f * 2f, shade(stone, 0.05f), 1.2f);
    }

    private static void pillar(ComicInk ink, float x, float base, float pw, int stone) {
        int col = shade(stone, 0.1f);
        box(ink, x - pw / 2, -4, x + pw / 2, base, col, 1.6f);
        tint(ink, x + pw * 0.15f, -4, x + pw / 2, base, alpha(0xFF1A1830, 50));
        box(ink, x - pw * 0.75f, base - pw * 0.5f, x + pw * 0.75f, base, shade(col, -0.05f), 1.4f);
        box(ink, x - pw * 0.7f, ink.h * 0.08f, x + pw * 0.7f, ink.h * 0.08f + pw * 0.4f, shade(col, -0.05f), 1.4f);
    }

    private static void bannerAt(ComicInk ink, float x, float top, float bw, float bh, int col) {
        float u = ink.u;
        lineH(ink, x - bw * 0.7f, top, x + bw * 0.7f, top, 2f, 0xFF6B4A33);
        polyH(ink, col, 1.5f, x - bw / 2, top, x + bw / 2, top, x + bw / 2, top + bh, x, top + bh - bw * 0.4f,
                x - bw / 2, top + bh);
        tint(ink, x + bw * 0.2f, top, x + bw / 2, top + bh - bw * 0.2f, alpha(0xFF1A1030, 45));
        float ey = top + bh * 0.4f;
        float er = bw * 0.28f;
        polyH(ink, 0xFFE8B84A, 1.1f, x, ey - er, x + er, ey, x, ey + er, x - er, ey);
        ink.begin();
        ink.moveTo(x - bw / 2 + 2 * u, top + 3 * u);
        ink.lineTo(x - bw / 2 + 2 * u, top + bh - 3 * u);
        ink.colourLine(1.5f, 0xFFE8B84A);
    }

    private static void torch(ComicInk ink, float x, float y, float s) {
        glow(ink, x, y - s * 1.6f, s * 9, s * 9, 0xFFFFA040, ink.isNight() ? 170 : 90);
        polyH(ink, ink.lit(0xFF4A3A30), 1.2f, x - s * 0.5f, y - s * 0.4f, x + s * 0.5f, y - s * 0.4f, x + s * 0.2f,
                y + s * 1.4f, x - s * 0.2f, y + s * 1.4f);
        ink.begin();
        ink.moveTo(x, y - s * 2.6f);
        ink.quadTo(x + s * 0.9f, y - s * 1.2f, x + s * 0.4f, y - s * 0.4f);
        ink.lineTo(x - s * 0.4f, y - s * 0.4f);
        ink.quadTo(x - s * 0.9f, y - s * 1.3f, x, y - s * 2.6f);
        ink.close();
        shapeH(ink, 0xFFFF9A2E, 1.1f);
        ink.begin();
        ink.moveTo(x, y - s * 1.8f);
        ink.quadTo(x + s * 0.4f, y - s * 1f, x + s * 0.15f, y - s * 0.5f);
        ink.lineTo(x - s * 0.15f, y - s * 0.5f);
        ink.quadTo(x - s * 0.4f, y - s * 1f, x, y - s * 1.8f);
        ink.close();
        ink.colourFill(0xFFFFE27A);
    }

    /* ================================================================ room */

    private static void room(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int[] walls = {0xFFB9C9A7, 0xFFEADCC0, 0xFFA9C1D6, 0xFFE9B9A0, 0xFFD8C8E0};
        int wall = ink.lit(walls[placePick(ink, 31, walls.length)]);
        box(ink, -4, -4, w + 4, hz, wall, 0);
        if (ink.place(32) < 0.5f) {
            ink.begin();
            float x = ink.rand(0f, 20f) * u * z;
            while (x < w) {
                addRect(ink, x, -4, x + 7 * u * z, hz);
                x += 22 * u * z;
            }
            ink.colourFill(alpha(shade(wall, 0.12f), 90));
        }
        float wx = ink.rand(0.15f, 0.85f) * w;
        float ww = Math.min(w * 0.3f, 70f * u * z);
        float wt = 0.14f * h;
        float wb = hz - 0.16f * h;
        int frame = ink.lit(0xFFF2EEE6);
        window(ink, wx - ww / 2, wt, wx + ww / 2, wb, frame, ink.place(33) < 0.5f ? 0 : 1);
        if (ink.isDusk() && !wet(ink)) {
            ink.begin();
            ink.moveTo(wx - ww / 2, wb);
            ink.lineTo(wx + ww / 2, wb);
            ink.lineTo(wx + ww / 2 + 0.25f * w, h + 4);
            ink.lineTo(wx - ww / 2 + 0.25f * w, h + 4);
            ink.close();
            ink.colourFill(alpha(0xFFFFB86B, 40));
        }
        int cloth = ink.lit(new int[]{0xFFD9483B, 0xFF3C6FC4, 0xFFF0B13A, 0xFF2F8F83}[placePick(ink, 34, 4)]);
        for (int s = 0; s < 2; s++) {
            float d = s == 0 ? -1 : 1;
            float cx = wx + d * (ww / 2 + 6 * u * z);
            float cw = ww * 0.28f;
            ink.begin();
            ink.moveTo(cx - cw / 2, wt - 10 * u * z);
            ink.lineTo(cx + cw / 2, wt - 10 * u * z);
            ink.quadTo(cx + cw * 0.15f, (wt + wb) / 2, cx + cw * 0.6f, wb + 14 * u * z);
            ink.lineTo(cx - cw * 0.6f, wb + 14 * u * z);
            ink.quadTo(cx - cw * 0.15f, (wt + wb) / 2, cx - cw / 2, wt - 10 * u * z);
            ink.close();
            shapeH(ink, cloth, 1.3f);
            ink.begin();
            ink.moveTo(cx, wt - 8 * u * z);
            ink.quadTo(cx - cw * 0.05f, (wt + wb) / 2, cx + cw * 0.1f, wb + 12 * u * z);
            edge(ink, 0.9f, cloth);
        }
        lineH(ink, wx - ww / 2 - ww * 0.3f, wt - 10 * u * z, wx + ww / 2 + ww * 0.3f, wt - 10 * u * z, 2f, 0xFF6B4A33);
        boolean other = wx < w / 2;
        float fx = other ? ink.rand(0.62f, 0.8f) * w : ink.rand(0.2f, 0.38f) * w;
        float fw = ink.rand(36f, 54f) * u * z;
        float fh = fw * ink.rand(0.7f, 1.2f);
        float fy = ink.rand(0.2f, 0.26f) * h;
        int ff = ink.lit(0xFF8C5E3C);
        box(ink, fx - fw / 2, fy, fx + fw / 2, fy + fh, ff, 1.4f);
        box(ink, fx - fw / 2 + 3 * u * z, fy + 3 * u * z, fx + fw / 2 - 3 * u * z, fy + fh - 3 * u * z,
                ink.lit(0xFFBFE0EE), 1f);
        float[] hp = {fx - fw / 2 + 3 * u * z, fy + fh * 0.75f, fx - fw * 0.1f, fy + fh * 0.4f, fx + fw * 0.1f,
                fy + fh * 0.58f, fx + fw * 0.25f, fy + fh * 0.45f, fx + fw / 2 - 3 * u * z, fy + fh * 0.7f,
                fx + fw / 2 - 3 * u * z, fy + fh - 3 * u * z, fx - fw / 2 + 3 * u * z, fy + fh - 3 * u * z};
        polyH(ink, ink.lit(0xFF6E9D68), 0.9f, hp);
        float sx = other ? ink.rand(0.06f, 0.16f) * w : ink.rand(0.84f, 0.94f) * w;
        float sy = hz - 0.18f * h;
        float sw = 60 * u * z;
        box(ink, sx - sw / 2, sy, sx + sw / 2, sy + 3 * u * z, ink.lit(0xFF8C5E3C), 1.2f);
        float bx = sx - sw / 2 + 3 * u * z;
        int[] books = {0xFFD9483B, 0xFF3C6FC4, 0xFFF0B13A, 0xFF2F8F83, 0xFF8E4FA8};
        int nbk = 3 + ink.randInt(4);
        for (int k = 0; k < nbk; k++) {
            float bw = ink.rand(3.5f, 6f) * u * z;
            float bh = ink.rand(12f, 18f) * u * z;
            box(ink, bx, sy - bh, bx + bw, sy, ink.lit(books[ink.randInt(books.length)]), 1f);
            bx += bw + 0.3f * u;
        }
        if (bx < sx + sw / 2 - 12 * u * z) {
            float px = (bx + sx + sw / 2) / 2;
            polyH(ink, ink.lit(0xFFC96A4A), 1.1f, px - 5 * u * z, sy, px + 5 * u * z, sy, px + 6 * u * z, sy - 9 * u * z,
                    px - 6 * u * z, sy - 9 * u * z);
            float[] c = {px - 4 * u * z, sy - 14 * u * z, 5 * u * z, px + 4 * u * z, sy - 15 * u * z, 5 * u * z, px,
                    sy - 20 * u * z, 5 * u * z};
            puff(ink, c, 3, ink.lit(0xFF5E9A4E), 1f);
        }
        int skirt = ink.lit(0xFFF2EEE6);
        box(ink, -4, hz - 6 * u * z, w + 4, hz, skirt, 1.3f);
        int wood = ink.lit(new int[]{0xFFB8865A, 0xFF9C6B45, 0xFFC9A27A}[placePick(ink, 35, 3)]);
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(wood, -0.1f), wood, hz, h);
        float vpx = w * ink.rand(0.35f, 0.65f);
        floorLines(ink, hz, vpx, 14, 0, wood, true);
        float rx = ink.rand(0.35f, 0.65f) * w;
        float ry = hz + (h - hz) * 0.55f;
        float rw = w * 0.3f * (float) Math.sqrt(z);
        int rug = ink.lit(new int[]{0xFFC94F4A, 0xFF3F6FA8, 0xFFD8A23A}[placePick(ink, 36, 3)]);
        ink.begin();
        addOval(ink, rx - rw, ry - (h - hz) * 0.22f, rx + rw, ry + (h - hz) * 0.22f);
        shapeH(ink, rug, 1.4f);
        ink.begin();
        addOval(ink, rx - rw * 0.8f, ry - (h - hz) * 0.16f, rx + rw * 0.8f, ry + (h - hz) * 0.16f);
        ink.colourLine(2f, mix(rug, WHITE, 0.4f));
        float lx = other ? ink.rand(0.85f, 0.95f) * w : ink.rand(0.05f, 0.15f) * w;
        lamp(ink, lx, hz + 4 * u * z, hz - 0.08f * h, !isDay(ink));
        if (ink.isNight()) {
            tint(ink, -4, -4, w + 4, h + 4, alpha(0xFF101A3A, 30));
        }
    }

    private static void lamp(ComicInk ink, float x, float base, float top, boolean lit) {
        float u = ink.u;
        float z = zoom(ink);
        float sw = 16 * u * z;
        if (lit) {
            glow(ink, x, top + sw * 0.4f, sw * 6, sw * 5, LAMP, 130);
        }
        lineH(ink, x, base, x, top + sw * 0.6f, 2f, 0xFF4A3A30);
        ink.begin();
        addOval(ink, x - sw * 0.7f, base - 3 * u * z, x + sw * 0.7f, base + u);
        shapeH(ink, ink.lit(0xFF4A3A30), 1.1f);
        polyH(ink, lit ? 0xFFFFE6A0 : ink.lit(0xFFF2E6C8), 1.3f, x - sw * 0.5f, top - sw * 0.2f, x + sw * 0.5f,
                top - sw * 0.2f, x + sw * 0.85f, top + sw * 0.75f, x - sw * 0.85f, top + sw * 0.75f);
    }

    /* ================================================================ lab */

    private static void lab(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int tile = ink.lit(0xFFE3EAEE);
        box(ink, -4, -4, w + 4, hz, tile, 0);
        ink.begin();
        float ts = 18 * u * z;
        for (float y = hz; y > -4; y -= ts) {
            ink.moveTo(-4, y);
            ink.lineTo(w + 4, y);
        }
        for (float x = ink.rand(0f, ts); x < w; x += ts) {
            ink.moveTo(x, -4);
            ink.lineTo(x, hz);
        }
        ink.colourLine(0.8f, shade(tile, -0.12f));
        int band = ink.lit(0xFF35A8B8);
        box(ink, -4, 0.42f * h, w + 4, 0.42f * h + 5 * u * z, band, 1.1f);
        box(ink, -4, -4, w + 4, 0.05f * h, ink.lit(0xFFB4BCC4), 1.2f);
        float py = 0.05f * h + 3 * u * z;
        box(ink, -4, py, w + 4, py + 5 * u * z, ink.lit(0xFFC9D0D6), 1.1f);
        float jx = ink.rand(30f, 120f) * u * z;
        while (jx < w) {
            box(ink, jx, py - u, jx + 6 * u * z, py + 6 * u * z, ink.lit(0xFF9AA4AE), 1f);
            jx += ink.rand(120f, 260f) * u * z;
        }
        float mx = ink.rand(0.2f, 0.8f) * w;
        float mw = 90 * u * z;
        float mt = 0.13f * h;
        float mb = mt + mw * 0.55f;
        boolean night = !isDay(ink);
        if (night) {
            glow(ink, mx, (mt + mb) / 2, mw, mw * 0.7f, 0xFF5CF0C8, 90);
        }
        ink.roundRect(mx - mw / 2, mt, mx + mw / 2, mb, 4 * u * z, 0xFF2A3038, 1.5f);
        box(ink, mx - mw / 2 + 4 * u * z, mt + 4 * u * z, mx + mw / 2 - 4 * u * z, mb - 4 * u * z, 0xFF14283A, 0);
        ink.begin();
        float gx = mx - mw / 2 + 8 * u * z;
        float gb = mb - 9 * u * z;
        ink.moveTo(gx, gb);
        for (int k = 1; k <= 8; k++) {
            ink.lineTo(gx + (mw - 16 * u * z) * k / 8f, gb - ink.rand(0f, 1f) * (mb - mt - 18 * u * z));
        }
        ink.colourLine(1.6f, 0xFF5CF0C8);
        ink.begin();
        for (int k = 0; k < 5; k++) {
            float bx = gx + (mw - 16 * u * z) * k / 5f;
            float bh = ink.rand(0.2f, 0.5f) * (mb - mt - 18 * u * z);
            addRect(ink, bx, gb - bh, bx + 5 * u * z, gb);
        }
        ink.colourFill(alpha(0xFFF0B13A, 160));
        float sy = 0.33f * h;
        boolean left = mx > w / 2;
        float s0 = left ? ink.rand(0.04f, 0.1f) * w : ink.rand(0.55f, 0.62f) * w;
        float s1 = s0 + w * 0.36f;
        box(ink, s0, sy, s1, sy + 3 * u * z, ink.lit(0xFF9AA4AE), 1.2f);
        float jx2 = s0 + 4 * u * z;
        int[] liquids = {0xFF6BE07A, 0xFFE05AC8, 0xFF4FD6E8, 0xFFF0A040, 0xFFF4E36B};
        while (jx2 < s1 - 12 * u * z) {
            float jw = ink.rand(8f, 14f) * u * z;
            float jh = ink.rand(12f, 22f) * u * z;
            int liq = liquids[ink.randInt(liquids.length)];
            box(ink, jx2, sy - jh, jx2 + jw, sy, ink.lit(0xFFDDEEF2), 1.1f);
            box(ink, jx2 + u, sy - jh * 0.55f, jx2 + jw - u, sy - u, ink.lit(liq), 0);
            box(ink, jx2 - u * 0.5f, sy - jh - 3 * u * z, jx2 + jw + u * 0.5f, sy - jh, ink.lit(0xFF5A6070), 1f);
            jx2 += jw + ink.rand(2f, 10f) * u * z;
        }
        float ct = hz - 0.13f * h * (float) Math.sqrt(z);
        int cab = ink.lit(0xFFCAD3DA);
        box(ink, -4, ct, w + 4, hz, cab, 1.4f);
        float dx = -ink.rand(0f, 30f) * u * z;
        ink.begin();
        while (dx < w) {
            float dw = ink.rand(40f, 64f) * u * z;
            addRect(ink, dx + 2 * u * z, ct + 7 * u * z, dx + dw - 2 * u * z, hz - 3 * u * z);
            dx += dw;
        }
        edge(ink, 1f, cab);
        box(ink, -4, ct - 4 * u * z, w + 4, ct + u, ink.lit(0xFF3A4450), 1.3f);
        int items = isClose(ink) ? 3 : 4 + ink.randInt(3);
        float ix = ink.rand(0.02f, 0.12f) * w;
        for (int k = 0; k < items; k++) {
            ix += ink.rand(0.08f, 0.2f) * w;
            if (ix > w * 0.97f) {
                break;
            }
            float s = ink.rand(16f, 26f) * u * z;
            int liq = ink.lit(liquids[ink.randInt(liquids.length)]);
            float kind = ink.rand();
            glassware(ink, ix, ct - 4 * u * z, s, liq, kind, night);
        }
        int floor = ink.lit(0xFFA8B4BE);
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(floor, -0.1f), floor, hz, h);
        floorLines(ink, hz, w * ink.rand(0.4f, 0.6f), 10, 4, floor, false);
    }

    private static void glassware(ComicInk ink, float x, float base, float s, int liq, float kind, boolean night) {
        float u = ink.u;
        int glass = alpha(0xFFE6F4F8, 230);
        if (night) {
            glow(ink, x, base - s * 0.3f, s * 1.6f, s * 1.2f, liq, 110);
        }
        if (kind < 0.4f) {
            float nw = s * 0.14f;
            float[] xy = {x - nw, base - s * 1.2f, x + nw, base - s * 1.2f, x + nw, base - s * 0.75f, x + s * 0.45f,
                    base, x - s * 0.45f, base, x - nw, base - s * 0.75f};
            polyH(ink, glass, 1.3f, xy);
            polyH(ink, liq, 0, x - s * 0.24f, base - s * 0.4f, x + s * 0.24f, base - s * 0.4f, x + s * 0.43f,
                    base - u, x - s * 0.43f, base - u);
        } else if (kind < 0.7f) {
            float r = s * 0.42f;
            box(ink, x - s * 0.1f, base - s * 1.3f, x + s * 0.1f, base - r * 1.6f, glass, 1.2f);
            disc(ink, x, base - r, r, glass, 1.3f);
            ink.begin();
            ink.pen.save();
            ink.pen.clipRect(x - r, base - r * 0.9f, x + r, base);
            addCircle(ink, x, base - r, r - u);
            ink.fillOnly(liq);
            ink.pen.restore();
            box(ink, x - s * 0.1f, base - s * 1.3f, x + s * 0.1f, base - r * 1.6f, glass, 1.2f);
        } else {
            box(ink, x - s * 0.3f, base - s * 0.8f, x + s * 0.3f, base, glass, 1.3f);
            box(ink, x - s * 0.3f + u, base - s * 0.45f, x + s * 0.3f - u, base - u, liq, 0);
        }
        ink.begin();
        for (int k = 0; k < 3; k++) {
            addCircle(ink, x + ink.rand(-0.15f, 0.15f) * s, base - s * (0.9f + 0.25f * k), s * 0.05f * (1 + k * 0.3f));
        }
        ink.colourLine(1f, alpha(liq, 220));
        ink.begin();
        ink.moveTo(x - s * 0.2f, base - s * 0.2f);
        ink.lineTo(x - s * 0.15f, base - s * 0.55f);
        ink.colourLine(1.4f, alpha(WHITE, 170));
    }

    /* ================================================================ workshop / boathouse */

    private static void workshop(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int wood = ink.lit(0xFFB7895A);
        box(ink, -4, -4, w + 4, hz, wood, 0);
        float x = -ink.rand(0f, 20f) * u * z;
        ink.begin();
        while (x < w) {
            float pw = ink.rand(16f, 30f) * u * z;
            ink.moveTo(x, -4);
            ink.lineTo(x, hz);
            x += pw;
        }
        edge(ink, 0.9f, wood);
        x = -ink.rand(0f, 20f) * u * z;
        ink.begin();
        while (x < w) {
            float pw = ink.rand(16f, 30f) * u * z;
            if (ink.rand() < 0.35f) {
                addRect(ink, x, -4, x + pw, hz);
            }
            x += pw;
        }
        ink.colourFill(alpha(shade(wood, ink.place(55) < 0.5f ? -0.15f : 0.1f), 90));
        ink.begin();
        for (int k = 0; k < 7; k++) {
            float kx = ink.rand() * w;
            float ky = ink.rand(0.1f, 0.9f) * hz;
            addOval(ink, kx - 2.2f * u * z, ky - 1.2f * u * z, kx + 2.2f * u * z, ky + 1.2f * u * z);
        }
        ink.colourFill(shade(wood, -0.3f));
        box(ink, -4, -4, w + 4, 0.06f * h, ink.lit(0xFF7A5434), 1.4f);
        boolean doorRight = ink.rand() < 0.5f;
        float dw = Math.min(w * 0.3f, w * 0.2f * (float) Math.sqrt(z));
        float dx = doorRight ? w - dw * ink.rand(0.7f, 1.1f) : dw * ink.rand(-0.1f, 0.3f);
        float dt = 0.16f * h;
        ink.pen.save();
        ink.pen.clipRect(dx, dt, dx + dw, hz);
        windowView(ink, dx, dt, dx + dw, hz, 2);
        ink.pen.restore();
        int post = ink.lit(0xFF7A5434);
        box(ink, dx - 6 * u * z, dt - 6 * u * z, dx + dw + 6 * u * z, dt, post, 1.4f);
        box(ink, dx - 6 * u * z, dt, dx, hz, post, 1.4f);
        box(ink, dx + dw, dt, dx + dw + 6 * u * z, hz, post, 1.4f);
        if (!ink.isNight()) {
            ink.begin();
            ink.moveTo(dx, hz);
            ink.lineTo(dx + dw, hz);
            ink.lineTo(dx + dw + (doorRight ? -0.2f : 0.2f) * w, h + 4);
            ink.lineTo(dx + (doorRight ? -0.2f : 0.2f) * w, h + 4);
            ink.close();
            ink.colourFill(alpha(isDay(ink) ? 0xFFFFF6D8 : 0xFFFFB86B, 45));
        }
        float rackY = 0.36f * h;
        float sx0 = doorRight ? 0.04f * w : dx + dw + 0.06f * w;
        float sx1 = doorRight ? dx - 0.05f * w : 0.96f * w;
        float trim = (sx1 - sx0) * 0.08f;
        sx0 += trim;
        sx1 -= trim;
        if (sx1 - sx0 > 60 * u * z) {
            int shells = isClose(ink) ? 1 : 1 + ink.randInt(2);
            for (int k = 0; k < shells; k++) {
                float yy = rackY + k * 24 * u * z;
                int hull = ink.lit(k == 0 ? 0xFFF2EFE6 : 0xFFF0B13A);
                float mid = (sx0 + sx1) / 2;
                float deep = 16 * u * (float) Math.sqrt(z);
                ink.begin();
                ink.moveTo(sx0, yy);
                ink.quadTo(mid, yy - 3 * u * z, sx1, yy);
                ink.cubicTo(sx1 - (sx1 - sx0) * 0.12f, yy + deep, sx0 + (sx1 - sx0) * 0.2f, yy + deep, sx0, yy);
                ink.close();
                shapeH(ink, hull, 1.4f);
                ink.begin();
                ink.moveTo(sx1 - (sx1 - sx0) * 0.05f, yy + deep * 0.35f);
                ink.cubicTo(sx1 - (sx1 - sx0) * 0.2f, yy + deep * 0.8f, sx0 + (sx1 - sx0) * 0.25f, yy + deep * 0.8f,
                        sx0 + (sx1 - sx0) * 0.06f, yy + deep * 0.3f);
                ink.cubicTo(sx0 + (sx1 - sx0) * 0.2f, yy + deep * 0.95f, sx1 - (sx1 - sx0) * 0.12f, yy + deep * 0.95f,
                        sx1 - (sx1 - sx0) * 0.05f, yy + deep * 0.35f);
                ink.close();
                ink.colourFill(alpha(0xFF1A1830, 45));
                ink.begin();
                ink.moveTo(sx0 + (sx1 - sx0) * 0.04f, yy + deep * 0.2f);
                ink.quadTo(mid, yy + deep * 0.45f, sx1 - (sx1 - sx0) * 0.03f, yy + deep * 0.2f);
                ink.colourLine(1.4f, k == 0 ? 0xFF2F6FB8 : 0xFFD9483B);
                ink.begin();
                ink.moveTo(mid - (sx1 - sx0) * 0.08f, yy - 2.6f * u * z);
                ink.lineTo(mid + (sx1 - sx0) * 0.08f, yy - 2.6f * u * z);
                edge(ink, 1.6f, hull);
            }
            ink.begin();
            for (int k = 0; k < 3; k++) {
                float bx = sx0 + (sx1 - sx0) * (0.18f + 0.32f * k);
                ink.moveTo(bx, rackY - 6 * u * z);
                ink.lineTo(bx, rackY + 26 * u * z);
                ink.lineTo(bx + 6 * u * z, rackY + 26 * u * z);
            }
            edge(ink, 1.6f, 0xFF4A505A);
        }
        int oars = 1 + ink.randInt(3);
        float ox = ink.rand(0.3f, 0.6f) * w;
        for (int k = 0; k < oars; k++) {
            float oxk = ox + k * ink.rand(10f, 22f) * u * z;
            if (oxk > dx - 10 * u * z && oxk < dx + dw + 10 * u * z) {
                continue;
            }
            float lean = ink.rand(4f, 12f) * u * z;
            float top = 0.14f * h;
            lineH(ink, oxk, hz - u, oxk + lean, top + 30 * u * z, 2.6f * (float) Math.sqrt(z), 0xFFD9C29A);
            ink.begin();
            ink.moveTo(oxk + lean, top + 30 * u * z);
            ink.lineTo(oxk + lean - 4 * u * z, top);
            ink.quadTo(oxk + lean + 2 * u * z, top - 4 * u * z, oxk + lean + 6 * u * z, top);
            ink.lineTo(oxk + lean + 2 * u * z, top + 30 * u * z);
            ink.close();
            shapeH(ink, ink.lit(k == 1 ? 0xFF2F6FB8 : 0xFFD9483B), 1.2f);
        }
        float bx = doorRight ? ink.rand(0.06f, 0.2f) * w : ink.rand(0.8f, 0.94f) * w;
        float bw = 90 * u * z;
        float bt = hz - 0.12f * h * (float) Math.sqrt(z);
        int bench = ink.lit(0xFF8C5E3C);
        box(ink, bx - bw / 2, bt, bx + bw / 2, bt + 5 * u * z, bench, 1.4f);
        box(ink, bx - bw / 2 + 3 * u * z, bt + 5 * u * z, bx - bw / 2 + 8 * u * z, hz, bench, 1.2f);
        box(ink, bx + bw / 2 - 8 * u * z, bt + 5 * u * z, bx + bw / 2 - 3 * u * z, hz, bench, 1.2f);
        box(ink, bx - bw * 0.35f, bt - 10 * u * z, bx - bw * 0.15f, bt, ink.lit(0xFFD9483B), 1.1f);
        box(ink, bx + bw * 0.05f, bt - 14 * u * z, bx + bw * 0.13f, bt, ink.lit(0xFF3C6FC4), 1.1f);
        box(ink, bx + bw * 0.18f, bt - 10 * u * z, bx + bw * 0.26f, bt, ink.lit(0xFFF0B13A), 1.1f);
        float pbx = bx;
        float pby = 0.14f * h;
        float pbw = bw * 0.9f;
        box(ink, pbx - pbw / 2, pby, pbx + pbw / 2, pby + 0.2f * h, ink.lit(0xFFC9A27A), 1.3f);
        tools(ink, pbx, pby + 0.1f * h, pbw, 0.2f * h);
        float hx = ink.rand(0.35f, 0.65f) * w;
        float hy = 0.12f * h;
        lineH(ink, hx, 0.06f * h, hx, hy, 1.2f, 0xFF2A2A2A);
        if (!isDay(ink)) {
            glow(ink, hx, hy + 8 * u * z, 70 * u * z, 60 * u * z, LAMP, 120);
        }
        polyH(ink, ink.lit(0xFF2F6A5A), 1.3f, hx - 4 * u * z, hy, hx + 4 * u * z, hy, hx + 12 * u * z, hy + 8 * u * z,
                hx - 12 * u * z, hy + 8 * u * z);
        disc(ink, hx, hy + 9 * u * z, 3 * u * z, isDay(ink) ? 0xFFF2EEE0 : LAMP, 1f);
        int conc = ink.lit(0xFF9C9890);
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(conc, -0.1f), conc, hz, h);
        ink.begin();
        ink.moveTo(-4, hz);
        ink.lineTo(w + 4, hz);
        edge(ink, 1.3f, conc);
        ink.begin();
        for (int k = 0; k < 4; k++) {
            float px = ink.rand() * w;
            float py = hz + (h - hz) * ink.rand(0.2f, 0.9f);
            float r = ink.rand(14f, 40f) * u * z;
            addOval(ink, px - r, py - r * 0.25f, px + r, py + r * 0.25f);
        }
        ink.colourFill(alpha(shade(conc, -0.25f), 70));
        floorLines(ink, hz, ink.rand(0.3f, 0.7f) * w, 4, 2, conc, false);
    }

    private static void tools(ComicInk ink, float cx, float cy, float bw, float bh) {
        float u = ink.u;
        float z = zoom(ink);
        int steel = ink.lit(0xFF9AA4AE);
        int handle = ink.lit(0xFFD9483B);
        float x = cx - bw * 0.38f;
        float s = Math.min(bh * 0.35f, 14 * u * z);
        float y = cy + ink.rand(-0.2f, 0.1f) * bh;
        box(ink, x - s * 0.15f, y - s, x + s * 0.15f, y + s * 0.6f, handle, 1.1f);
        box(ink, x - s * 0.5f, y - s * 1.25f, x + s * 0.5f, y - s * 0.85f, steel, 1.1f);
        x = cx - bw * 0.12f;
        y = cy + ink.rand(-0.2f, 0.1f) * bh;
        ink.begin();
        ink.moveTo(x - s * 0.12f, y + s);
        ink.lineTo(x - s * 0.12f, y - s * 0.6f);
        ink.lineTo(x - s * 0.35f, y - s * 0.9f);
        ink.lineTo(x - s * 0.15f, y - s * 1.2f);
        ink.lineTo(x, y - s * 0.95f);
        ink.lineTo(x + s * 0.15f, y - s * 1.2f);
        ink.lineTo(x + s * 0.35f, y - s * 0.9f);
        ink.lineTo(x + s * 0.12f, y - s * 0.6f);
        ink.lineTo(x + s * 0.12f, y + s);
        ink.close();
        shapeH(ink, steel, 1.1f);
        x = cx + bw * 0.18f;
        y = cy + ink.rand(-0.2f, 0.1f) * bh;
        polyH(ink, steel, 1.1f, x - s * 0.1f, y - s, x + s * 0.9f, y - s * 0.6f, x + s * 0.9f, y - s * 0.2f,
                x - s * 0.1f, y - s * 0.4f);
        box(ink, x - s * 0.4f, y - s * 1.1f, x - s * 0.05f, y - s * 0.3f, ink.lit(0xFF8C5E3C), 1.1f);
        x = cx + bw * 0.4f;
        ink.begin();
        addCircle(ink, x, cy - s * 0.6f, s * 0.45f);
        ink.lineOnly(1.8f, hold(ink, steel));
        ink.colourLine(1f, steel);
    }

    /* ================================================================ stage */

    private static void stage(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int top;
        int bot;
        int beamC;
        if (ink.isNight()) {
            top = 0xFF0E0C16;
            bot = 0xFF1C1828;
            beamC = 0xFFFFF4D6;
        } else if (ink.isDusk()) {
            top = 0xFF3A1E5A;
            bot = 0xFFB0408A;
            beamC = 0xFFFFC8E8;
        } else {
            top = 0xFF233A78;
            bot = 0xFF4E6FB8;
            beamC = 0xFFFFF4D6;
        }
        ink.begin();
        addRect(ink, -4, -4, w + 4, hz);
        ink.gradient(top, bot, 0, hz);
        if (!ink.isNight()) {
            ink.begin();
            for (int k = 0; k < 18; k++) {
                float sx = ink.rand() * w;
                float sy = ink.rand(0.15f, 0.9f) * hz;
                float s = ink.rand(2f, 4f) * u * z;
                ink.moveTo(sx, sy - s);
                ink.lineTo(sx + s * 0.3f, sy - s * 0.3f);
                ink.lineTo(sx + s, sy);
                ink.lineTo(sx + s * 0.3f, sy + s * 0.3f);
                ink.lineTo(sx, sy + s);
                ink.lineTo(sx - s * 0.3f, sy + s * 0.3f);
                ink.lineTo(sx - s, sy);
                ink.lineTo(sx - s * 0.3f, sy - s * 0.3f);
                ink.close();
            }
            ink.colourFill(alpha(0xFFFFE8A0, 160));
        }
        int boards = ink.lit(0xFF9C6B3F);
        if (ink.isNight()) {
            boards = 0xFF5A4030;
        }
        ink.begin();
        addRect(ink, -4, hz, w + 4, h + 4);
        ink.gradient(shade(boards, -0.15f), boards, hz, h);
        ink.begin();
        ink.moveTo(-4, hz);
        ink.lineTo(w + 4, hz);
        edge(ink, 1.3f, boards);
        floorLines(ink, hz, w / 2, 16, 0, boards, true);
        float sx = ink.rand(0.38f, 0.62f) * w;
        int spots = ink.isNight() ? 1 : 1 + ink.randInt(2);
        for (int k = 0; k < spots; k++) {
            float fx = k == 0 ? sx : ink.rand(0.25f, 0.75f) * w;
            float pool = 0.24f * w * (float) Math.sqrt(z);
            float py = hz + (h - hz) * 0.62f;
            float topX = fx + ink.rand(-0.2f, 0.2f) * w;
            ink.begin();
            ink.moveTo(topX - 6 * u * z, -4);
            ink.lineTo(topX + 6 * u * z, -4);
            ink.lineTo(fx + pool, py);
            ink.lineTo(fx - pool, py);
            ink.close();
            ink.colourFill(alpha(beamC, ink.isNight() ? 46 : 30));
            ink.begin();
            addOval(ink, fx - pool, py - (h - hz) * 0.25f, fx + pool, py + (h - hz) * 0.25f);
            ink.colourFill(alpha(beamC, ink.isNight() ? 110 : 70));
        }
        int velvet = ink.lit(0xFFB02A34);
        if (ink.isNight()) {
            velvet = 0xFF6A1822;
        }
        float cwid = w * ink.rand(0.1f, 0.15f) * (float) Math.sqrt(z);
        for (int s = 0; s < 2; s++) {
            curtain(ink, s == 0, cwid, hz + (h - hz) * 0.15f, velvet);
        }
        valance(ink, 0.09f * h * (float) Math.sqrt(z), velvet);
        if (isWide(ink)) {
            float ly = h * 0.985f;
            ink.begin();
            ink.moveTo(-4, ly);
            ink.lineTo(w + 4, ly);
            edge(ink, 1.6f, boards);
            float lx = ink.rand(10f, 40f) * u;
            while (lx < w) {
                glow(ink, lx, ly, 22 * u, 14 * u, 0xFFFFE6A0, 120);
                ink.begin();
                ink.moveTo(lx - 6 * u, ly + 4 * u);
                ink.quadTo(lx, ly - 7 * u, lx + 6 * u, ly + 4 * u);
                ink.close();
                shapeH(ink, 0xFFFFE6A0, 1f);
                lx += ink.rand(70f, 110f) * u;
            }
        }
    }

    private static void curtain(ComicInk ink, boolean left, float cw, float floor, int velvet) {
        float w = ink.w;
        float u = ink.u;
        float z = zoom(ink);
        float tie = ink.h * 0.55f;
        float out = left ? -4 : w + 4;
        float in = left ? cw : w - cw;
        float pinch = left ? cw * 0.45f : w - cw * 0.45f;
        float d = left ? 1 : -1;
        ink.begin();
        ink.moveTo(out, -4);
        ink.lineTo(in + d * cw * 0.2f, -4);
        ink.quadTo(in, tie * 0.6f, pinch, tie);
        ink.quadTo(in + d * cw * 0.1f, (tie + floor) / 2, in + d * cw * 0.15f, floor);
        ink.lineTo(out, floor);
        ink.close();
        shapeH(ink, velvet, 1.8f);
        ink.begin();
        float fx = out + d * cw * 0.15f;
        while ((fx - out) * d < cw * 0.95f) {
            float t = (fx - out) * d / cw;
            float topX = fx;
            float pinchX = out + d * (cw * 0.45f) * t;
            float botX = out + d * cw * 1.1f * t;
            ink.moveTo(topX, -4);
            ink.quadTo(topX + d * cw * 0.05f, tie * 0.6f, pinchX, tie);
            ink.quadTo(pinchX + d * cw * 0.1f, (tie + floor) / 2, botX, floor);
            fx += d * cw * ink.rand(0.14f, 0.3f);
        }
        edge(ink, 1f, velvet);
        ink.begin();
        fx = out + d * cw * 0.1f;
        while ((fx - out) * d < cw * 0.9f) {
            float t = (fx - out) * d / cw;
            float fw = cw * ink.rand(0.04f, 0.08f);
            float pinchX = out + d * (cw * 0.45f) * t;
            float botX = out + d * cw * 1.1f * t;
            ink.moveTo(fx, -4);
            ink.quadTo(fx + d * cw * 0.05f, tie * 0.6f, pinchX, tie);
            ink.quadTo(pinchX + d * cw * 0.1f, (tie + floor) / 2, botX, floor);
            ink.lineTo(botX + fw, floor);
            ink.quadTo(pinchX + d * cw * 0.1f + fw * 0.5f, (tie + floor) / 2, pinchX + fw * 0.2f, tie);
            ink.quadTo(fx + d * cw * 0.05f + fw, tie * 0.6f, fx + fw, -4);
            ink.close();
            fx += d * cw * ink.rand(0.18f, 0.32f);
        }
        ink.colourFill(alpha(0xFF1A0610, 60));
        float rx = pinch;
        ink.begin();
        addOval(ink, rx - 6 * u * z, tie - 4 * u * z, rx + 6 * u * z, tie + 4 * u * z);
        shapeH(ink, 0xFFE8B84A, 1.2f);
        polyH(ink, 0xFFE8B84A, 1.1f, rx - 2 * u * z, tie + 3 * u * z, rx + 2 * u * z, tie + 3 * u * z, rx + 5 * u * z,
                tie + 18 * u * z, rx - 5 * u * z, tie + 18 * u * z);
    }

    private static void valance(ComicInk ink, float depth, int velvet) {
        float w = ink.w;
        ink.begin();
        ink.moveTo(-4, -4);
        ink.lineTo(w + 4, -4);
        ink.lineTo(w + 4, depth * 0.6f);
        float x = w + 4;
        while (x > -4) {
            float sw = ink.rand(0.12f, 0.2f) * w;
            ink.quadTo(x - sw / 2, depth * 1.3f, x - sw, depth * 0.6f);
            x -= sw;
        }
        ink.close();
        shapeH(ink, shade(velvet, -0.05f), 1.8f);
        ink.begin();
        ink.moveTo(-4, depth * 0.35f);
        ink.lineTo(w + 4, depth * 0.35f);
        ink.colourLine(2.2f, 0xFFE8B84A);
    }

    /* ================================================================ stadium */

    private static void stadium(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        float standTop = Math.max(0.2f * h, hz - 0.3f * h * (float) Math.sqrt(z));
        sky(ink, 0, standTop + 10 * u);
        celestial(ink, standTop);
        skyDetail(ink, standTop, ink.randInt(2));
        boolean night = !isDay(ink);
        for (int s = 0; s < 2; s++) {
            if (isClose(ink)) {
                break;
            }
            float tx = s == 0 ? ink.rand(0.03f, 0.12f) * w : ink.rand(0.88f, 0.97f) * w;
            float tt = 0.06f * h;
            float pw = 3 * u * z;
            box(ink, tx - pw, tt, tx + pw, standTop + 10 * u, ink.lit(0xFF7A808A), 1.1f);
            float lw = 22 * u * z;
            float lh = 12 * u * z;
            if (night) {
                glow(ink, tx, tt, 90 * u * z, 70 * u * z, 0xFFFFFFE8, 160);
                ink.begin();
                ink.moveTo(tx - lw / 2, tt);
                ink.lineTo(tx + lw / 2, tt);
                ink.lineTo(w / 2 + (tx - w / 2) * 0.1f + 0.2f * w, h);
                ink.lineTo(w / 2 + (tx - w / 2) * 0.1f - 0.2f * w, h);
                ink.close();
                ink.colourFill(alpha(0xFFFFFFE8, 22));
            }
            box(ink, tx - lw / 2, tt - lh, tx + lw / 2, tt, ink.lit(0xFF5A606A), 1.2f);
            ink.begin();
            for (int r = 0; r < 2; r++) {
                for (int c = 0; c < 4; c++) {
                    addCircle(ink, tx - lw / 2 + lw * (c + 0.5f) / 4, tt - lh + lh * (r + 0.5f) / 2, lh * 0.18f);
                }
            }
            ink.fillOnly(night ? 0xFFFFFFE8 : 0xFFE0E6EC);
        }
        int roof = ink.lit(0xFF5A606E);
        box(ink, -4, standTop - 6 * u * z, w + 4, standTop, roof, 1.4f);
        int conc = ink.lit(0xFF9AA0A8);
        float boardTop = hz - 9 * u * z;
        box(ink, -4, standTop, w + 4, boardTop, conc, 0);
        float walk = standTop + (boardTop - standTop) * ink.rand(0.45f, 0.6f);
        crowd(ink, standTop + 3 * u * z, walk - 3 * u * z, night);
        box(ink, -4, walk - 2 * u * z, w + 4, walk + 4 * u * z, shade(conc, 0.15f), 1.2f);
        crowd(ink, walk + 6 * u * z, boardTop - 2 * u * z, night);
        float ax = ink.rand(60f, 200f) * u * z;
        while (ax < w) {
            float aw = 9 * u * z;
            box(ink, ax - aw / 2, standTop, ax + aw / 2, walk - 2 * u * z, shade(conc, 0.08f), 1f);
            box(ink, ax - aw / 2, walk + 4 * u * z, ax + aw / 2, boardTop, shade(conc, 0.08f), 1f);
            ink.begin();
            for (float sy = standTop + 5 * u * z; sy < boardTop; sy += 5 * u * z) {
                if (sy > walk - 2 * u * z && sy < walk + 4 * u * z) {
                    continue;
                }
                ink.moveTo(ax - aw / 2, sy);
                ink.lineTo(ax + aw / 2, sy);
            }
            ink.colourLine(0.8f, shade(conc, -0.25f));
            ax += ink.rand(150f, 260f) * u * z;
        }
        float x = -ink.rand(0f, 40f) * u * z;
        while (x < w) {
            float bw = ink.rand(60f, 140f) * u * z;
            int c = ink.lit(AWNING[placeIndex(ink, 46, ink.randInt(AWNING.length), AWNING.length, 3)]);
            box(ink, x, boardTop, x + bw, hz, c, 1.2f);
            ink.begin();
            float bx = x + bw * 0.15f;
            int marks = 1 + ink.randInt(3);
            for (int k = 0; k < marks; k++) {
                float mw = bw * ink.rand(0.12f, 0.25f);
                addRect(ink, bx, boardTop + 3 * u * z, bx + mw, hz - 3 * u * z);
                bx += mw + bw * 0.06f;
            }
            ink.colourFill(alpha(WHITE, 200));
            x += bw;
        }
        int grass = frost(ink, ink.lit(0xFF5FA84E), 0.85f);
        float infield = hz + (h - hz) * 0.22f;
        box(ink, -4, hz, w + 4, infield, grass, 0);
        ink.begin();
        float gx = -ink.rand(0f, 60f) * u * z;
        while (gx < w) {
            addRect(ink, gx, hz, gx + 40 * u * z, infield);
            gx += 80 * u * z;
        }
        ink.colourFill(alpha(shade(grass, 0.1f), 120));
        int track = frost(ink, ink.lit(0xFFC8553D), 0.8f);
        box(ink, -4, infield, w + 4, h + 4, track, 1.3f);
        ink.begin();
        for (int k = 1; k < 5; k++) {
            float t = k / 5f;
            float y = infield + (h - infield) * t * (0.7f + 0.3f * t);
            ink.moveTo(-4, y);
            ink.lineTo(w + 4, y);
        }
        ink.lineOnly(1.1f, alpha(0xFFFFFFFF, 230));
        if (wet(ink)) {
            tint(ink, -4, infield, w + 4, h + 4, alpha(skyLow(ink), 50));
        }
    }

    private static void crowd(ComicInk ink, float top, float bottom, boolean night) {
        float u = ink.u;
        float z = zoom(ink);
        float row = 8f * u * z;
        int rows = Math.max(1, (int) ((bottom - top) / row));
        int cap = 700;
        float[] xs = new float[cap];
        float[] ys = new float[cap];
        int[] cs = new int[cap];
        int[] ss = new int[cap];
        int n = 0;
        for (int r = 0; r < rows; r++) {
            float y = top + row * (r + 0.8f);
            float x = ink.rand(0f, 8f) * u * z;
            while (x < ink.w && n < cap) {
                float step = ink.rand(5.5f, 9f) * u * z;
                if (ink.rand() < 0.08f) {
                    x += step * 2;
                    continue;
                }
                xs[n] = x;
                ys[n] = y + ink.rand(-1f, 1f) * u * z;
                cs[n] = ink.randInt(CROWD.length);
                ss[n] = ink.randInt(SKIN.length);
                n++;
                x += step;
            }
        }
        float hr = 2.4f * u * z;
        for (int c = 0; c < CROWD.length; c++) {
            ink.begin();
            for (int i = 0; i < n; i++) {
                if (cs[i] == c) {
                    ink.roundRectPath(xs[i] - hr * 1.3f, ys[i] - hr * 0.4f, xs[i] + hr * 1.3f, ys[i] + row, hr);
                }
            }
            int col = mix(mix(CROWD[c], ink.lit(CROWD[c]), 0.5f), ink.lit(0xFF9AA0A8), 0.4f);
            ink.fillOnly(col);
        }
        for (int s = 0; s < SKIN.length; s++) {
            ink.begin();
            for (int i = 0; i < n; i++) {
                if (ss[i] == s) {
                    addCircle(ink, xs[i], ys[i] - hr * 1.2f, hr);
                }
            }
            ink.fillOnly(mix(mix(SKIN[s], ink.lit(SKIN[s]), 0.5f), ink.lit(0xFF9AA0A8), 0.3f));
        }
        ink.begin();
        for (int i = 0; i < n; i += 7) {
            float d = (i & 1) == 0 ? 1 : -1;
            ink.moveTo(xs[i] + d * hr, ys[i]);
            ink.lineTo(xs[i] + d * hr * 2f, ys[i] - hr * 3.2f);
        }
        ink.colourLine(1.1f, alpha(0xFF3A3040, 160));
        tint(ink, -4, top - row, ink.w + 4, bottom, alpha(0xFF241A3A, night ? 60 : 30));
    }

    /* ================================================================ underwater */

    private static void underwater(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float hz = ink.horizonY();
        float z = zoom(ink);
        int top;
        int bot;
        if (ink.isNight()) {
            top = 0xFF1E3A66;
            bot = 0xFF081430;
        } else if (ink.isDusk()) {
            top = 0xFF7FAEA6;
            bot = 0xFF223A66;
        } else {
            top = 0xFF5FC6D8;
            bot = 0xFF1A5A8A;
        }
        ink.begin();
        addRect(ink, -4, -4, w + 4, h + 4);
        ink.gradient(top, bot, 0, h);
        ink.begin();
        for (int k = 0; k < 14; k++) {
            float y = ink.rand(0.005f, 0.06f) * h;
            float x = ink.rand(-0.05f, 1f) * w;
            float l = ink.rand(30f, 90f) * u * z;
            ink.moveTo(x, y);
            ink.quadTo(x + l * 0.25f, y - 2 * u, x + l * 0.5f, y);
            ink.quadTo(x + l * 0.75f, y + 2 * u, x + l, y);
        }
        ink.colourLine(1.4f, alpha(WHITE, 120));
        if (!ink.isNight()) {
            int rays = 4 + ink.randInt(2);
            float rx = ink.rand(0f, 0.15f) * w;
            for (int k = 0; k < rays; k++) {
                float rw = ink.rand(10f, 40f) * u * z;
                ink.begin();
                ink.moveTo(rx, -4);
                ink.lineTo(rx + rw, -4);
                ink.lineTo(rx + rw * 2.6f + 0.12f * w, hz + 0.1f * h);
                ink.lineTo(rx + rw * 0.8f + 0.12f * w, hz + 0.1f * h);
                ink.close();
                ink.colourFill(alpha(ink.isDusk() ? 0xFFFFE0B0 : WHITE, 30));
                rx += ink.rand(0.12f, 0.3f) * w;
            }
        }
        int farRock = mix(ink.lit(0xFF4A7A8A), bot, 0.4f);
        float[] fp = ridge(ink, -20, w + 20, 5, hz - 0.12f * h * z, hz - 0.02f * h, 2, 0.25f);
        hills(ink, fp, hz + 4 * u, farRock, 1.1f, true);
        int fishC = alpha(shade(bot, -0.2f), 150);
        float sx = ink.rand(0.2f, 0.8f) * w;
        float sy = ink.rand(0.3f, 0.55f) * hz;
        ink.begin();
        int school = isClose(ink) ? 4 : 9;
        for (int k = 0; k < school; k++) {
            float fx = sx + ink.rand(-60f, 60f) * u * z;
            float fy = sy + ink.rand(-20f, 20f) * u * z;
            float fs = ink.rand(4f, 7f) * u * z;
            addOval(ink, fx - fs, fy - fs * 0.4f, fx + fs, fy + fs * 0.4f);
            ink.moveTo(fx + fs * 0.8f, fy);
            ink.lineTo(fx + fs * 1.6f, fy - fs * 0.5f);
            ink.lineTo(fx + fs * 1.6f, fy + fs * 0.5f);
            ink.close();
        }
        ink.colourFill(fishC);
        int sand = ink.lit(mix(0xFFE6D3A0, top, 0.12f));
        float[] sp = ridge(ink, -20, w + 20, 4, hz - 0.02f * h, hz + 0.03f * h, 2, 0.08f);
        ridgePath(ink, sp, h + 4, true, true);
        ink.gradient(mix(sand, bot, 0.3f), sand, hz - 0.02f * h, h);
        ridgePath(ink, sp, h + 4, true, false);
        edge(ink, 1.3f, sand);
        ink.begin();
        for (int k = 0; k < 16; k++) {
            float t = ink.rand(0.08f, 1f);
            float rx2 = ink.rand() * w;
            float ry = hz + (h - hz) * t;
            float l = (12f + 40f * t) * u * z * ink.rand(0.6f, 1.2f);
            ink.moveTo(rx2 - l / 2, ry);
            ink.quadTo(rx2 - l / 4, ry - l * 0.08f, rx2, ry);
            ink.quadTo(rx2 + l / 4, ry + l * 0.08f, rx2 + l / 2, ry);
        }
        ink.colourLine(1.2f, alpha(shade(sand, -0.3f), 150));
        int kelpN = isClose(ink) ? 3 : 6;
        for (int k = 0; k < kelpN; k++) {
            float kx = ink.rand() < 0.6f ? (ink.rand() < 0.5f ? ink.rand(0f, 0.2f) : ink.rand(0.8f, 1f)) * w
                    : ink.rand() * w;
            float kb = hz + (h - hz) * ink.rand(0.1f, 0.6f);
            float kh = ink.rand(0.25f, 0.5f) * h * (float) Math.sqrt(z);
            kelp(ink, kx, kb, kh);
        }
        int[] corals = {0xFFF07A6A, 0xFFF0A040, 0xFFE05AC8, 0xFFF4E36B};
        int cn = isClose(ink) ? 1 : 3;
        for (int k = 0; k < cn; k++) {
            float cx = ink.rand(0.05f, 0.95f) * w;
            float cb = hz + (h - hz) * ink.rand(0.3f, 0.9f);
            coral(ink, cx, cb, ink.rand(24f, 40f) * u * z, ink.lit(corals[placeIndex(ink, 57, ink.randInt(corals.length), corals.length, 2)]));
        }
        int rock = ink.lit(0xFF5E7A80);
        for (int k = 0; k < 2; k++) {
            float bx = ink.rand() * w;
            boulder(ink, bx, hz + (h - hz) * ink.rand(0.4f, 1f), ink.rand(14f, 30f) * u * z, rock);
        }
        if (ink.rand() < 0.6f) {
            float stx = ink.rand(0.1f, 0.9f) * w;
            float sty = hz + (h - hz) * ink.rand(0.5f, 0.95f);
            float sr = 7 * u * z;
            ink.begin();
            for (int k = 0; k < 10; k++) {
                double a = -Math.PI / 2 + k * Math.PI / 5;
                float rr = (k & 1) == 0 ? sr : sr * 0.42f;
                float px = stx + (float) Math.cos(a) * rr;
                float py = sty + (float) Math.sin(a) * rr * 0.6f;
                if (k == 0) {
                    ink.moveTo(px, py);
                } else {
                    ink.lineTo(px, py);
                }
            }
            ink.close();
            shapeH(ink, ink.lit(0xFFF08A4A), 1.1f);
        }
        ink.begin();
        float bx = ink.rand(0.1f, 0.9f) * w;
        float by = hz + (h - hz) * 0.3f;
        for (int k = 0; k < 7; k++) {
            float t = k / 7f;
            addCircle(ink, bx + (float) Math.sin(k * 1.7f) * 4 * u * z, by - t * hz * 0.8f,
                    (1.5f + 2.5f * t) * u * (float) Math.sqrt(z));
        }
        ink.lineOnly(0.9f, alpha(WHITE, 200));
        if (ink.isNight()) {
            for (int k = 0; k < 10; k++) {
                float gx = ink.rand() * w;
                float gy = ink.rand(0.1f, 0.95f) * h;
                glow(ink, gx, gy, 8 * u, 8 * u, 0xFF5CF0E8, 150);
            }
        }
    }

    /** A kelp stalk: a thin wavering stipe and long blades streaming up and out, one shape. */
    private static void kelp(ComicInk ink, float x, float base, float ht) {
        int green = ink.lit(ink.rand() < 0.5f ? 0xFF4F8A4A : 0xFF6A8A3A);
        float sway = ink.rand(-0.18f, 0.18f) * ht;
        float tw = Math.max(ink.u * 0.8f, ht * 0.012f);
        ink.begin();
        ink.moveTo(x - tw, base);
        ink.cubicTo(x - tw + sway, base - ht * 0.35f, x - tw - sway, base - ht * 0.7f, x + sway * 0.5f, base - ht);
        ink.cubicTo(x + tw - sway, base - ht * 0.7f, x + tw + sway, base - ht * 0.35f, x + tw, base);
        ink.close();
        int blades = 6 + ink.randInt(4);
        for (int k = 0; k < blades; k++) {
            float t = 0.15f + 0.8f * (k + ink.rand(0f, 0.6f)) / blades;
            float mt = 1 - t;
            float lx = mt * mt * mt * x + 3 * mt * mt * t * (x + sway) + 3 * mt * t * t * (x - sway) + t * t * t * (x + sway * 0.5f);
            float ly = base - ht * t;
            float d = (k & 1) == 0 ? 1 : -1;
            float l = ht * ink.rand(0.14f, 0.22f) * (1.1f - 0.4f * t);
            float ang = ink.rand(0.5f, 1.0f);
            float ex = lx + d * (float) Math.cos(ang) * l;
            float ey = ly - (float) Math.sin(ang) * l;
            leaf(ink, lx, ly, ex, ey, l * ink.rand(0.16f, 0.24f));
        }
        ink.lineOnly(2.2f, hold(ink, green));
        ink.fillOnly(green);
    }

    /** Adds a leaf from (x0,y0) to the tip (x1,y1), {@code wd} at its widest, to the current path. */
    private static void leaf(ComicInk ink, float x0, float y0, float x1, float y1, float wd) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy) + 0.001f;
        float nx = -dy / len;
        float ny = dx / len;
        float mx = x0 + dx * 0.45f;
        float my = y0 + dy * 0.45f;
        ink.moveTo(x0, y0);
        ink.quadTo(mx + nx * wd, my + ny * wd, x1, y1);
        ink.quadTo(mx - nx * wd, my - ny * wd, x0, y0);
        ink.close();
    }

    /** Finger coral: a clump of rounded tubes leaning out from one base, darker at the tips. */
    private static void coral(ComicInk ink, float x, float base, float s, int col) {
        int n = 4 + ink.randInt(3);
        float[] tips = new float[n * 3];
        ink.begin();
        for (int k = 0; k < n; k++) {
            float a = -0.8f + 1.6f * (k + ink.rand(0.1f, 0.9f)) / n;
            float l = s * ink.rand(0.55f, 1.1f) * (1f - Math.abs(a) * 0.3f);
            float r = s * ink.rand(0.1f, 0.15f);
            float bx = x + a * s * 0.25f;
            float ex = x + (float) Math.sin(a) * l;
            float ey = base - (float) Math.cos(a) * l;
            float dx = ex - bx;
            float dy = ey - base;
            float len = (float) Math.sqrt(dx * dx + dy * dy) + 0.001f;
            float nx = -dy / len * r;
            float ny = dx / len * r;
            ink.moveTo(bx - nx * 1.3f, base - ny * 1.3f);
            ink.lineTo(ex - nx, ey - ny);
            ink.cubicTo(ex - nx + dx / len * r * 1.3f, ey - ny + dy / len * r * 1.3f,
                    ex + nx + dx / len * r * 1.3f, ey + ny + dy / len * r * 1.3f, ex + nx, ey + ny);
            ink.lineTo(bx + nx * 1.3f, base + ny * 1.3f);
            ink.close();
            tips[3 * k] = ex + dx / len * r * 0.2f;
            tips[3 * k + 1] = ey + dy / len * r * 0.2f;
            tips[3 * k + 2] = r * 0.75f;
        }
        addOval(ink, x - s * 0.32f, base - s * 0.12f, x + s * 0.32f, base + s * 0.06f);
        ink.lineOnly(2.4f, hold(ink, col));
        ink.fillOnly(col);
        ink.begin();
        for (int k = 0; k < n; k++) {
            addCircle(ink, tips[3 * k], tips[3 * k + 1], tips[3 * k + 2]);
        }
        ink.colourFill(shade(col, -0.25f));
        ink.begin();
        addOval(ink, x - s * 0.3f, base - s * 0.1f, x + s * 0.3f, base + s * 0.06f);
        ink.colourFill(alpha(0xFF0A1830, 50));
    }

    /* ================================================================ plain panels */

    private static void black(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        int top = mix(ink.ink, 0xFF000000, 0.3f) | 0xFF000000;
        int bot = mix(ink.ink, 0xFF2A2236, 0.5f) | 0xFF000000;
        ink.begin();
        addRect(ink, -4, -4, w + 4, h + 4);
        ink.gradient(top, bot, 0, h);
        glow(ink, w * 0.5f, h * 0.55f, w * 0.45f, h * 0.55f, 0xFF3A3450, 70);
    }

    private static void burst(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float cx = w * ink.rand(0.42f, 0.58f);
        float cy = h * ink.rand(0.42f, 0.58f);
        int acc = ink.accent;
        int pale = mix(acc, 0xFFFFF6D8, 0.82f);
        ink.begin();
        addRect(ink, -4, -4, w + 4, h + 4);
        ink.colourFill(acc);
        float far = (float) Math.hypot(w, h);
        int n = 22;
        ink.begin();
        double a = ink.rand() * Math.PI * 2 / n;
        for (int k = 0; k < n; k++) {
            double span = Math.PI * 2 / n * ink.rand(0.25f, 0.55f);
            double gap = Math.PI * 2 / n * ink.rand(0.5f, 1.4f);
            ink.moveTo(cx, cy);
            ink.lineTo(cx + (float) Math.cos(a) * far, cy + (float) Math.sin(a) * far);
            ink.lineTo(cx + (float) Math.cos(a + span) * far, cy + (float) Math.sin(a + span) * far);
            ink.close();
            a += span + gap;
        }
        ink.colourFill(mix(acc, WHITE, 0.3f));
        float r0 = h * 0.24f;
        ink.begin();
        addOval(ink, cx - r0 * 1.5f, cy - r0, cx + r0 * 1.5f, cy + r0);
        ink.colourFill(pale);
        glow(ink, cx, cy, r0 * 2.6f, r0 * 1.8f, 0xFFFFF6D8, 160);
        int spikes = 40;
        ink.begin();
        for (int k = 0; k < spikes; k++) {
            double b = (k + ink.rand() * 0.7f) * Math.PI * 2 / spikes;
            float r1 = r0 * ink.rand(1.1f, 1.7f);
            float wd = ink.rand(1.5f, 4.5f) * u;
            float px = (float) -Math.sin(b);
            float py = (float) Math.cos(b);
            float x0 = cx + (float) Math.cos(b) * r1 * 1.4f;
            float y0 = cy + (float) Math.sin(b) * r1;
            float x1 = cx + (float) Math.cos(b) * far;
            float y1 = cy + (float) Math.sin(b) * far;
            ink.moveTo(x0, y0);
            ink.lineTo(x1 + px * wd * 6, y1 + py * wd * 6);
            ink.lineTo(x1 - px * wd * 6, y1 - py * wd * 6);
            ink.close();
        }
        ink.fillOnly(0xFF0E0C14);
        ink.begin();
        for (int k = 0; k < 18; k++) {
            double b = ink.rand() * Math.PI * 2;
            float r1 = r0 * ink.rand(1.3f, 2f);
            ink.moveTo(cx + (float) Math.cos(b) * r1 * 1.4f, cy + (float) Math.sin(b) * r1);
            ink.lineTo(cx + (float) Math.cos(b) * far, cy + (float) Math.sin(b) * far);
        }
        ink.lineOnly(0.8f, mix(acc, ink.ink, 0.5f));
    }

    /* ================================================================ weather */

    private static void rain(ComicInk ink, float density, boolean storm) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = (float) Math.sqrt(zoom(ink));
        ink.begin();
        addRect(ink, -4, -4, w + 4, h + 4);
        ink.colourFill(alpha(storm ? 0xFF121A2C : 0xFF52627A, storm ? 80 : 46));
        float slant = ink.rand(-0.26f, 0.26f);
        if (storm) {
            slant += slant < 0 ? -0.14f : 0.14f;
        }
        int n = (int) ((w / u) * (h / u) / 1900f * density);
        float len0 = (storm ? 22f : 15f) * u * z;
        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] ls = new float[n];
        int[] kind = new int[n];
        for (int i = 0; i < n; i++) {
            xs[i] = ink.rand(-0.1f, 1.1f) * w;
            ys[i] = ink.rand(-0.05f, 1.0f) * h;
            ls[i] = len0 * ink.rand(0.5f, 1.4f);
            float k = ink.rand();
            kind[i] = k < 0.55f ? 0 : k < 0.9f ? 1 : 2;
        }
        for (int pass = 0; pass < 3; pass++) {
            ink.begin();
            for (int i = 0; i < n; i++) {
                if (kind[i] == pass) {
                    ink.moveTo(xs[i], ys[i]);
                    ink.lineTo(xs[i] - slant * ls[i], ys[i] + ls[i]);
                }
            }
            if (pass == 0) {
                ink.colourLine(1f * z, alpha(0xFFDDE8F4, 120));
            } else if (pass == 1) {
                ink.colourLine(1.4f * z, alpha(WHITE, 190));
            } else {
                ink.lineOnly(0.55f * z, 0xFF33405A);
            }
        }
        if (isWide(ink)) {
            ink.begin();
            float hz = ink.horizonY();
            for (int i = 0; i < 26; i++) {
                float x = ink.rand() * w;
                float t = ink.rand();
                float y = hz + (h - hz) * (0.1f + 0.9f * t);
                float s = (1.5f + 3.5f * t) * u;
                ink.moveTo(x - s, y - s * 1.2f);
                ink.lineTo(x - s * 0.3f, y);
                ink.moveTo(x + s, y - s * 1.2f);
                ink.lineTo(x + s * 0.3f, y);
                ink.moveTo(x, y - s * 1.6f);
                ink.lineTo(x, y - s * 0.2f);
            }
            ink.colourLine(1f, alpha(WHITE, 170));
        }
    }

    private static void storm(ComicInk ink) {
        rain(ink, 1.5f, true);
        if (ink.rand() < 0.8f) {
            bolt(ink);
        }
    }

    private static void bolt(ComicInk ink) {
        float u = ink.u;
        float z = (float) Math.sqrt(zoom(ink));
        boolean left = ink.rand() < 0.5f;
        float x = (left ? ink.rand(0.05f, 0.28f) : ink.rand(0.72f, 0.95f)) * ink.w;
        float end = ink.horizonY() * ink.rand(0.75f, 1f);
        int segs = 6 + ink.randInt(3);
        float[] px = new float[segs + 1];
        float[] py = new float[segs + 1];
        px[0] = x;
        py[0] = -6 * u;
        float side = ink.rand() < 0.5f ? -1 : 1;
        for (int k = 1; k <= segs; k++) {
            side = -side;
            py[k] = py[0] + (end - py[0]) * k / segs + ink.rand(-0.3f, 0.3f) * (end / segs);
            px[k] = px[k - 1] + side * ink.rand(6f, 20f) * u * z;
        }
        int bk = 2 + ink.randInt(segs - 3);
        float bex = px[bk] + (px[bk] > x ? 1 : -1) * ink.rand(20f, 40f) * u * z;
        float bey = py[bk] + ink.rand(25f, 45f) * u * z;
        glow(ink, px[segs / 3], py[segs / 3], 40 * u * z, 70 * u * z, 0xFFDCE8FF, 70);
        ink.begin();
        for (int k = 0; k <= segs; k++) {
            float t = k / (float) segs;
            float hw = (4.5f - 3.8f * t) * u * z;
            if (k == 0) {
                ink.moveTo(px[k] - hw, py[k]);
            } else {
                ink.lineTo(px[k] - hw, py[k]);
            }
        }
        ink.lineTo(px[segs], py[segs] + 4 * u * z);
        for (int k = segs; k >= 0; k--) {
            float t = k / (float) segs;
            float hw = (4.5f - 3.8f * t) * u * z;
            ink.lineTo(px[k] + hw, py[k]);
        }
        ink.close();
        float bw = 1.6f * u * z;
        ink.moveTo(px[bk] - bw, py[bk]);
        ink.lineTo((px[bk] + bex) / 2 + 6 * u * z, (py[bk] + bey) / 2);
        ink.lineTo(bex, bey);
        ink.lineTo((px[bk] + bex) / 2 + 6 * u * z + bw, (py[bk] + bey) / 2);
        ink.lineTo(px[bk] + bw, py[bk]);
        ink.close();
        ink.fillOnly(0xFFFFF8D0);
        ink.lineOnly(1.1f, 0xFF6E7A96);
    }

    private static void fog(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = zoom(ink);
        float hz = ink.horizonY();
        int fc = fogColour(ink);
        ink.begin();
        addRect(ink, -4, -4, w + 4, h + 4);
        ink.colourFill(alpha(fc, 55));
        int n = 4 + ink.randInt(3);
        float[] wispY = new float[n];
        float[] seg = new float[40];
        float[] bump = new float[40];
        for (int k = 0; k < n; k++) {
            float y = k < 2 ? hz + ink.rand(-0.08f, 0.05f) * h : ink.rand(0.62f, 0.8f) * h;
            if (k == n - 1) {
                y = ink.rand(0.3f, 0.5f) * h;
            }
            float bh = ink.rand(14f, 36f) * u * z;
            wispY[k] = y;
            float x0 = -ink.rand(0.05f, 0.3f) * w;
            int m = 0;
            float cx = x0;
            while (cx < w + 4 && m < seg.length) {
                seg[m] = ink.rand(50f, 130f) * u * z;
                bump[m] = ink.rand(0.2f, 0.7f);
                cx += seg[m];
                m++;
            }
            int a = (int) ink.rand(55f, 95f);
            for (int layer = 0; layer < 3; layer++) {
                float sc = 1.7f - 0.55f * layer;
                ink.begin();
                cx = x0;
                ink.moveTo(cx, y + bh * 0.25f - bh * 0.25f * sc);
                for (int i = 0; i < m; i++) {
                    ink.quadTo(cx + seg[i] / 2, y + bh * 0.25f - (0.25f + bump[i]) * bh * sc, cx + seg[i],
                            y + bh * 0.25f - bh * 0.25f * sc);
                    cx += seg[i];
                }
                ink.lineTo(cx, y + bh * 0.25f + bh * 0.35f * sc);
                for (int i = m - 1; i >= 0; i--) {
                    ink.quadTo(cx - seg[i] / 2, y + bh * 0.25f + (0.35f + bump[i] * 0.5f) * bh * sc, cx - seg[i],
                            y + bh * 0.25f + bh * 0.35f * sc);
                    cx -= seg[i];
                }
                ink.close();
                ink.colourFill(alpha(fc, a / 3 + 4));
            }
        }
        ink.begin();
        for (int k = 0; k < 3; k++) {
            float y = wispY[k % n] - ink.rand(1f, 4f) * u * z;
            float x = ink.rand(-0.1f, 0.7f) * w;
            float l = ink.rand(0.15f, 0.35f) * w;
            ink.moveTo(x, y);
            ink.quadTo(x + l * 0.3f, y - 4 * u * z, x + l * 0.6f, y);
            ink.quadTo(x + l * 0.8f, y + 3 * u * z, x + l, y - u);
        }
        ink.lineOnly(0.8f, shade(fc, -0.25f));
    }

    private static void snow(ComicInk ink) {
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float z = (float) Math.sqrt(zoom(ink));
        if (!ink.isNight()) {
            ink.begin();
            addRect(ink, -4, -4, w + 4, h + 4);
            ink.colourFill(alpha(0xFFDDE6F0, 34));
        }
        int n = (int) ((w / u) * (h / u) / 2300f);
        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] rs = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = ink.rand() * w;
            ys[i] = ink.rand() * h;
            float t = ink.rand();
            rs[i] = u * z * (0.8f + 2.8f * t * t * t);
        }
        ink.begin();
        for (int i = 0; i < n; i++) {
            if (rs[i] < 2.6f * u * z) {
                addCircle(ink, xs[i], ys[i], rs[i]);
            }
        }
        ink.colourFill(alpha(0xFFF7FAFF, 235));
        ink.begin();
        for (int i = 0; i < n; i++) {
            if (rs[i] >= 2.6f * u * z) {
                addCircle(ink, xs[i], ys[i], rs[i]);
            }
        }
        ink.fillOnly(0xFFF7FAFF);
        ink.lineOnly(0.55f, 0xFF8FA0B8);
    }
}
