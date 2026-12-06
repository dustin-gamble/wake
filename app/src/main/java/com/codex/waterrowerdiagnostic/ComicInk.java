package com.codex.waterrowerdiagnostic;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * The comic artist's toolkit. Every panel is drawn three times with the same geometry - PENCIL
 * (light blue sketch lines on paper), INK (black lines, white fills, spot blacks) and COLOUR (flat
 * colour under the same black lines) - and the game reveals them in that order as the rower pulls.
 * Art code calls these helpers and never asks which pass it is in; the mode decides what a call
 * puts on the paper.
 *
 * <p>The rule that makes the passes line up: geometry randomness comes from {@link #rand()}, which
 * is seeded per panel and consumed identically in every pass. Never branch on the mode in a way
 * that changes how many times {@link #rand()} is called.
 *
 * <p>Sizes: {@link #u} is one "unit", h/400, so a line drawn {@code 2.5f * ink.u} wide looks the
 * same on a 421 px tablet panel and a 1200 px review sheet.
 */
final class ComicInk {

    enum Mode { PENCIL, INK, COLOUR }

    static final int PENCIL_COLOUR = 0xFF6E9BD1;

    final ComicPen pen;
    final Mode mode;
    final float w;
    final float h;
    /** One unit: h / 400. Line weights and small offsets are multiples of this. */
    final float u;
    final int paper;
    final int ink;
    final int accent;
    final String time;
    final String weather;
    final String shot;
    private final Random rng;
    private final Random jitter;
    /**
     * Seed for one place in one issue (issue id + scene), the same in every panel set there. Pick
     * palettes from it with {@link #place(int)} - wall paint, roof colours, which boats are moored -
     * so a room keeps its colours from panel to panel. Geometry still comes from {@link #rand()}.
     */
    long place;

    /** A stable 0..1 for this issue's place, one per salt. Never advances {@link #rand()}. */
    float place(int salt) {
        long x = place + 0x9E3779B97F4A7C15L * (salt + 1);
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        x ^= x >>> 31;
        return (x >>> 40) / (float) (1 << 24);
    }

    /** Where each speaker's head is, for bubble tails: id -> {x, y, radius}. */
    final Map<String, float[]> anchors = new LinkedHashMap<>();

    ComicInk(ComicPen pen, Mode mode, float w, float h, ComicIssue.Palette palette, long seed,
             String time, String weather, String shot) {
        this.pen = pen;
        this.mode = mode;
        this.w = w;
        this.h = h;
        this.u = h / 400f;
        this.paper = palette.paper;
        this.ink = palette.ink;
        this.accent = palette.accent;
        this.time = time;
        this.weather = weather;
        this.shot = shot;
        this.rng = new Random(seed);
        this.jitter = new Random(seed ^ 0x5DEECE66DL);
    }

    /* ---------------------------------------------------------------- staging conventions */

    /**
     * Where feet stand, by shot. Scenes put their ground (or waterline) here in a wide shot; in
     * medium and close shots it is below the panel, so figures are cut off at the thigh or chest.
     */
    float groundY() {
        switch (shot) {
            case "medium": return h * 1.55f;
            case "close": return h * 3.6f;
            default: return h * 0.88f;
        }
    }

    /** Height of an adult standing figure for this shot. Props scale by this too. */
    float figureH() {
        switch (shot) {
            case "medium": return h * 1.4f;
            case "close": return h * 3.4f;
            default: return h * 0.58f;
        }
    }

    /** The horizon for this shot: a fraction of h where sky meets land or sea. */
    float horizonY() {
        switch (shot) {
            case "medium": return h * 0.62f;
            case "close": return h * 0.72f;
            default: return h * 0.55f;
        }
    }

    boolean isNight() {
        return "night".equals(time);
    }

    boolean isDusk() {
        return "dusk".equals(time);
    }

    /* ---------------------------------------------------------------- randomness */

    /** Geometry randomness, identical in every pass. */
    float rand() {
        return rng.nextFloat();
    }

    float rand(float a, float b) {
        return a + (b - a) * rng.nextFloat();
    }

    int randInt(int n) {
        return rng.nextInt(n);
    }

    /* ---------------------------------------------------------------- path */

    void begin() {
        pen.begin();
    }

    void moveTo(float x, float y) {
        pen.moveTo(x, y);
    }

    void lineTo(float x, float y) {
        pen.lineTo(x, y);
    }

    void quadTo(float cx, float cy, float x, float y) {
        pen.quadTo(cx, cy, x, y);
    }

    void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
        pen.cubicTo(x1, y1, x2, y2, x, y);
    }

    void close() {
        pen.close();
    }

    /* ---------------------------------------------------------------- painting the current path */

    /** Fill and outline the current path at the default weight (2.4 units). */
    void shape(int fill) {
        shape(fill, 2.4f);
    }

    /**
     * Fill and outline the current path. {@code weight} in units; 0 draws no outline.
     * PENCIL: sketch lines only. INK: paper fill (or solid black for very dark colours - the spot
     * blacks that make a comic read), black outline. COLOUR: the colour, black outline.
     */
    void shape(int fill, float weight) {
        fillOnly(fill);
        if (weight > 0) {
            lineOnly(weight);
        }
    }

    /** Fill with no outline: COLOUR the colour, INK paper or a spot black, PENCIL nothing. */
    void fillOnly(int fill) {
        if (alpha(fill) == 0) {
            return;
        }
        switch (mode) {
            case PENCIL:
                return;
            case INK:
                if (alpha(fill) > 200) {
                    pen.fill(isSpotBlack(fill) ? ink : paper);
                }
                return;
            default:
                pen.fill(fill);
        }
    }

    /** Outline only, {@code weight} in units. */
    void lineOnly(float weight) {
        lineOnly(weight, ink);
    }

    /** An outline in a colour of its own in the COLOUR pass (a glowing edge, a coloured seam). */
    void lineOnly(float weight, int colour) {
        if (mode == Mode.PENCIL) {
            float wpx = Math.max(1f, weight * u * 0.45f);
            pen.stroke(withAlpha(PENCIL_COLOUR, 200), wpx);
            pen.save();
            pen.translate((jitter.nextFloat() - 0.5f) * 2.2f * u, (jitter.nextFloat() - 0.5f) * 2.2f * u);
            pen.stroke(withAlpha(PENCIL_COLOUR, 90), wpx);
            pen.restore();
            return;
        }
        pen.stroke(mode == Mode.INK ? ink : colour, weight * u);
    }

    /**
     * A detail line that is only colour - a highlight, a glint, a ripple tint. Invisible in PENCIL
     * and INK, so use it for things that should arrive with the colour.
     */
    void colourLine(float weight, int colour) {
        if (mode == Mode.COLOUR) {
            pen.stroke(colour, weight * u);
        }
    }

    /** Fill only in the COLOUR pass (shading, glows, tints). Nothing in PENCIL or INK. */
    void colourFill(int colour) {
        if (mode == Mode.COLOUR) {
            pen.fill(colour);
        }
    }

    /** A vertical gradient over the current path in COLOUR; paper in INK; nothing in PENCIL. */
    void gradient(int top, int bottom, float y0, float y1) {
        switch (mode) {
            case PENCIL:
                return;
            case INK:
                pen.fill(isSpotBlack(top) && isSpotBlack(bottom) ? ink : paper);
                return;
            default:
                pen.fillGradient(top, bottom, y0, y1);
        }
    }

    /* ---------------------------------------------------------------- shapes */

    void rect(float l, float t, float r, float b, int fill) {
        rect(l, t, r, b, fill, 2.4f);
    }

    void rect(float l, float t, float r, float b, int fill, float weight) {
        begin();
        moveTo(l, t);
        lineTo(r, t);
        lineTo(r, b);
        lineTo(l, b);
        close();
        shape(fill, weight);
    }

    void roundRect(float l, float t, float r, float b, float rad, int fill, float weight) {
        roundRectPath(l, t, r, b, rad);
        shape(fill, weight);
    }

    void roundRectPath(float l, float t, float r, float b, float rad) {
        rad = Math.min(rad, Math.min((r - l) / 2f, (b - t) / 2f));
        begin();
        moveTo(l + rad, t);
        lineTo(r - rad, t);
        quadTo(r, t, r, t + rad);
        lineTo(r, b - rad);
        quadTo(r, b, r - rad, b);
        lineTo(l + rad, b);
        quadTo(l, b, l, b - rad);
        lineTo(l, t + rad);
        quadTo(l, t, l + rad, t);
        close();
    }

    void oval(float l, float t, float r, float b, int fill) {
        oval(l, t, r, b, fill, 2.4f);
    }

    void oval(float l, float t, float r, float b, int fill, float weight) {
        ovalPath(l, t, r, b);
        shape(fill, weight);
    }

    /** An ellipse as four cubic arcs (k = 0.5523). */
    void ovalPath(float l, float t, float r, float b) {
        float cx = (l + r) / 2f;
        float cy = (t + b) / 2f;
        float rx = (r - l) / 2f;
        float ry = (b - t) / 2f;
        float kx = rx * 0.5523f;
        float ky = ry * 0.5523f;
        begin();
        moveTo(cx, t);
        cubicTo(cx + kx, t, r, cy - ky, r, cy);
        cubicTo(r, cy + ky, cx + kx, b, cx, b);
        cubicTo(cx - kx, b, l, cy + ky, l, cy);
        cubicTo(l, cy - ky, cx - kx, t, cx, t);
        close();
    }

    void circle(float cx, float cy, float r, int fill) {
        oval(cx - r, cy - r, cx + r, cy + r, fill, 2.4f);
    }

    void circle(float cx, float cy, float r, int fill, float weight) {
        oval(cx - r, cy - r, cx + r, cy + r, fill, weight);
    }

    /** A closed polygon from x,y pairs. */
    void poly(int fill, float weight, float... xy) {
        begin();
        moveTo(xy[0], xy[1]);
        for (int k = 2; k + 1 < xy.length; k += 2) {
            lineTo(xy[k], xy[k + 1]);
        }
        close();
        shape(fill, weight);
    }

    /** A single line, {@code weight} in units, visible in every pass. */
    void line(float x1, float y1, float x2, float y2, float weight) {
        begin();
        moveTo(x1, y1);
        lineTo(x2, y2);
        lineOnly(weight);
    }

    /** A rectangle filled in every pass with a fixed colour (paper-safe: used for the panel ground). */
    void solid(float l, float t, float r, float b, int colour) {
        pen.fillRect(l, t, r, b, colour);
    }

    /** Text that is part of the art (a sign, a label on a crate): pencil grey, then ink. */
    void text(String s, float x, float y, float size, int font) {
        pen.text(s, x, y, size, font, mode == Mode.PENCIL ? withAlpha(PENCIL_COLOUR, 200) : ink);
    }

    /* ---------------------------------------------------------------- texture */

    /**
     * Parallel hatching inside a rectangle (clip it yourself for other shapes). Visible in INK and
     * COLOUR as thin ink lines - the classic way to darken a shadow without a fill.
     */
    void hatch(float l, float t, float r, float b, float angleDeg, float spacing, float weight) {
        if (mode == Mode.PENCIL) {
            return;
        }
        pen.save();
        pen.clipRect(l, t, r, b);
        float cx = (l + r) / 2f;
        float cy = (t + b) / 2f;
        float span = (float) Math.hypot(r - l, b - t);
        pen.translate(cx, cy);
        pen.rotate(angleDeg);
        pen.begin();
        for (float x = -span / 2f; x <= span / 2f; x += spacing) {
            pen.moveTo(x, -span / 2f);
            pen.lineTo(x, span / 2f);
        }
        pen.stroke(withAlpha(ink, 150), weight * u);
        pen.restore();
    }

    /**
     * Ben-Day dots - the printed-comic tone - over a rectangle in the COLOUR pass only. Radius in
     * units, spacing in units. Use sparingly: every dot is a path segment.
     */
    void dots(float l, float t, float r, float b, int colour, float spacing, float radius) {
        if (mode != Mode.COLOUR) {
            return;
        }
        float sp = spacing * u;
        float rad = radius * u;
        if (sp < 2f || (r - l) * (b - t) / (sp * sp) > 6000) {
            return; // guard: too many dots is a bake-time problem, not a look
        }
        pen.begin();
        int row = 0;
        for (float y = t; y <= b; y += sp * 0.866f, row++) {
            float off = (row & 1) == 0 ? 0 : sp / 2f;
            for (float x = l + off; x <= r; x += sp) {
                circlePathInto(x, y, rad);
            }
        }
        pen.fill(colour);
    }

    private void circlePathInto(float cx, float cy, float r) {
        float k = r * 0.5523f;
        pen.moveTo(cx, cy - r);
        pen.cubicTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy);
        pen.cubicTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r);
        pen.cubicTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy);
        pen.cubicTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r);
        pen.close();
    }

    /** Radiating action lines from (cx, cy), between radius r0 and the panel edge. All passes. */
    void burstLines(float cx, float cy, float r0, int count, float weight) {
        float far = (float) Math.hypot(w, h);
        pen.begin();
        for (int k = 0; k < count; k++) {
            double a = (k + rand() * 0.6f) * Math.PI * 2 / count;
            float r1 = r0 * rand(0.9f, 1.4f);
            pen.moveTo(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1);
            pen.lineTo(cx + (float) Math.cos(a) * far, cy + (float) Math.sin(a) * far);
        }
        lineOnly(weight);
    }

    /* ---------------------------------------------------------------- speakers */

    /** Record where a character's head is so a bubble tail can point at it. Call once per figure. */
    void anchor(String id, float x, float y, float radius) {
        anchors.put(id, new float[]{x, y, radius});
    }

    /* ---------------------------------------------------------------- colour helpers */

    static int alpha(int c) {
        return (c >>> 24) & 0xFF;
    }

    static int withAlpha(int c, int a) {
        return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    /** Darken (f < 0) toward black or lighten (f > 0) toward white. */
    static int shade(int c, float f) {
        return f < 0 ? mix(c, (c & 0xFF000000), -f) : mix(c, (c & 0xFF000000) | 0xFFFFFF, f);
    }

    static float luminance(int c) {
        float r = ((c >> 16) & 0xFF) / 255f;
        float g = ((c >> 8) & 0xFF) / 255f;
        float b = (c & 0xFF) / 255f;
        return 0.299f * r + 0.587f * g + 0.114f * b;
    }

    static boolean isSpotBlack(int c) {
        return luminance(c) < 0.16f;
    }

    /**
     * The time of day applied to a colour: dusk warms and dims it, night turns it blue and dark.
     * Scenes call this on their base colours so one palette serves all three times.
     */
    int lit(int c) {
        if (isNight()) {
            return mix(c, 0xFF101A3A, 0.62f);
        }
        if (isDusk()) {
            return mix(c, 0xFFB0506A, 0.28f);
        }
        return c;
    }
}
