package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Props and panel-wide effects for COMICS, in the house style: bold black outlines, flat colour
 * plus one shadow tone, chunky shapes that still read when a prop is small in a wide shot or held
 * in a hand. Every prop goes through {@link ComicInk}'s helpers so the PENCIL, INK and COLOUR
 * passes line up, takes its geometry randomness from {@code ink.rand()} only, and runs its colours
 * through {@code ink.lit()} so it sits in dusk and night scenes (lights and flames stay bright).
 *
 * <p>Props are drawn in their own frame: the origin on the ground line at the prop's x, one unit
 * = {@code figureH} (an adult's height), y up is negative, facing right unless flipped.
 *
 * <p><b>Held items</b> come through the same {@link #draw} with the hand as the ground line and a
 * smaller {@code figureH} (ComicCast passes 0.55-0.9 of the holder's height). Every held item is
 * drawn with its grip at the bottom, so it stands on the hand: the pole of a flag, the shaft of an
 * oar or umbrella, the pommel of a sword, the bow of a key. Four props look different in a hand
 * and switch when drawn smaller than {@link #heldBelow} of the shot's adult height: the sword
 * (planted point-down on the ground, blade up in a hand), the lantern (stands on the ground, hangs
 * from its bail in a hand), the telescope (tripod on the ground, a spyglass in a hand) and the egg
 * (on its stand on the ground, resting on the palm in a hand).
 *
 * <p><b>Flip</b>: {@code flip:false} always matches a figure facing right. Ships, cars, the launch
 * and the bike point their bows and noses right. A rower faces the stern, so an unflipped
 * {@code boat} or {@code rowboat} has its bow on the LEFT, set for a "row" figure facing right;
 * flip it for a rower facing left. Boats drawn in front of the cast find whoever sits in them by
 * their head anchors: a rigger or rowlock at every seat, and the boat's inside hidden behind them.
 */
final class ComicProps {

    private ComicProps() {
    }

    /**
     * Below this fraction of the shot's adult height, a sword, lantern, telescope or egg is drawn as held.
     * Each sits above the largest size ComicCast holds it at (a big adult: 1.2 x its k) and below a
     * ground prop at scale 1. Change both together.
     */
    static float heldBelow(String id) {
        switch (id) {
            case "sword": return 0.95f;
            case "lantern": return 0.8f;
            case "telescope": return 0.85f;
            case "egg": return 0.7f;
            default: return 0f;
        }
    }

    private static final int WHITE = 0xFFFFFFFF;

    /**
     * Prop {@code id} standing on {@code groundY} centred at {@code x}, sized against an adult of
     * height {@code figureH} (a crate is about a quarter of that). {@code colour} 0 means the prop's
     * own colours; {@code label} is text for a sign. Also used for held props, at a hand.
     */
    static void draw(ComicInk ink, String id, float x, float groundY, float figureH, boolean flip,
                     int colour, String label) {
        if (id == null || !(figureH > 0f)) {
            return;
        }
        G g = new G(ink, figureH);
        g.held = figureH < ink.figureH() * heldBelow(id);
        g.px = x;
        g.py = groundY;
        // Every prop's flip:false matches a figure facing right. A rower faces the stern, so an
        // unflipped boat or rowboat has its bow on the LEFT, ready for a "row" figure facing right.
        boolean turn = "boat".equals(id) || "rowboat".equals(id) ? !flip : flip;
        g.mirror = turn;
        ComicPen pen = ink.pen;
        pen.save();
        try {
            pen.translate(x, groundY);
            if (turn && !"sign".equals(id)) {
                pen.scale(-1f, 1f);
            }
            switch (id) {
                case "boat": shell(g, colour); break;
                case "rowboat": rowboat(g, colour); break;
                case "ship": ship(g, colour); break;
                case "car": car(g, colour); break;
                case "bike": bike(g, colour); break;
                case "tree": tree(g, colour); break;
                case "rock": rock(g, colour); break;
                case "crate": crate(g, colour); break;
                case "chest": chest(g, colour); break;
                case "door": door(g, colour); break;
                case "table": table(g, colour); break;
                case "chair": chair(g, colour); break;
                case "computer": computer(g, colour); break;
                case "phone": phone(g, colour); break;
                case "book": book(g, colour); break;
                case "map": map(g, colour); break;
                case "lamp": lamp(g, colour); break;
                case "lantern": lantern(g, colour); break;
                case "sign": sign(g, colour, label, flip); break;
                case "flag": flag(g, colour); break;
                case "rocket": rocket(g, colour); break;
                case "campfire": campfire(g, colour); break;
                case "tent": tent(g, colour); break;
                case "trophy": trophy(g, colour); break;
                case "key": key(g, colour); break;
                case "sword": sword(g, colour); break;
                case "shield": shield(g, colour); break;
                case "potion": potion(g, colour); break;
                case "coin": coin(g, colour); break;
                case "ball": ball(g, colour); break;
                case "clock": clock(g, colour); break;
                case "telescope": telescope(g, colour); break;
                case "umbrella": umbrella(g, colour); break;
                case "letter": letter(g, colour); break;
                case "balloon": balloon(g, colour); break;
                case "oar": oar(g, colour); break;
                case "barrel": barrel(g, colour); break;
                case "bench": bench(g, colour); break;
                case "egg": egg(g, colour); break;
                case "radio": radio(g, colour); break;
                case "launch": launch(g, colour, label); break;
                default: crate(g, colour); break;
            }
        } finally {
            pen.restore();
        }
    }

    /* ================================================================ the prop's frame */

    /** Drawing in a prop's frame: coordinates in figure heights, line weights scaled to the prop. */
    private static final class G {
        final ComicInk k;
        final float f;
        float lw;
        boolean held;
        float px;
        float py;
        boolean mirror;

        G(ComicInk k, float f) {
            this.k = k;
            this.f = f;
            float ratio = f / Math.max(1f, k.h * 0.58f);
            lw = clamp(2.5f * (float) Math.sqrt(ratio), 0.9f, 4.6f);
        }

        int lit(int c) {
            return k.lit(c);
        }

        float r(float a, float b) {
            return k.rand(a, b);
        }

        boolean dark() {
            return k.isNight() || k.isDusk();
        }

        /** How strongly lights show: faint by day, strong at night. */
        int lightAlpha(int day, int dusk, int night) {
            return k.isNight() ? night : k.isDusk() ? dusk : day;
        }

        void b() {
            k.begin();
        }

        void m(float x, float y) {
            k.moveTo(x * f, y * f);
        }

        void l(float x, float y) {
            k.lineTo(x * f, y * f);
        }

        void q(float cx, float cy, float x, float y) {
            k.quadTo(cx * f, cy * f, x * f, y * f);
        }

        void c(float x1, float y1, float x2, float y2, float x, float y) {
            k.cubicTo(x1 * f, y1 * f, x2 * f, y2 * f, x * f, y * f);
        }

        void z() {
            k.close();
        }

        void shape(int col) {
            k.shape(col, lw);
        }

        void shape(int col, float wm) {
            k.shape(col, lw * wm);
        }

        void fill(int col) {
            k.fillOnly(col);
        }

        void line(float wm) {
            k.lineOnly(lw * wm);
        }

        void line(float wm, int col) {
            k.lineOnly(lw * wm, col);
        }

        void cfill(int col) {
            k.colourFill(col);
        }

        void cline(float wm, int col) {
            k.colourLine(lw * wm, col);
        }

        void rectP(float x0, float y0, float x1, float y1) {
            b();
            m(x0, y0);
            l(x1, y0);
            l(x1, y1);
            l(x0, y1);
            z();
        }

        void rect(float x0, float y0, float x1, float y1, int col) {
            rectP(x0, y0, x1, y1);
            shape(col);
        }

        void rect(float x0, float y0, float x1, float y1, int col, float wm) {
            rectP(x0, y0, x1, y1);
            shape(col, wm);
        }

        void rrectP(float x0, float y0, float x1, float y1, float rad) {
            k.roundRectPath(x0 * f, y0 * f, x1 * f, y1 * f, rad * f);
        }

        void rrect(float x0, float y0, float x1, float y1, float rad, int col, float wm) {
            rrectP(x0, y0, x1, y1, rad);
            shape(col, wm);
        }

        void ovalInto(float cx, float cy, float rx, float ry, boolean ccw) {
            float kx = rx * 0.5523f;
            float ky = ry * 0.5523f;
            m(cx, cy - ry);
            if (!ccw) {
                c(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy);
                c(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry);
                c(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy);
                c(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry);
            } else {
                c(cx - kx, cy - ry, cx - rx, cy - ky, cx - rx, cy);
                c(cx - rx, cy + ky, cx - kx, cy + ry, cx, cy + ry);
                c(cx + kx, cy + ry, cx + rx, cy + ky, cx + rx, cy);
                c(cx + rx, cy - ky, cx + kx, cy - ry, cx, cy - ry);
            }
            z();
        }

        void ovalP(float cx, float cy, float rx, float ry) {
            b();
            ovalInto(cx, cy, rx, ry, false);
        }

        void oval(float cx, float cy, float rx, float ry, int col) {
            ovalP(cx, cy, rx, ry);
            shape(col);
        }

        void oval(float cx, float cy, float rx, float ry, int col, float wm) {
            ovalP(cx, cy, rx, ry);
            shape(col, wm);
        }

        void circle(float cx, float cy, float rad, int col, float wm) {
            oval(cx, cy, rad, rad, col, wm);
        }

        /** A ring with a real hole (non-zero winding: the inner circle runs the other way). */
        void ringP(float cx, float cy, float ro, float ri) {
            b();
            ovalInto(cx, cy, ro, ro, false);
            ovalInto(cx, cy, ri, ri, true);
        }

        void polyP(float... xy) {
            b();
            m(xy[0], xy[1]);
            for (int i = 2; i + 1 < xy.length; i += 2) {
                l(xy[i], xy[i + 1]);
            }
            z();
        }

        void poly(int col, float wm, float... xy) {
            polyP(xy);
            shape(col, wm);
        }

        void seg(float x0, float y0, float x1, float y1, float wm) {
            b();
            m(x0, y0);
            l(x1, y1);
            line(wm);
        }

        void cseg(float x0, float y0, float x1, float y1, float wm, int col) {
            b();
            m(x0, y0);
            l(x1, y1);
            cline(wm, col);
        }

        /** Polyline arc (degrees, screen angles: 90 is straight down). Appends; moves first if asked. */
        void arc(float cx, float cy, float rx, float ry, float a0, float a1, boolean move) {
            int n = Math.max(3, (int) (Math.abs(a1 - a0) / 9f));
            for (int i = 0; i <= n; i++) {
                double a = Math.toRadians(a0 + (a1 - a0) * i / n);
                float x = cx + (float) Math.cos(a) * rx;
                float y = cy + (float) Math.sin(a) * ry;
                if (i == 0 && move) {
                    m(x, y);
                } else {
                    l(x, y);
                }
            }
        }

        /** An annular band from angle a0 to a1. */
        void bandP(float cx, float cy, float ro, float ri, float a0, float a1) {
            b();
            arc(cx, cy, ro, ro, a0, a1, true);
            arc(cx, cy, ri, ri, a1, a0, false);
            z();
        }

        /** A capsule (or a flat-ended bar) from (x0,y0) to (x1,y1), half-widths h0 and h1. */
        void tubeP(float x0, float y0, float x1, float y1, float h0, float h1, boolean round) {
            float dx = x1 - x0;
            float dy = y1 - y0;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 1e-6f) {
                len = 1e-6f;
            }
            float ux = dx / len;
            float uy = dy / len;
            float nx = -uy;
            float ny = ux;
            float kk = 0.5523f;
            b();
            m(x0 + nx * h0, y0 + ny * h0);
            l(x1 + nx * h1, y1 + ny * h1);
            if (round) {
                c(x1 + nx * h1 + ux * h1 * kk, y1 + ny * h1 + uy * h1 * kk,
                        x1 + ux * h1 + nx * h1 * kk, y1 + uy * h1 + ny * h1 * kk,
                        x1 + ux * h1, y1 + uy * h1);
                c(x1 + ux * h1 - nx * h1 * kk, y1 + uy * h1 - ny * h1 * kk,
                        x1 - nx * h1 + ux * h1 * kk, y1 - ny * h1 + uy * h1 * kk,
                        x1 - nx * h1, y1 - ny * h1);
            } else {
                l(x1 - nx * h1, y1 - ny * h1);
            }
            l(x0 - nx * h0, y0 - ny * h0);
            if (round) {
                c(x0 - nx * h0 - ux * h0 * kk, y0 - ny * h0 - uy * h0 * kk,
                        x0 - ux * h0 - nx * h0 * kk, y0 - uy * h0 - ny * h0 * kk,
                        x0 - ux * h0, y0 - uy * h0);
                c(x0 - ux * h0 + nx * h0 * kk, y0 - uy * h0 + ny * h0 * kk,
                        x0 + nx * h0 - ux * h0 * kk, y0 + ny * h0 - uy * h0 * kk,
                        x0 + nx * h0, y0 + ny * h0);
            }
            z();
        }

        void tube(float x0, float y0, float x1, float y1, float hw, int col, float wm) {
            tubeP(x0, y0, x1, y1, hw, hw, true);
            shape(col, wm);
        }

        /** A five-pointed star. */
        void starP(float cx, float cy, float ro, float ri, float rot) {
            b();
            for (int i = 0; i < 10; i++) {
                double a = Math.toRadians(-90 + rot + i * 36);
                float rr = (i & 1) == 0 ? ro : ri;
                float x = cx + (float) Math.cos(a) * rr;
                float y = cy + (float) Math.sin(a) * rr;
                if (i == 0) {
                    m(x, y);
                } else {
                    l(x, y);
                }
            }
            z();
        }

        /** A four-pointed glint, colour pass only. */
        void glint(float cx, float cy, float rad, int col) {
            if (k.mode != ComicInk.Mode.COLOUR) {
                return;
            }
            float t = rad * 0.16f;
            b();
            m(cx, cy - rad);
            q(cx + t, cy - t, cx + rad, cy);
            q(cx + t, cy + t, cx, cy + rad);
            q(cx - t, cy + t, cx - rad, cy);
            q(cx - t, cy - t, cx, cy - rad);
            z();
            cfill(col);
        }

        /**
         * Soft light, colour pass only: {@code layers * alpha} is the opacity at the centre. Drawn as
         * three times as many fainter discs, so the steps between them do not show as rings.
         */
        void glow(float cx, float cy, float rad, int col, int layers, int alpha) {
            if (k.mode != ComicInk.Mode.COLOUR || alpha <= 0 || layers <= 0) {
                return;
            }
            int n = layers * 3;
            int a = ComicInk.withAlpha(col, Math.max(2, Math.round(alpha / 3f)));
            for (int i = 0; i < n; i++) {
                float t = i / (float) n;
                float rr = rad * (1f - t * t * 0.35f - t * 0.6f);
                ovalP(cx, cy, rr, rr);
                cfill(a);
            }
        }

        /** A soft contact shadow on the ground (colour pass). */
        void shadow(float hw) {
            if (held) {
                return;
            }
            ovalP(0f, 0.004f, hw, Math.max(0.012f, hw * 0.07f));
            cfill(0x2E000000);
        }

        /** The x (prop units) of a cast member's head over this prop's span, or NaN. */
        /**
         * Everyone whose head is over this prop's span and at a height that could be sitting or
         * standing in it: their local x, nearest the middle first. Only filled in for props drawn
         * in front of the cast; behind them there are no heads yet.
         */
        float[] occupants(float half) {
            float[] tmp = new float[k.anchors.size()];
            int n = 0;
            for (Map.Entry<String, float[]> e : k.anchors.entrySet()) {
                float[] a = e.getValue();
                if (a == null || a.length < 3 || a[2] <= 0f) {
                    continue;
                }
                float lx = (a[0] - px) / f;
                float ly = (a[1] - py) / f;
                if (mirror) {
                    lx = -lx;
                }
                if (Math.abs(lx) < half && ly > -1.7f && ly < -0.12f) {
                    tmp[n++] = lx;
                }
            }
            float[] out = java.util.Arrays.copyOf(tmp, n);
            java.util.Arrays.sort(out);
            return out;
        }

        float occupant(float half) {
            for (Map.Entry<String, float[]> e : k.anchors.entrySet()) {
                float[] a = e.getValue();
                if (a == null || a.length < 3 || a[2] <= 0f) {
                    continue;
                }
                float lx = (a[0] - px) / f;
                float ly = (a[1] - py) / f;
                if (mirror) {
                    lx = -lx;
                }
                if (Math.abs(lx) < half && ly > -1.7f && ly < -0.12f) {
                    return lx;
                }
            }
            return Float.NaN;
        }

        void translate(float dx, float dy) {
            k.pen.translate(dx * f, dy * f);
        }

        void rotate(float deg, float cx, float cy) {
            k.pen.translate(cx * f, cy * f);
            k.pen.rotate(deg);
            k.pen.translate(-cx * f, -cy * f);
        }
    }

    static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private static int dk(int c, float f) {
        return ComicInk.shade(c, -f);
    }

    private static int hi(int c, float f) {
        return ComicInk.shade(c, f);
    }

    private static int a(int c, int alpha) {
        return ComicInk.withAlpha(c, alpha);
    }

    /* ================================================================ boats */

    /** Foam along a hull at the waterline, a bow wave at x1 and ripples off the stern at x0. */
    private static void waterline(G g, float x0, float x1, float y) {
        int foam = a(g.lit(0xFFF6FBFF), 235);
        // foam in slivers of uneven length and weight, with the odd fleck between them
        float x = x0 + g.r(0f, 0.05f);
        while (x < x1 - 0.05f) {
            float len = g.r(0.06f, 0.36f);
            float e = Math.min(x1 - 0.02f, x + len);
            float yy = y + g.r(-0.003f, 0.006f);
            float th = g.r(0.004f, 0.014f) * Math.min(1f, (e - x) / 0.12f + 0.4f);
            float sag = g.r(-0.002f, 0.008f);
            float ye = yy + g.r(-0.003f, 0.003f);
            float gap = g.r(0.012f, 0.13f);
            boolean fleck = g.k.rand() < 0.55f;
            float fr = g.r(0.003f, 0.007f);
            g.b();
            g.m(x, yy);
            g.q((x + e) / 2f, (yy + ye) / 2f + sag - th, e, ye);
            g.q((x + e) / 2f, (yy + ye) / 2f + sag + th, x, yy);
            g.z();
            g.cfill(foam);
            if (fleck && e + gap < x1 - 0.03f) {
                g.ovalP(e + gap * 0.5f, ye + g.r(-0.004f, 0.006f), fr * 1.6f, fr);
                g.cfill(foam);
            }
            x = e + gap;
        }
        // bow wave: a white curl thrown off the stem
        g.b();
        g.m(x1 - 0.09f, y + 0.004f);
        g.q(x1 - 0.01f, y - 0.04f, x1 + 0.07f, y + 0.006f);
        g.q(x1 + 0.01f, y - 0.008f, x1 - 0.09f, y + 0.004f);
        g.z();
        g.shape(foam, 0.5f);
        // the run of the boat: ripples left behind the stern
        for (int i = 0; i < 3; i++) {
            float yy = y + 0.006f + i * g.r(0.007f, 0.013f);
            float s = x0 - g.r(0.02f, 0.08f);
            float e = s - g.r(0.1f, 0.32f);
            g.b();
            g.m(s, yy);
            g.q((s + e) / 2f, yy + 0.006f, e, yy);
            g.line(0.45f);
            g.cline(0.6f, foam);
        }
    }

    private static void shellHullP(G g) {
        g.b();
        g.m(-0.95f, -0.036f);
        g.c(-0.7f, -0.058f, -0.35f, -0.064f, 0f, -0.064f);
        g.c(0.35f, -0.064f, 0.75f, -0.06f, 0.95f, -0.044f);
        g.c(0.85f, 0f, 0.6f, 0.014f, 0.3f, 0.014f);
        g.l(-0.4f, 0.014f);
        g.c(-0.7f, 0.014f, -0.88f, 0.002f, -0.95f, -0.036f);
        g.z();
    }

    /** A racing shell, bow to the right: waterline on the ground line, gunwale 0.06 above it. */
    private static void shell(G g, int colour) {
        int hull = g.lit(colour != 0 ? colour : 0xFFF4C842);
        int deck = g.lit(0xFFE7B67D);
        int metal = g.lit(0xFFC3CBD4);
        float[] seats = g.occupants(0.8f);
        float occ = seats.length == 0 ? Float.NaN : seats[0];
        g.ovalP(0f, 0.016f, 1.0f, 0.026f);
        g.cfill(0x38102840);
        shellHullP(g);
        g.fill(hull);
        g.b();
        g.m(-0.93f, -0.026f);
        g.c(-0.5f, -0.026f, 0.5f, -0.028f, 0.93f, -0.036f);
        g.c(0.83f, 0f, 0.6f, 0.014f, 0.3f, 0.014f);
        g.l(-0.4f, 0.014f);
        g.c(-0.7f, 0.014f, -0.88f, 0.002f, -0.93f, -0.026f);
        g.z();
        g.cfill(dk(hull, 0.3f));
        g.b();
        g.m(-0.78f, -0.05f);
        g.c(-0.35f, -0.058f, 0.35f, -0.058f, 0.8f, -0.051f);
        g.cline(0.8f, a(WHITE, 170));
        shellHullP(g);
        g.line(1f);
        // the open cockpit: shown only when nobody sits in it
        if (Float.isNaN(occ)) {
            g.b();
            g.m(-0.4f, -0.063f);
            g.c(-0.2f, -0.082f, 0.15f, -0.082f, 0.34f, -0.062f);
            g.c(0.15f, -0.066f, -0.2f, -0.066f, -0.4f, -0.063f);
            g.z();
            g.shape(g.lit(0xFF3B3530), 0.6f);
            g.rrect(-0.08f, -0.08f, 0.02f, -0.068f, 0.005f, g.lit(0xFF8A939E), 0.5f);
        }
        // bow and stern decks, the washbox, the bow ball
        g.b();
        g.m(0.34f, -0.062f);
        g.c(0.52f, -0.083f, 0.8f, -0.07f, 0.95f, -0.044f);
        g.c(0.75f, -0.059f, 0.5f, -0.064f, 0.34f, -0.062f);
        g.z();
        g.shape(deck, 0.7f);
        g.b();
        g.m(-0.4f, -0.063f);
        g.c(-0.58f, -0.081f, -0.82f, -0.064f, -0.95f, -0.036f);
        g.c(-0.8f, -0.055f, -0.58f, -0.063f, -0.4f, -0.063f);
        g.z();
        g.shape(deck, 0.7f);
        g.poly(hi(hull, 0.35f), 0.6f, 0.32f, -0.063f, 0.345f, -0.104f, 0.37f, -0.098f, 0.42f, -0.07f);
        g.circle(0.955f, -0.046f, 0.014f, g.lit(WHITE), 0.6f);
        // the near rigger at each seat: two struts out to the swivel the oar turns in
        float sy = -0.15f;
        float[] riggers = seats.length == 0 ? new float[]{-0.04f} : seats;
        for (float rx : riggers) {
            g.tube(rx - 0.14f, -0.062f, rx - 0.012f, sy + 0.014f, 0.0065f, metal, 0.55f);
            g.tube(rx + 0.11f, -0.062f, rx + 0.004f, sy + 0.014f, 0.0065f, metal, 0.55f);
            g.tube(rx - 0.03f, -0.062f, rx - 0.004f, sy + 0.012f, 0.005f, metal, 0.5f);
            g.rrect(rx - 0.02f, sy - 0.012f, rx + 0.016f, sy + 0.018f, 0.005f, g.lit(0xFF2E3238), 0.6f);
        }
        waterline(g, -0.95f, 0.95f, 0.004f);
    }

    private static void rowboatHullP(G g) {
        g.b();
        g.m(-0.6f, -0.26f);
        g.c(-0.35f, -0.2f, 0.25f, -0.17f, 0.64f, -0.35f);
        g.c(0.6f, -0.2f, 0.55f, -0.06f, 0.42f, 0.015f);
        g.l(-0.46f, 0.015f);
        g.c(-0.51f, 0.01f, -0.55f, -0.02f, -0.56f, -0.05f);
        g.z();
    }

    private static void rowboatInside(G g, int inside, int rail) {
        g.b();
        g.m(-0.6f, -0.26f);
        g.c(-0.35f, -0.2f, 0.25f, -0.17f, 0.64f, -0.35f);
        g.c(0.3f, -0.27f, -0.3f, -0.285f, -0.585f, -0.305f);
        g.z();
        g.shape(inside, 0.8f);
        g.b();
        g.m(0.6f, -0.33f);
        g.c(0.3f, -0.256f, -0.3f, -0.268f, -0.585f, -0.288f);
        g.line(0.4f);
        g.cline(0.5f, dk(inside, 0.25f));
        // a thwart toward the bow and the stern sheets
        g.poly(hi(inside, 0.15f), 0.6f, 0.27f, -0.24f, 0.35f, -0.25f, 0.38f, -0.3f, 0.31f, -0.296f);
        g.poly(hi(inside, 0.15f), 0.6f, -0.52f, -0.24f, -0.42f, -0.228f, -0.41f, -0.28f, -0.5f, -0.29f);
        g.b();
        g.m(0.64f, -0.35f);
        g.c(0.3f, -0.27f, -0.3f, -0.285f, -0.585f, -0.305f);
        g.line(1.8f);
        g.cline(0.9f, rail);
    }

    /** A small wooden dinghy, bow to the right, floating on the ground line. */
    private static void rowboat(G g, int colour) {
        int paint = g.lit(colour != 0 ? colour : 0xFF2F86B5);
        int white = g.lit(0xFFF1EBDD);
        int rail = g.lit(0xFF9B5E33);
        int inside = g.lit(0xFFC48A52);
        int metal = g.lit(0xFF8C939C);
        float[] seats = g.occupants(0.6f);
        float occ = seats.length == 0 ? Float.NaN : seats[0];
        g.ovalP(0.02f, 0.018f, 0.72f, 0.034f);
        g.cfill(0x38102840);
        // the inside shows between the gunwales, except behind whoever sits in the boat
        if (seats.length == 0) {
            rowboatInside(g, inside, rail);
        } else {
            float gap = 0.17f;
            float big = 10f * g.f;
            float from = -big;
            for (int i = 0; i <= seats.length; i++) {
                float to = i < seats.length ? (seats[i] - gap) * g.f : big;
                if (to > from) {
                    g.k.pen.save();
                    g.k.pen.clipRect(from, -big, to, big);
                    rowboatInside(g, inside, rail);
                    g.k.pen.restore();
                }
                if (i < seats.length) {
                    from = Math.max(from, (seats[i] + gap) * g.f);
                }
            }
        }
        rowboatHullP(g);
        g.fill(paint);
        // white top strake, a dark band at the water
        g.b();
        g.m(-0.6f, -0.26f);
        g.c(-0.35f, -0.2f, 0.25f, -0.17f, 0.64f, -0.35f);
        g.l(0.625f, -0.297f);
        g.c(0.25f, -0.125f, -0.35f, -0.152f, -0.595f, -0.21f);
        g.z();
        g.fill(white);
        g.polyP(-0.56f, -0.06f, 0.47f, -0.06f, 0.44f, 0f, 0.42f, 0.015f, -0.46f, 0.015f, -0.53f, -0.01f);
        g.cfill(dk(paint, 0.3f));
        // clinker plank lines, not evenly spaced
        float d1 = g.r(-0.012f, 0.012f);
        float d2 = g.r(-0.012f, 0.012f);
        g.b();
        g.m(-0.583f, -0.17f + d1);
        g.c(-0.3f, -0.1f + d1, 0.25f, -0.09f + d1, 0.585f, -0.18f + d1);
        g.line(0.55f);
        g.b();
        g.m(-0.57f, -0.1f + d2);
        g.c(-0.3f, -0.04f + d2, 0.2f, -0.035f + d2, 0.543f, -0.103f + d2);
        g.line(0.55f);
        // highlight under the rail
        g.b();
        g.m(-0.5f, -0.228f);
        g.c(-0.2f, -0.19f, 0.25f, -0.18f, 0.55f, -0.3f);
        g.cline(0.7f, a(WHITE, 200));
        rowboatHullP(g);
        g.line(1f);
        // gunwale rail, rowlock, bow ring and its painter rope
        g.b();
        g.m(-0.6f, -0.26f);
        g.c(-0.35f, -0.2f, 0.25f, -0.17f, 0.64f, -0.35f);
        g.line(2.4f);
        g.cline(1.2f, rail);
        for (float rx : seats.length == 0 ? new float[]{-0.05f} : seats) {
            g.b();
            g.m(rx - 0.024f, -0.255f);
            g.q(rx, -0.19f, rx + 0.024f, -0.255f);
            g.line(1.5f);
            g.cline(0.7f, metal);
            g.rect(rx - 0.012f, -0.225f, rx + 0.012f, -0.205f, metal, 0.5f);
        }
        g.ringP(0.585f, -0.29f, 0.016f, 0.008f);
        g.shape(metal, 0.5f);
        g.b();
        g.m(0.585f, -0.276f);
        g.c(0.7f, -0.2f, 0.7f, -0.06f, 0.64f, 0.004f);
        g.line(1.1f);
        g.cline(0.55f, g.lit(0xFFD8C08A));
        waterline(g, -0.5f, 0.42f, 0.012f);
    }

    /** A coastal steamer, bow to the right, about 3.4 long and 2.5 tall to the masthead. */
    private static void ship(G g, int colour) {
        int hull = g.lit(colour != 0 ? colour : 0xFF2B3E5E);
        int boot = g.lit(0xFFC0392B);
        int white = g.lit(0xFFF2EEE4);
        int whiteDk = g.lit(0xFFC9C2B4);
        int funnel = g.lit(0xFFF0B132);
        int black = g.lit(0xFF1E1F24);
        boolean lights = g.dark();
        int window = lights ? 0xFFFFD877 : g.lit(0xFF26344F);
        int port = lights ? 0xFFFFE08A : g.lit(0xFF34496B);
        int orange = g.lit(0xFFF07F2A);
        g.ovalP(0f, 0.03f, 1.8f, 0.05f);
        g.cfill(0x40102840);
        // mast and its stay, behind everything
        g.tube(0.26f, -1.35f, 0.22f, -2.48f, 0.016f, g.lit(0xFFE6E1D6), 0.7f);
        g.seg(0.15f, -2.12f, 0.33f, -2.14f, 1.4f);
        g.b();
        g.m(0.225f, -2.4f);
        g.l(1.76f, -0.86f);
        g.line(0.5f);
        g.poly(g.lit(g.k.accent), 0.6f, 0.21f, -2.47f, 0.46f, -2.41f, 0.21f, -2.36f);
        // funnel
        g.poly(funnel, 1f, -0.86f, -1.0f, -0.4f, -1.0f, -0.5f, -1.96f, -0.99f, -1.96f);
        g.polyP(-0.52f, -1.0f, -0.4f, -1.0f, -0.5f, -1.96f, -0.6f, -1.96f);
        g.cfill(dk(funnel, 0.25f));
        g.poly(black, 1f, -0.505f, -1.96f, -0.99f, -1.96f, -0.975f, -1.82f, -0.515f, -1.82f);
        g.poly(white, 0.6f, -0.92f, -1.57f, -0.47f, -1.57f, -0.465f, -1.51f, -0.915f, -1.51f);
        // superstructure: the long deckhouse, then the bridge
        g.rect(-1.08f, -1.0f, 0.95f, -0.6f, white);
        g.rectP(-1.08f, -0.72f, 0.95f, -0.6f);
        g.cfill(whiteDk);
        for (int i = 0; i < 12; i++) {
            float wx = -0.98f + i * 0.158f;
            g.rect(wx, -0.9f, wx + 0.085f, -0.8f, window, 0.55f);
        }
        g.seg(-1.08f, -1.07f, 0.95f, -1.07f, 0.6f);
        for (int i = 0; i < 15; i++) {
            float sx = -1.06f + i * 0.143f;
            g.seg(sx, -1.07f, sx, -1.0f, 0.45f);
        }
        g.rect(-0.25f, -1.36f, 0.7f, -1.0f, white);
        g.rect(-0.25f, -1.4f, 0.86f, -1.34f, white, 0.8f);
        g.rect(-0.18f, -1.29f, 0.64f, -1.17f, window, 0.7f);
        for (int i = 1; i < 6; i++) {
            float mx = -0.18f + i * 0.137f;
            g.seg(mx, -1.29f, mx, -1.17f, 0.5f);
        }
        g.rectP(0.5f, -1.34f, 0.7f, -1.0f);
        g.cfill(whiteDk);
        // lifeboats hanging from their davits, and a life ring
        for (int i = 0; i < 2; i++) {
            float lx = i == 0 ? -0.78f : -0.04f;
            g.b();
            g.m(lx - 0.07f, -1.0f);
            g.q(lx - 0.07f, -1.13f, lx + 0.02f, -1.12f);
            g.line(1.4f);
            g.b();
            g.m(lx + 0.3f, -1.0f);
            g.q(lx + 0.3f, -1.13f, lx + 0.21f, -1.12f);
            g.line(1.4f);
            g.b();
            g.m(lx - 0.02f, -1.04f);
            g.l(lx + 0.25f, -1.04f);
            g.q(lx + 0.24f, -0.95f, lx + 0.12f, -0.95f);
            g.q(lx, -0.95f, lx - 0.02f, -1.04f);
            g.z();
            g.shape(orange, 0.8f);
            g.seg(lx + 0.02f, -1.04f, lx + 0.02f, -1.12f, 0.4f);
            g.seg(lx + 0.2f, -1.04f, lx + 0.2f, -1.12f, 0.4f);
        }
        g.ringP(0.82f, -0.78f, 0.06f, 0.034f);
        g.shape(g.lit(0xFFF4F1EA), 0.7f);
        g.bandP(0.82f, -0.78f, 0.06f, 0.034f, 200f, 250f);
        g.fill(boot);
        g.bandP(0.82f, -0.78f, 0.06f, 0.034f, 20f, 70f);
        g.fill(boot);
        // hull
        g.b();
        g.m(-1.62f, -0.62f);
        g.c(-0.6f, -0.6f, 0.8f, -0.62f, 1.78f, -0.86f);
        g.c(1.7f, -0.5f, 1.6f, -0.1f, 1.42f, 0.02f);
        g.l(-1.45f, 0.02f);
        g.c(-1.6f, 0f, -1.7f, -0.3f, -1.62f, -0.62f);
        g.z();
        g.fill(hull);
        g.polyP(-1.6f, -0.1f, 1.55f, -0.1f, 1.42f, 0.02f, -1.45f, 0.02f, -1.56f, -0.03f);
        g.fill(boot);
        g.b();
        g.m(-1.6f, -0.56f);
        g.c(-0.6f, -0.545f, 0.8f, -0.565f, 1.74f, -0.8f);
        g.l(1.76f, -0.84f);
        g.c(0.8f, -0.605f, -0.6f, -0.585f, -1.62f, -0.6f);
        g.z();
        g.fill(white);
        g.polyP(-1.6f, -0.28f, 1.62f, -0.28f, 1.57f, -0.1f, -1.6f, -0.1f);
        g.cfill(dk(hull, 0.35f));
        g.b();
        g.m(-1.62f, -0.62f);
        g.c(-0.6f, -0.6f, 0.8f, -0.62f, 1.78f, -0.86f);
        g.c(1.7f, -0.5f, 1.6f, -0.1f, 1.42f, 0.02f);
        g.l(-1.45f, 0.02f);
        g.c(-1.6f, 0f, -1.7f, -0.3f, -1.62f, -0.62f);
        g.z();
        g.line(1.1f);
        g.seg(-1.6f, -0.1f, 1.56f, -0.1f, 0.6f);
        // portholes in groups, the anchor at the bow
        float px = -1.25f;
        for (int grp = 0; grp < 6; grp++) {
            int n = 2 + g.k.randInt(3);
            for (int i = 0; i < n && px < 1.15f; i++) {
                g.circle(px, -0.38f, 0.032f, port, 0.7f);
                px += 0.1f;
            }
            px += g.r(0.08f, 0.2f);
        }
        g.circle(1.5f, -0.64f, 0.03f, black, 0.6f);
        g.seg(1.5f, -0.6f, 1.5f, -0.44f, 1.3f);
        g.b();
        g.m(1.44f, -0.49f);
        g.q(1.5f, -0.4f, 1.56f, -0.49f);
        g.line(1.3f);
        g.seg(1.46f, -0.56f, 1.54f, -0.56f, 1.1f);
        if (lights) {
            g.glow(0.2f, -1.23f, 0.5f, 0xFFFFD877, 5, g.lightAlpha(0, 14, 22));
        }
        waterline(g, -1.5f, 1.45f, 0.012f);
    }

    /* ================================================================ on land */

    private static void carBodyP(G g) {
        g.b();
        g.m(-1.04f, -0.2f);
        g.c(-1.07f, -0.32f, -1.06f, -0.46f, -0.98f, -0.53f);
        g.c(-0.92f, -0.56f, -0.8f, -0.57f, -0.7f, -0.57f);
        g.c(-0.6f, -0.6f, -0.52f, -0.84f, -0.42f, -0.88f);
        g.c(-0.2f, -0.92f, 0.1f, -0.92f, 0.22f, -0.88f);
        g.c(0.32f, -0.84f, 0.42f, -0.66f, 0.52f, -0.6f);
        g.c(0.7f, -0.58f, 0.9f, -0.57f, 0.98f, -0.52f);
        g.c(1.06f, -0.47f, 1.08f, -0.3f, 1.05f, -0.2f);
        g.c(1.04f, -0.15f, 1.0f, -0.13f, 0.95f, -0.13f);
        g.l(-0.98f, -0.13f);
        g.c(-1.02f, -0.13f, -1.04f, -0.16f, -1.04f, -0.2f);
        g.z();
    }

    /** A chunky little hatchback, nose to the right, 2.1 long and 0.9 tall. */
    private static void car(G g, int colour) {
        int body = g.lit(colour != 0 ? colour : 0xFFE24A3B);
        int glass = g.dark() ? g.lit(0xFF5E7FA0) : g.lit(0xFF9FD3EE);
        int tyre = g.lit(0xFF24262C);
        int hub = g.lit(0xFFC9CED6);
        int chrome = g.lit(0xFFDDE3EA);
        g.shadow(1.05f);
        if (g.dark()) {
            g.polyP(1.0f, -0.47f, 2.6f, -0.62f, 2.6f, -0.05f, 1.0f, -0.38f);
            g.cfill(a(0xFFFFF3B0, g.lightAlpha(0, 40, 60)));
        }
        carBodyP(g);
        g.fill(body);
        g.polyP(-1.05f, -0.33f, 1.06f, -0.33f, 1.05f, -0.2f, 0.95f, -0.13f, -0.98f, -0.13f, -1.04f, -0.2f);
        g.cfill(dk(body, 0.25f));
        g.b();
        g.m(-0.95f, -0.5f);
        g.c(-0.5f, -0.54f, 0.5f, -0.54f, 0.95f, -0.49f);
        g.cline(1.4f, hi(body, 0.4f));
        g.b();
        g.m(-0.36f, -0.86f);
        g.c(-0.15f, -0.895f, 0.08f, -0.895f, 0.2f, -0.86f);
        g.cline(1.2f, hi(body, 0.45f));
        carBodyP(g);
        g.line(1f);
        // windows with a glare stripe
        g.poly(glass, 0.8f, -0.03f, -0.83f, 0.19f, -0.83f, 0.41f, -0.61f, -0.03f, -0.61f);
        g.poly(glass, 0.8f, -0.13f, -0.83f, -0.39f, -0.83f, -0.57f, -0.61f, -0.13f, -0.61f);
        g.polyP(0.06f, -0.83f, 0.13f, -0.83f, 0.0f, -0.61f, -0.03f, -0.61f, -0.03f, -0.72f);
        g.cfill(a(WHITE, 150));
        g.polyP(-0.25f, -0.83f, -0.2f, -0.83f, -0.33f, -0.61f, -0.38f, -0.61f);
        g.cfill(a(WHITE, 130));
        // doors, handle, the line along the flank
        g.seg(-0.08f, -0.6f, -0.08f, -0.16f, 0.6f);
        g.b();
        g.m(0.47f, -0.6f);
        g.q(0.52f, -0.4f, 0.47f, -0.16f);
        g.line(0.6f);
        g.seg(-0.98f, -0.34f, 1.04f, -0.34f, 0.45f);
        g.rrect(0.28f, -0.52f, 0.38f, -0.49f, 0.012f, chrome, 0.5f);
        g.rrect(-0.37f, -0.52f, -0.27f, -0.49f, 0.012f, chrome, 0.5f);
        g.poly(body, 0.6f, 0.44f, -0.62f, 0.52f, -0.62f, 0.53f, -0.68f, 0.46f, -0.69f);
        // lights and bumpers
        g.oval(0.99f, -0.44f, 0.04f, 0.05f, 0xFFFFF3B0, 0.7f);
        g.rect(-1.065f, -0.48f, -1.0f, -0.38f, g.lit(0xFFFF6B4A), 0.7f);
        g.rrect(0.86f, -0.23f, 1.1f, -0.14f, 0.03f, chrome, 0.8f);
        g.rrect(-1.1f, -0.23f, -0.88f, -0.14f, 0.03f, chrome, 0.8f);
        // wheels in dark wells
        float[] wx = {-0.64f, 0.62f};
        for (float cx : wx) {
            g.k.pen.save();
            g.k.pen.clipRect(-10f * g.f, -10f * g.f, 10f * g.f, -0.13f * g.f);
            g.oval(cx, -0.17f, 0.215f, 0.215f, g.lit(0xFF1A1B20), 0.8f);
            g.k.pen.restore();
            g.circle(cx, -0.17f, 0.17f, tyre, 1f);
            g.b();
            g.arc(cx, -0.17f, 0.15f, 0.15f, 200f, 290f, true);
            g.cline(0.8f, g.lit(0xFF5A5E68));
            g.circle(cx, -0.17f, 0.09f, hub, 0.8f);
            g.circle(cx, -0.17f, 0.032f, dk(hub, 0.3f), 0.6f);
            for (int i = 0; i < 5; i++) {
                double an = Math.toRadians(i * 72 - 90);
                g.cseg(cx + (float) Math.cos(an) * 0.04f, -0.17f + (float) Math.sin(an) * 0.04f,
                        cx + (float) Math.cos(an) * 0.075f, -0.17f + (float) Math.sin(an) * 0.075f,
                        0.7f, dk(hub, 0.3f));
            }
        }
        if (g.dark()) {
            g.glow(0.99f, -0.44f, 0.16f, 0xFFFFF3B0, 4, g.lightAlpha(0, 40, 60));
        }
    }

    /** A city bike, front wheel to the right. */
    private static void bike(G g, int colour) {
        int frame = g.lit(colour != 0 ? colour : 0xFF2DB39E);
        int metal = g.lit(0xFFC9CED6);
        int dark = g.lit(0xFF2A2C33);
        int saddle = g.lit(0xFF5B3A26);
        float wr = 0.2f;
        float rx = -0.37f;
        float fx = 0.37f;
        float wy = -0.2f;
        g.shadow(0.62f);
        for (int w = 0; w < 2; w++) {
            float cx = w == 0 ? rx : fx;
            g.ovalP(cx, wy, wr, wr);
            g.line(3.4f);
            g.ovalP(cx, wy, wr * 0.86f, wr * 0.86f);
            g.cline(0.9f, metal);
            g.b();
            for (int i = 0; i < 12; i++) {
                double an = Math.toRadians(i * 30 + w * 11);
                g.m(cx, wy);
                g.l(cx + (float) Math.cos(an) * wr * 0.84f, wy + (float) Math.sin(an) * wr * 0.84f);
            }
            g.line(0.25f);
            g.circle(cx, wy, 0.022f, metal, 0.6f);
        }
        float bbx = 0.0f;
        float bby = -0.19f;
        float sx = -0.09f;
        float sy = -0.53f;
        float hx = 0.27f;
        float hy = -0.55f;
        float hbx = 0.3f;
        float hby = -0.44f;
        float tw = 0.018f;
        // chain and ring
        g.b();
        g.m(bbx, bby - 0.05f);
        g.l(rx, wy - 0.025f);
        g.m(bbx, bby + 0.05f);
        g.l(rx, wy + 0.025f);
        g.line(0.6f);
        g.circle(bbx, bby, 0.055f, metal, 0.7f);
        // rear triangle, then the main tubes
        g.tube(bbx, bby, rx, wy, tw * 0.8f, frame, 0.6f);
        g.tube(sx, sy, rx, wy, tw * 0.8f, frame, 0.6f);
        g.tube(bbx, bby, sx, sy, tw, frame, 0.6f);
        g.tube(sx, sy, hx, hy, tw, frame, 0.6f);
        g.tube(bbx, bby, hbx, hby, tw * 1.1f, frame, 0.6f);
        g.b();
        g.m(hbx, hby);
        g.q(hbx + 0.06f, wy - 0.08f, fx, wy);
        g.line(2.6f);
        g.cline(1.4f, frame);
        g.tube(hx, hy, hbx, hby, tw * 1.25f, frame, 0.6f);
        // seat post, saddle, stem and bars
        g.tube(sx, sy, sx - 0.02f, sy - 0.07f, 0.01f, metal, 0.5f);
        g.b();
        g.m(sx - 0.1f, sy - 0.08f);
        g.q(sx - 0.03f, sy - 0.12f, sx + 0.06f, sy - 0.085f);
        g.q(sx - 0.02f, sy - 0.05f, sx - 0.1f, sy - 0.08f);
        g.z();
        g.shape(saddle, 0.7f);
        g.tube(hx, hy, hx - 0.01f, hy - 0.08f, 0.011f, metal, 0.5f);
        g.b();
        g.m(hx - 0.01f, hy - 0.08f);
        g.q(hx - 0.06f, hy - 0.1f, hx - 0.11f, hy - 0.08f);
        g.line(2.4f);
        g.cline(1.2f, metal);
        g.tube(hx - 0.11f, hy - 0.08f, hx - 0.15f, hy - 0.075f, 0.014f, dark, 0.5f);
        // crank and pedal
        g.tube(bbx, bby, bbx + 0.06f, bby + 0.075f, 0.009f, metal, 0.5f);
        g.rrect(bbx + 0.03f, bby + 0.07f, bbx + 0.1f, bby + 0.09f, 0.006f, dark, 0.5f);
        g.cseg(sx + 0.02f, sy + 0.03f, hx - 0.05f, hy + 0.02f, 0.7f, hi(frame, 0.45f));
    }

    /** A broadleaf tree about 1.6 tall: a lumpy crown in three tones over a flared trunk. */
    private static void tree(G g, int colour) {
        int leaf = g.lit(colour != 0 ? colour : 0xFF4FA54A);
        int leafDk = dk(leaf, 0.34f);
        int leafHi = hi(leaf, 0.3f);
        int bark = g.lit(0xFF7A4E2D);
        g.shadow(0.62f);
        // trunk with root flare and two limbs into the crown
        g.tube(-0.01f, -0.5f, -0.26f, -0.86f, 0.04f, bark, 0.8f);
        g.tube(0.01f, -0.5f, 0.24f, -0.9f, 0.036f, bark, 0.8f);
        g.b();
        g.m(-0.2f, 0.005f);
        g.c(-0.11f, -0.03f, -0.085f, -0.1f, -0.08f, -0.25f);
        g.l(-0.065f, -0.72f);
        g.l(0.065f, -0.72f);
        g.l(0.078f, -0.25f);
        g.c(0.085f, -0.1f, 0.11f, -0.03f, 0.21f, 0.005f);
        g.q(0.08f, 0.0f, 0.04f, 0.014f);
        g.q(0f, 0.0f, -0.05f, 0.014f);
        g.q(-0.1f, 0.0f, -0.2f, 0.005f);
        g.z();
        g.fill(bark);
        g.polyP(0.018f, -0.72f, 0.065f, -0.72f, 0.078f, -0.25f, 0.095f, -0.05f, 0.2f, 0.0f, 0.04f, 0.01f, 0.03f, -0.25f);
        g.cfill(dk(bark, 0.3f));
        g.b();
        g.m(-0.2f, 0.005f);
        g.c(-0.11f, -0.03f, -0.085f, -0.1f, -0.08f, -0.25f);
        g.l(-0.065f, -0.72f);
        g.m(0.065f, -0.72f);
        g.l(0.078f, -0.25f);
        g.c(0.085f, -0.1f, 0.11f, -0.03f, 0.21f, 0.005f);
        g.line(1f);
        for (int i = 0; i < 3; i++) {
            float bx = g.r(-0.045f, 0.045f);
            float by = g.r(-0.55f, -0.15f);
            float bl = g.r(0.05f, 0.12f);
            g.b();
            g.m(bx, by);
            g.q(bx + 0.012f, by - bl / 2f, bx - 0.004f, by - bl);
            g.line(0.45f);
        }
        // crown: lobes around an oval, outlined as one shape
        int n = 7 + g.k.randInt(3);
        float[] cx = new float[n + 2];
        float[] cy = new float[n + 2];
        float[] cr = new float[n + 2];
        for (int i = 0; i < n; i++) {
            double an = (i + g.r(-0.3f, 0.3f)) / n * Math.PI * 2;
            float j = g.r(0.72f, 1.0f);
            cx[i] = (float) Math.cos(an) * 0.47f * j;
            cy[i] = -1.06f + (float) Math.sin(an) * 0.28f * j;
            cr[i] = g.r(0.17f, 0.27f);
        }
        cx[n] = g.r(-0.06f, 0.06f);
        cy[n] = -1.1f;
        cr[n] = 0.34f;
        cx[n + 1] = g.r(-0.14f, 0.12f);
        cy[n + 1] = -1.34f;
        cr[n + 1] = g.r(0.2f, 0.25f);
        int all = n + 2;
        for (int i = 0; i < all; i++) {
            g.ovalP(cx[i], cy[i], cr[i], cr[i]);
            g.line(2.2f);
        }
        for (int i = 0; i < all; i++) {
            g.ovalP(cx[i], cy[i], cr[i], cr[i]);
            g.fill(leafDk);
        }
        for (int i = 0; i < all; i++) {
            g.ovalP(cx[i] - 0.17f * cr[i], cy[i] - 0.21f * cr[i], cr[i] * 0.79f, cr[i] * 0.79f);
            g.cfill(leaf);
        }
        for (int i = 0; i < all; i++) {
            float t = g.r(0.28f, 0.4f);
            if (cy[i] < -1.02f) {
                g.ovalP(cx[i] - 0.36f * cr[i], cy[i] - 0.42f * cr[i], cr[i] * t, cr[i] * t * 0.85f);
                g.cfill(leafHi);
            }
        }
        // clump edges inside the crown, and a few leaf ticks
        for (int i = 0; i < all; i++) {
            boolean show = g.r(0f, 1f) < 0.6f;
            float a0 = g.r(15f, 40f);
            if (show && cy[i] < -1.0f) {
                g.b();
                g.arc(cx[i], cy[i], cr[i] * 0.97f, cr[i] * 0.97f, a0, a0 + 70f, true);
                g.line(0.6f);
            }
        }
        for (int i = 0; i < 7; i++) {
            int lob = g.k.randInt(all);
            double an = g.r(0f, 6.28f);
            float rr = cr[lob] * g.r(0.2f, 0.7f);
            float tx = cx[lob] + (float) Math.cos(an) * rr;
            float ty = cy[lob] + (float) Math.sin(an) * rr;
            g.b();
            g.m(tx - 0.018f, ty - 0.012f);
            g.l(tx, ty);
            g.l(tx + 0.016f, ty - 0.016f);
            g.line(0.45f);
        }
    }

    /** A rounded boulder with a lit top plane, a shaded flank, a crack and a pebble or two. */
    private static void rock(G g, int colour) {
        int stone = g.lit(colour != 0 ? colour : 0xFF8F8C88);
        int top = hi(stone, 0.25f);
        int side = dk(stone, 0.28f);
        int n = 9;
        float[] xs = new float[n];
        float[] ys = new float[n];
        for (int i = 0; i < n; i++) {
            double an = Math.PI + Math.PI * i / (n - 1);
            float j = g.r(0.86f, 1.1f);
            xs[i] = (float) Math.cos(an) * 0.43f * j;
            ys[i] = Math.min(0.008f, (float) Math.sin(an) * 0.4f * j);
        }
        xs[0] = -0.44f;
        ys[0] = 0.008f;
        xs[n - 1] = 0.45f;
        ys[n - 1] = 0.008f;
        g.shadow(0.48f);
        rockP(g, xs, ys, 1f, 0f);
        g.fill(stone);
        g.polyP(xs[2] * 0.8f, ys[2] * 0.85f, xs[3] * 0.85f, ys[3] * 0.9f, xs[4] * 0.85f, ys[4] * 0.92f,
                xs[5] * 0.6f, ys[5] * 0.85f, 0.02f, -0.22f, -0.15f, -0.18f);
        g.cfill(top);
        g.polyP(xs[5] * 0.85f, ys[5] * 0.9f, xs[6] * 0.95f, ys[6] * 0.95f, xs[7], ys[7], 0.44f, 0.008f,
                0.08f, 0.008f, 0.14f, -0.12f);
        g.cfill(side);
        rockP(g, xs, ys, 1f, 0f);
        g.line(1f);
        float kx = g.r(-0.05f, 0.12f);
        g.b();
        g.m(kx, -0.36f);
        g.l(kx + g.r(-0.04f, 0.04f), -0.27f);
        g.l(kx + g.r(0.0f, 0.06f), -0.2f);
        g.l(kx + g.r(-0.03f, 0.03f), -0.12f);
        g.line(0.6f);
        g.b();
        g.m(-0.25f, -0.1f);
        g.q(-0.2f, -0.06f, -0.12f, -0.07f);
        g.line(0.45f);
        g.oval(-0.5f, -0.025f, 0.06f, 0.035f, stone, 0.8f);
        g.oval(0.53f, -0.02f, 0.045f, 0.028f, side, 0.8f);
    }

    private static void rockP(G g, float[] xs, float[] ys, float s, float dy) {
        int n = xs.length;
        g.b();
        g.m(xs[0] * s, ys[0] * s + dy);
        for (int i = 1; i < n - 1; i++) {
            float mx = (xs[i] + xs[i + 1]) / 2f;
            float my = (ys[i] + ys[i + 1]) / 2f;
            g.q(xs[i] * s, ys[i] * s + dy, mx * s, my * s + dy);
        }
        g.l(xs[n - 1] * s, ys[n - 1] * s + dy);
        g.z();
    }

    /** A wooden crate in three-quarter view: framed front, braced, nailed. */
    private static void crate(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFFC98F52);
        int frame = dk(wood, 0.16f);
        float x0 = -0.17f;
        float x1 = 0.13f;
        float y0 = -0.3f;
        float d = 0.075f;
        float rise = 0.035f;
        float fw = 0.034f;
        g.shadow(0.24f);
        g.poly(dk(wood, 0.3f), 1f, x1, 0f, x1 + d, -rise, x1 + d, y0 - rise, x1, y0);
        g.poly(hi(wood, 0.22f), 1f, x0, y0, x1, y0, x1 + d, y0 - rise, x0 + d, y0 - rise);
        g.seg(x0 + 0.03f, y0 - 0.012f, x1 + 0.03f, y0 - 0.012f, 0.4f);
        g.seg(x0 + 0.055f, y0 - 0.024f, x1 + 0.055f, y0 - 0.024f, 0.4f);
        g.seg(x1 + 0.02f, -0.01f, x1 + 0.02f, y0 - 0.008f, 0.4f);
        g.rect(x0, y0, x1, 0f, wood);
        float yA = y0 + fw + g.r(0.06f, 0.09f);
        float yB = yA + g.r(0.06f, 0.1f);
        g.seg(x0 + fw, yA, x1 - fw, yA, 0.45f);
        g.seg(x0 + fw, yB, x1 - fw, yB, 0.45f);
        for (int i = 0; i < 3; i++) {
            float gy = g.r(y0 + 0.05f, -0.05f);
            float gx = g.r(x0 + 0.05f, x1 - 0.12f);
            g.cseg(gx, gy, gx + g.r(0.03f, 0.07f), gy, 0.5f, dk(wood, 0.18f));
        }
        g.tubeP(x0 + fw, -fw, x1 - fw, y0 + fw, fw * 0.5f, fw * 0.5f, false);
        g.shape(frame, 0.8f);
        g.rect(x0, y0, x1, y0 + fw, frame, 0.8f);
        g.rect(x0, -fw, x1, 0f, frame, 0.8f);
        g.rect(x0, y0, x0 + fw, 0f, frame, 0.8f);
        g.rect(x1 - fw, y0, x1, 0f, frame, 0.8f);
        g.cseg(x0 + 0.01f, y0 + 0.01f, x1 - 0.01f, y0 + 0.01f, 0.6f, hi(wood, 0.35f));
        int nail = g.lit(0xFF4A4038);
        float[][] nails = {{x0 + fw / 2, y0 + fw / 2}, {x1 - fw / 2, y0 + fw / 2}, {x0 + fw / 2, -fw / 2},
                {x1 - fw / 2, -fw / 2}};
        for (float[] p : nails) {
            g.ovalP(p[0], p[1], 0.006f, 0.006f);
            g.fill(nail);
        }
    }

    /** A treasure chest: domed lid, gold bands, a lock plate. */
    private static void chest(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFF9A5A2E);
        int gold = g.lit(0xFFE3AE3C);
        int dark = g.lit(0xFF1F1512);
        float l = -0.22f;
        float r = 0.2f;
        float lidY = -0.19f;
        float spring = -0.235f;
        float top = -0.33f;
        float hw = (r - l) / 2f;
        float mid = (l + r) / 2f;
        float dd = 0.07f;
        g.shadow(0.3f);
        // side face and the lid's end
        g.poly(dk(wood, 0.3f), 1f, r, 0f, r + dd, -0.03f, r + dd, lidY - 0.03f, r, lidY);
        g.b();
        g.m(r, lidY);
        g.l(r, spring);
        g.c(r, spring - 0.07f, r + dd, spring - 0.08f, r + dd, spring - 0.03f);
        g.l(r + dd, lidY - 0.03f);
        g.z();
        g.shape(dk(wood, 0.2f), 1f);
        // body
        g.rect(l, lidY, r, 0f, wood);
        g.rectP(l, -0.05f, r, 0f);
        g.cfill(dk(wood, 0.22f));
        g.seg(l, -0.115f + g.r(-0.015f, 0.015f), r, -0.11f, 0.45f);
        g.rect(l, lidY, r, 0f, 0, 1f);
        // lid, a half-cylinder
        g.b();
        g.m(l, lidY);
        g.l(l, spring);
        g.c(l, spring - (spring - top) * 0.5523f * 1.333f, mid - hw * 0.5523f, top, mid, top);
        g.c(mid + hw * 0.5523f, top, r, spring - (spring - top) * 0.5523f * 1.333f, r, spring);
        g.l(r, lidY);
        g.z();
        g.shape(hi(wood, 0.08f), 1f);
        g.b();
        g.m(l + 0.03f, spring - 0.03f);
        g.q(mid, top - 0.005f, r - 0.03f, spring - 0.03f);
        g.cline(1.2f, hi(wood, 0.35f));
        // bands over body and lid
        float[] bands = {-0.165f, 0.105f};
        for (float bx : bands) {
            float bw = 0.035f;
            float t0 = archY(bx, mid, hw, spring, top);
            float t1 = archY(bx + bw, mid, hw, spring, top);
            g.poly(gold, 0.8f, bx, 0f, bx + bw, 0f, bx + bw, t1, bx, t0);
            g.ovalP(bx + bw / 2f, -0.04f, 0.006f, 0.006f);
            g.fill(dark);
            g.ovalP(bx + bw / 2f, -0.15f, 0.006f, 0.006f);
            g.fill(dark);
        }
        g.rect(l - 0.008f, lidY - 0.012f, r + 0.008f, lidY + 0.012f, gold, 0.8f);
        // lock
        g.rrect(mid - 0.035f, -0.235f, mid + 0.035f, -0.125f, 0.012f, gold, 0.8f);
        g.ovalP(mid, -0.19f, 0.011f, 0.011f);
        g.fill(dark);
        g.polyP(mid - 0.008f, -0.185f, mid + 0.008f, -0.185f, mid + 0.012f, -0.15f, mid - 0.012f, -0.15f);
        g.fill(dark);
        g.glint(mid + 0.03f, -0.23f, 0.03f, WHITE);
    }

    /** y of an elliptical arch (centre mid, half-width hw, springing at spring, crown at top) at x. */
    private static float archY(float x, float mid, float hw, float spring, float top) {
        float t = (x - mid) / hw;
        t = Math.min(1f, t * t);
        return spring - (spring - top) * (float) Math.sqrt(1f - t);
    }

    private static void archP(G g, float hw, float spring, float top, float bottom) {
        float rh = spring - top;
        g.b();
        g.m(-hw, bottom);
        g.l(-hw, spring);
        g.c(-hw, spring - rh * 0.5523f, -hw * 0.5523f, top, 0f, top);
        g.c(hw * 0.5523f, top, hw, spring - rh * 0.5523f, hw, spring);
        g.l(hw, bottom);
        g.z();
    }

    /** An arched plank door with iron straps in a stone surround. */
    private static void door(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFF8E5530);
        int stone = g.lit(0xFFB7B0A4);
        int iron = g.lit(0xFF2F3136);
        float hw = 0.27f;
        float spring = -0.9f;
        float top = -1.13f;
        g.shadow(0.4f);
        archP(g, 0.35f, spring, top - 0.08f, 0f);
        g.shape(stone, 1f);
        for (int s = -1; s <= 1; s += 2) {
            float y = -g.r(0.12f, 0.22f);
            while (y > spring + 0.05f) {
                g.seg(s * 0.35f, y, s * 0.27f, y, 0.55f);
                y -= g.r(0.14f, 0.26f);
            }
        }
        for (int i = 0; i < 4; i++) {
            double an = Math.toRadians(-160 + i * 40 + g.r(-8f, 8f));
            float c = (float) Math.cos(an);
            float s = (float) Math.sin(an);
            g.seg(c * 0.27f, spring + s * 0.23f, c * 0.35f, spring + s * 0.31f, 0.55f);
        }
        archP(g, hw, spring, top, 0f);
        g.fill(wood);
        float x = -hw + g.r(0.09f, 0.13f);
        while (x < hw - 0.06f) {
            g.seg(x, -0.005f, x, archY(x, 0f, hw, spring, top) + 0.008f, 0.55f);
            g.cseg(x + 0.012f, -0.04f, x + 0.012f, archY(x, 0f, hw, spring, top) + 0.03f, 0.6f, hi(wood, 0.18f));
            x += g.r(0.1f, 0.15f);
        }
        g.rectP(-hw, top, -hw + 0.035f, 0f);
        g.cfill(a(0xFF000000, 70));
        archP(g, hw, spring, top, 0f);
        g.line(1f);
        // strap hinges with rivets, a ring pull
        float[] straps = {-0.22f, -0.78f};
        for (float sy : straps) {
            g.b();
            g.m(-hw, sy - 0.025f);
            g.l(0.12f, sy - 0.025f);
            g.l(0.17f, sy);
            g.l(0.12f, sy + 0.025f);
            g.l(-hw, sy + 0.025f);
            g.z();
            g.shape(iron, 0.7f);
            for (int i = 0; i < 3; i++) {
                g.ovalP(-0.2f + i * 0.13f, sy, 0.008f, 0.008f);
                g.cfill(g.lit(0xFF8A8D94));
            }
        }
        g.circle(0.17f, -0.56f, 0.025f, iron, 0.6f);
        g.ringP(0.17f, -0.5f, 0.05f, 0.032f);
        g.shape(iron, 0.7f);
        g.rect(-0.39f, -0.02f, 0.39f, 0.02f, dk(stone, 0.1f), 0.8f);
    }

    /** A plain wooden table, seen a little from above. */
    private static void table(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFFB07A45);
        int woodDk = dk(wood, 0.3f);
        g.shadow(0.5f);
        g.tube(-0.35f, -0.36f, -0.35f, -0.05f, 0.02f, woodDk, 0.8f);
        g.tube(0.35f, -0.36f, 0.35f, -0.05f, 0.02f, woodDk, 0.8f);
        g.poly(hi(wood, 0.15f), 1f, -0.47f, -0.44f, 0.47f, -0.44f, 0.42f, -0.5f, -0.42f, -0.5f);
        for (int i = 0; i < 2; i++) {
            float gy = g.r(-0.49f, -0.45f);
            float gx = g.r(-0.35f, 0.1f);
            g.cseg(gx, gy, gx + g.r(0.12f, 0.25f), gy, 0.5f, dk(wood, 0.12f));
        }
        g.rect(-0.42f, -0.41f, 0.42f, -0.35f, woodDk, 0.8f);
        g.rect(-0.47f, -0.44f, 0.47f, -0.405f, wood, 1f);
        g.cseg(-0.46f, -0.435f, 0.46f, -0.435f, 0.6f, hi(wood, 0.4f));
        g.poly(wood, 0.9f, -0.425f, -0.405f, -0.37f, -0.405f, -0.375f, 0f, -0.415f, 0f);
        g.poly(wood, 0.9f, 0.425f, -0.405f, 0.37f, -0.405f, 0.375f, 0f, 0.415f, 0f);
    }

    /** A wooden chair in profile, seat toward the right. */
    private static void chair(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFFC0703A);
        int woodDk = dk(wood, 0.3f);
        g.shadow(0.2f);
        g.tube(0.1f, -0.27f, 0.105f, -0.025f, 0.012f, woodDk, 0.7f);
        g.tube(-0.115f, -0.6f, -0.11f, -0.03f, 0.012f, woodDk, 0.7f);
        g.poly(hi(wood, 0.15f), 1f, -0.16f, -0.27f, 0.16f, -0.27f, 0.13f, -0.305f, -0.13f, -0.305f);
        g.rect(-0.16f, -0.27f, 0.16f, -0.245f, wood, 1f);
        g.tube(0.14f, -0.245f, 0.145f, 0f, 0.014f, wood, 0.8f);
        g.tube(-0.145f, -0.245f, -0.15f, 0f, 0.014f, wood, 0.8f);
        g.tube(-0.15f, -0.27f, -0.17f, -0.63f, 0.015f, wood, 0.8f);
        g.b();
        g.m(-0.18f, -0.63f);
        g.q(-0.15f, -0.67f, -0.1f, -0.64f);
        g.l(-0.1f, -0.6f);
        g.q(-0.14f, -0.62f, -0.165f, -0.58f);
        g.z();
        g.shape(wood, 0.8f);
        g.tube(-0.162f, -0.47f, -0.11f, -0.48f, 0.012f, wood, 0.7f);
        g.cseg(-0.15f, -0.265f, 0.15f, -0.265f, 0.5f, hi(wood, 0.35f));
    }

    /** A desktop monitor with something on screen, a keyboard and a mouse. */
    private static void computer(G g, int colour) {
        int bezel = g.lit(0xFF30343C);
        int screenTop = colour != 0 ? hi(colour, 0.25f) : 0xFF4E8FE8;
        int screenBot = colour != 0 ? colour : 0xFF2A52B0;
        int plastic = g.lit(0xFFD9DDE3);
        g.shadow(0.3f);
        g.glow(0f, -0.29f, 0.36f, 0xFF9FD0FF, 5, g.lightAlpha(0, 16, 26));
        g.tube(0f, -0.16f, 0f, -0.04f, 0.022f, plastic, 0.8f);
        g.oval(0f, -0.03f, 0.1f, 0.022f, plastic, 0.8f);
        g.rrect(-0.2f, -0.44f, 0.2f, -0.15f, 0.016f, bezel, 1f);
        g.rectP(-0.182f, -0.422f, 0.182f, -0.17f);
        g.k.gradient(screenTop, screenBot, -0.422f * g.f, -0.17f * g.f);
        g.rectP(-0.182f, -0.422f, 0.182f, -0.4f);
        g.cfill(a(WHITE, 120));
        int[] tones = {0xFFFFFFFF, 0xFF9CF0C8, 0xFFFFD36B};
        float ly = -0.375f;
        for (int i = 0; i < 6; i++) {
            float ind = (i == 2 || i == 3) ? 0.025f : 0f;
            float len = g.r(0.05f, 0.18f);
            int tone = tones[g.k.randInt(3)];
            g.cseg(-0.16f + ind, ly, -0.16f + ind + len, ly, 0.8f, a(tone, 220));
            ly += g.r(0.028f, 0.04f);
        }
        float bx = 0.07f;
        for (int i = 0; i < 3; i++) {
            float bh = g.r(0.04f, 0.12f);
            g.rectP(bx, -0.19f - bh, bx + 0.025f, -0.19f);
            g.cfill(a(i == 1 ? 0xFFFFD36B : 0xFF9CF0C8, 230));
            bx += 0.034f;
        }
        g.polyP(0.05f, -0.422f, 0.11f, -0.422f, -0.02f, -0.17f, -0.08f, -0.17f);
        g.cfill(a(WHITE, 40));
        g.rect(-0.182f, -0.422f, 0.182f, -0.17f, 0, 0.6f);
        g.poly(plastic, 0.8f, -0.2f, -0.03f, 0.19f, -0.03f, 0.22f, 0.004f, -0.23f, 0.004f);
        g.seg(-0.17f, -0.018f, 0.16f, -0.018f, 0.35f);
        g.seg(-0.19f, -0.006f, 0.19f, -0.006f, 0.35f);
        g.oval(0.3f, -0.016f, 0.035f, 0.02f, plastic, 0.8f);
    }

    /** A smartphone, tipped a little, its screen lit. Big enough to read in a hand. */
    private static void phone(G g, int colour) {
        int body = g.lit(colour != 0 ? colour : 0xFF22262E);
        g.rotate(-9f, 0f, -0.09f);
        g.glow(0f, -0.09f, 0.16f, 0xFF9FD8FF, 4, g.lightAlpha(0, 18, 30));
        g.rrect(-0.055f, -0.18f, 0.055f, 0f, 0.016f, body, 1f);
        g.rrectP(-0.045f, -0.168f, 0.045f, -0.012f, 0.009f);
        g.k.gradient(0xFF8FDBFF, 0xFF4A6FE0, -0.168f * g.f, -0.012f * g.f);
        g.rrect(-0.036f, -0.145f, 0.02f, -0.118f, 0.008f, WHITE, 0.4f);
        g.rrect(-0.02f, -0.106f, 0.036f, -0.082f, 0.008f, 0xFFFFE27A, 0.4f);
        g.rrect(-0.036f, -0.07f, 0.012f, -0.048f, 0.008f, WHITE, 0.4f);
        g.rrectP(-0.045f, -0.168f, 0.045f, -0.012f, 0.009f);
        g.line(0.5f);
        g.ovalP(0f, -0.174f, 0.005f, 0.003f);
        g.fill(g.lit(0xFF0E1014));
        g.polyP(0.01f, -0.168f, 0.03f, -0.168f, -0.02f, -0.012f, -0.04f, -0.012f);
        g.cfill(a(WHITE, 50));
    }

    /** A closed hardback standing up, spine to the left, gold on the cover. */
    private static void book(G g, int colour) {
        int cover = g.lit(colour != 0 ? colour : 0xFFB8323A);
        int gold = g.lit(0xFFE8B84A);
        int pages = g.lit(0xFFF4ECD8);
        g.shadow(0.12f);
        g.poly(pages, 0.8f, -0.075f, -0.25f, 0.09f, -0.25f, 0.105f, -0.265f, -0.06f, -0.265f);
        g.poly(dk(cover, 0.3f), 1f, -0.11f, -0.245f, -0.075f, -0.25f, -0.075f, 0f, -0.11f, -0.006f);
        g.seg(-0.108f, -0.2f, -0.077f, -0.205f, 0.6f);
        g.seg(-0.108f, -0.05f, -0.077f, -0.052f, 0.6f);
        g.rect(-0.075f, -0.25f, 0.095f, 0f, cover, 1f);
        g.rectP(-0.06f, -0.235f, 0.08f, -0.015f);
        g.line(0.45f, gold);
        g.rrect(-0.04f, -0.2f, 0.06f, -0.16f, 0.006f, gold, 0.6f);
        g.starP(0.01f, -0.09f, 0.03f, 0.013f, 0f);
        g.shape(gold, 0.5f);
        g.cseg(-0.065f, -0.24f, -0.065f, -0.01f, 0.7f, hi(cover, 0.3f));
    }

    /** A treasure map unrolled between two rolls: island, mountains, a dashed trail to the X. */
    private static void map(G g, int colour) {
        int paper = g.lit(colour != 0 ? colour : 0xFFEBD49E);
        int roll = dk(paper, 0.14f);
        int sea = g.lit(0xFFA9D3D6);
        int land = g.lit(0xFFC2CF8C);
        int red = g.lit(0xFFD23B2E);
        g.shadow(0.18f);
        g.b();
        g.m(-0.16f, -0.25f);
        g.c(-0.175f, -0.17f, -0.145f, -0.1f, -0.165f, -0.03f);
        g.l(0.165f, -0.03f);
        g.c(0.148f, -0.1f, 0.178f, -0.17f, 0.16f, -0.25f);
        g.z();
        g.shape(paper, 1f);
        g.rectP(-0.14f, -0.24f, 0.14f, -0.04f);
        g.cfill(a(sea, 150));
        // an island, not a circle
        float[] ix = new float[8];
        float[] iy = new float[8];
        for (int i = 0; i < 8; i++) {
            double an = i / 8.0 * Math.PI * 2;
            float j = g.r(0.75f, 1.15f);
            ix[i] = 0.005f + (float) Math.cos(an) * 0.095f * j;
            iy[i] = -0.14f + (float) Math.sin(an) * 0.06f * j;
        }
        g.b();
        g.m((ix[7] + ix[0]) / 2f, (iy[7] + iy[0]) / 2f);
        for (int i = 0; i < 8; i++) {
            int nx = (i + 1) % 8;
            g.q(ix[i], iy[i], (ix[i] + ix[nx]) / 2f, (iy[i] + iy[nx]) / 2f);
        }
        g.z();
        g.shape(land, 0.6f);
        g.b();
        g.m(-0.06f, -0.15f);
        g.l(-0.04f, -0.18f);
        g.l(-0.02f, -0.15f);
        g.m(-0.03f, -0.15f);
        g.l(-0.012f, -0.172f);
        g.l(0.006f, -0.15f);
        g.line(0.5f);
        // dashed trail, uneven dashes
        float[] tx = {-0.13f, -0.08f, -0.03f, 0.02f, 0.05f};
        float[] ty = {-0.06f, -0.09f, -0.11f, -0.12f, -0.145f};
        for (int i = 0; i < tx.length - 1; i++) {
            float t = g.r(0.45f, 0.7f);
            g.b();
            g.m(tx[i], ty[i]);
            g.l(tx[i] + (tx[i + 1] - tx[i]) * t, ty[i] + (ty[i + 1] - ty[i]) * t);
            g.line(0.7f, red);
        }
        g.b();
        g.m(0.04f, -0.165f);
        g.l(0.075f, -0.13f);
        g.m(0.075f, -0.165f);
        g.l(0.04f, -0.13f);
        g.line(1.1f, red);
        g.b();
        g.m(0.115f, -0.235f);
        g.l(0.115f, -0.195f);
        g.m(0.095f, -0.215f);
        g.l(0.135f, -0.215f);
        g.line(0.5f);
        g.b();
        g.m(-0.13f, -0.215f);
        g.q(-0.12f, -0.225f, -0.11f, -0.215f);
        g.q(-0.1f, -0.205f, -0.09f, -0.215f);
        g.line(0.45f);
        for (int s = 0; s < 2; s++) {
            float y = s == 0 ? -0.268f : -0.025f;
            g.rrect(-0.185f, y - 0.022f, 0.185f, y + 0.022f, 0.02f, roll, 0.9f);
            g.ringP(-0.185f, y, 0.022f, 0.009f);
            g.shape(dk(roll, 0.15f), 0.6f);
            g.cseg(-0.17f, y - 0.01f, 0.17f, y - 0.01f, 0.6f, hi(paper, 0.3f));
        }
    }

    /** A floor lamp with a drum shade; in the dark it throws a cone of light. */
    private static void lamp(G g, int colour) {
        int shadeCol = g.lit(colour != 0 ? colour : 0xFFF1D9A6);
        int brass = g.lit(0xFFC9A04A);
        boolean on = g.dark();
        if (on) {
            g.polyP(-0.17f, -0.79f, 0.17f, -0.79f, 0.45f, 0.004f, -0.45f, 0.004f);
            g.cfill(a(0xFFFFE9A0, g.lightAlpha(0, 36, 52)));
            g.ovalP(0f, 0f, 0.48f, 0.05f);
            g.cfill(a(0xFFFFE9A0, g.lightAlpha(0, 40, 60)));
            g.glow(0f, -0.88f, 0.45f, 0xFFFFE2A0, 4, g.lightAlpha(0, 27, 39));
        }
        g.shadow(0.14f);
        g.b();
        g.m(-0.12f, 0f);
        g.q(-0.1f, -0.05f, 0f, -0.05f);
        g.q(0.1f, -0.05f, 0.12f, 0f);
        g.z();
        g.shape(brass, 1f);
        g.tube(0f, -0.045f, 0f, -0.8f, 0.012f, brass, 0.7f);
        g.cseg(-0.004f, -0.1f, -0.004f, -0.75f, 0.5f, hi(brass, 0.4f));
        int glowShade = on ? ComicInk.mix(shadeCol, 0xFFFFE9B0, 0.6f) : shadeCol;
        g.ovalP(0f, -0.79f, 0.165f, 0.022f);
        g.fill(0xFFFFF3C4);
        g.b();
        g.m(-0.1f, -0.99f);
        g.l(0.1f, -0.99f);
        g.l(0.17f, -0.79f);
        g.q(0f, -0.76f, -0.17f, -0.79f);
        g.z();
        g.shape(glowShade, 1f);
        g.polyP(0.04f, -0.99f, 0.1f, -0.99f, 0.17f, -0.79f, 0.08f, -0.775f);
        g.cfill(dk(glowShade, 0.12f));
        g.b();
        g.m(-0.1f, -0.99f);
        g.l(0.1f, -0.99f);
        g.l(0.17f, -0.79f);
        g.q(0f, -0.76f, -0.17f, -0.79f);
        g.z();
        g.line(1f);
        g.seg(-0.02f, -0.99f, -0.035f, -0.775f, 0.4f);
        g.seg(0.05f, -0.99f, 0.075f, -0.778f, 0.4f);
        g.seg(0.07f, -0.79f, 0.07f, -0.71f, 0.4f);
        g.circle(0.07f, -0.705f, 0.008f, brass, 0.4f);
    }

    /** A storm lantern. Standing on the ground, or hanging from a hand by its bail. */
    private static void lantern(G g, int colour) {
        int metal = g.lit(colour != 0 ? colour : 0xFF3E5A52);
        int metalHi = hi(metal, 0.35f);
        if (g.held) {
            g.translate(0f, 0.3f);
        }
        g.glow(0f, -0.13f, g.dark() ? 0.5f : 0.28f, 0xFFFFD36B, 5, g.lightAlpha(11, 20, 25));
        g.shadow(0.11f);
        g.b();
        g.m(-0.055f, -0.215f);
        g.c(-0.065f, -0.33f, 0.065f, -0.33f, 0.055f, -0.215f);
        g.line(1.8f);
        g.cline(0.8f, metalHi);
        g.b();
        g.m(-0.055f, -0.045f);
        g.c(-0.105f, -0.07f, -0.105f, -0.17f, -0.05f, -0.2f);
        g.l(0.05f, -0.2f);
        g.c(0.105f, -0.17f, 0.105f, -0.07f, 0.055f, -0.045f);
        g.z();
        g.fill(0xFFFFE9A6);
        g.b();
        g.m(0f, -0.165f);
        g.c(0.032f, -0.125f, 0.026f, -0.085f, 0f, -0.08f);
        g.c(-0.026f, -0.085f, -0.032f, -0.125f, 0f, -0.165f);
        g.z();
        g.cfill(0xFFFF9A2E);
        g.b();
        g.m(0f, -0.14f);
        g.c(0.016f, -0.115f, 0.013f, -0.093f, 0f, -0.09f);
        g.c(-0.013f, -0.093f, -0.016f, -0.115f, 0f, -0.14f);
        g.z();
        g.cfill(0xFFFFFBE0);
        g.b();
        g.m(-0.062f, -0.07f);
        g.q(-0.08f, -0.12f, -0.055f, -0.175f);
        g.cline(0.9f, a(WHITE, 220));
        g.b();
        g.m(-0.055f, -0.045f);
        g.c(-0.105f, -0.07f, -0.105f, -0.17f, -0.05f, -0.2f);
        g.l(0.05f, -0.2f);
        g.c(0.105f, -0.17f, 0.105f, -0.07f, 0.055f, -0.045f);
        g.z();
        g.line(0.9f);
        g.seg(-0.032f, -0.045f, -0.036f, -0.2f, 0.6f);
        g.seg(0.032f, -0.045f, 0.036f, -0.2f, 0.6f);
        g.b();
        g.m(-0.092f, -0.12f);
        g.q(0f, -0.105f, 0.092f, -0.12f);
        g.line(0.6f);
        g.rrect(-0.085f, -0.05f, 0.085f, 0f, 0.012f, metal, 0.9f);
        g.poly(metal, 0.9f, -0.065f, -0.2f, 0.065f, -0.2f, 0.035f, -0.245f, -0.035f, -0.245f);
        g.rrect(-0.016f, -0.262f, 0.016f, -0.24f, 0.006f, metal, 0.7f);
        g.cseg(-0.07f, -0.04f, 0.0f, -0.04f, 0.6f, metalHi);
    }

    /** A wooden sign on posts with {@code label} lettered on it; it is never mirrored. */
    private static void sign(G g, int colour, String label, boolean flip) {
        int wood = g.lit(colour != 0 ? colour : 0xFFD9A25E);
        int post = g.lit(0xFF8A5A33);
        String s = label == null ? "" : label.trim().toUpperCase(java.util.Locale.ROOT);
        float size = 0.12f * g.f;
        float tw = s.isEmpty() ? 0f : g.k.pen.textWidth(s, size, ComicPen.FONT_SFX);
        float maxW = 1.5f * g.f;
        if (tw > maxW) {
            size *= maxW / tw;
            tw = maxW;
        }
        float bw = Math.max(0.46f, (tw / g.f) + 0.18f);
        float bh = Math.max(0.2f, size / g.f * 1.75f);
        float cy = -0.74f;
        float bt = cy - bh / 2f;
        float bb = cy + bh / 2f;
        g.shadow(bw * 0.5f);
        float[] posts = bw > 0.72f ? new float[]{-bw / 2f + 0.1f, bw / 2f - 0.1f} : new float[]{0f};
        for (float p : posts) {
            g.poly(post, 1f, p - 0.025f, 0f, p + 0.025f, 0f, p + 0.025f, bt - 0.03f, p, bt - 0.055f, p - 0.025f, bt - 0.03f);
            g.cseg(p + 0.012f, -0.02f, p + 0.012f, bt, 0.7f, dk(post, 0.3f));
        }
        g.k.pen.save();
        g.rotate(flip ? 2.5f : -2f, 0f, cy);
        g.rrect(-bw / 2f, bt, bw / 2f, bb, 0.02f, wood, 1.1f);
        g.rectP(-bw / 2f + 0.01f, bb - 0.035f, bw / 2f - 0.01f, bb - 0.01f);
        g.cfill(dk(wood, 0.2f));
        for (int i = 0; i < 4; i++) {
            float gy = g.r(bt + 0.02f, bb - 0.03f);
            float gx = g.r(-bw / 2f + 0.03f, bw / 2f - 0.2f);
            g.cseg(gx, gy, gx + g.r(0.06f, 0.18f), gy + g.r(-0.006f, 0.006f), 0.5f, dk(wood, 0.16f));
        }
        g.cseg(-bw / 2f + 0.02f, bt + 0.015f, bw / 2f - 0.02f, bt + 0.015f, 0.7f, hi(wood, 0.35f));
        float[][] nails = {{-bw / 2f + 0.03f, bt + 0.03f}, {bw / 2f - 0.03f, bt + 0.03f},
                {-bw / 2f + 0.03f, bb - 0.03f}, {bw / 2f - 0.03f, bb - 0.03f}};
        for (float[] n : nails) {
            g.ovalP(n[0], n[1], 0.008f, 0.008f);
            g.fill(g.lit(0xFF4A4038));
        }
        if (!s.isEmpty()) {
            g.k.text(s, -tw / 2f, cy * g.f + size * 0.36f, size, ComicPen.FONT_SFX);
        }
        g.k.pen.restore();
    }

    /** A flag on a pole, cloth rippling to the right; the foot of the pole is on the ground (or in the hand). */
    private static void flag(G g, int colour) {
        int cloth = g.lit(colour != 0 ? colour : g.k.accent);
        int pole = g.lit(0xFFB98A55);
        int gold = g.lit(0xFFE8B84A);
        g.shadow(0.06f);
        g.tube(0f, 0.005f, 0f, -1.32f, 0.014f, pole, 0.8f);
        g.circle(0f, -1.345f, 0.026f, gold, 0.8f);
        g.b();
        g.m(0.014f, -1.29f);
        g.c(0.15f, -1.36f, 0.3f, -1.22f, 0.42f, -1.28f);
        g.q(0.5f, -1.32f, 0.57f, -1.27f);
        g.l(0.55f, -0.96f);
        g.q(0.48f, -1.01f, 0.4f, -0.97f);
        g.c(0.28f, -0.9f, 0.15f, -1.04f, 0.014f, -0.97f);
        g.z();
        g.fill(cloth);
        g.b();
        g.m(0.17f, -1.255f);
        g.q(0.25f, -1.1f, 0.2f, -0.94f);
        g.l(0.3f, -0.925f);
        g.q(0.34f, -1.08f, 0.3f, -1.235f);
        g.z();
        g.cfill(dk(cloth, 0.22f));
        g.b();
        g.m(0.46f, -1.29f);
        g.q(0.51f, -1.14f, 0.49f, -0.985f);
        g.l(0.55f, -0.965f);
        g.l(0.57f, -1.27f);
        g.z();
        g.cfill(dk(cloth, 0.16f));
        g.starP(0.33f, -1.12f, 0.075f, 0.032f, 6f);
        g.shape(hi(cloth, 0.85f), 0.6f);
        g.b();
        g.m(0.04f, -1.27f);
        g.c(0.15f, -1.33f, 0.28f, -1.21f, 0.4f, -1.255f);
        g.cline(0.9f, hi(cloth, 0.35f));
        g.b();
        g.m(0.014f, -1.29f);
        g.c(0.15f, -1.36f, 0.3f, -1.22f, 0.42f, -1.28f);
        g.q(0.5f, -1.32f, 0.57f, -1.27f);
        g.l(0.55f, -0.96f);
        g.q(0.48f, -1.01f, 0.4f, -0.97f);
        g.c(0.28f, -0.9f, 0.15f, -1.04f, 0.014f, -0.97f);
        g.line(1f);
    }

    private static float rocketR(float t) {
        float base = 0.84f + 0.16f * Math.min(1f, t * 4f);
        return 0.3f * base * (float) Math.sqrt(Math.max(0.0, 1.0 - Math.pow(t, 2.4)));
    }

    private static float rocketY(float t) {
        return -0.32f - t * 2.16f;
    }

    /** The body between t0 and t1 (0 = base, 1 = nose tip), from x = s0*r to s1*r on each row. */
    private static void rocketP(G g, float t0, float t1, float s0, float s1) {
        int n = 18;
        g.b();
        for (int i = 0; i <= n; i++) {
            float t = t0 + (t1 - t0) * i / n;
            float x = s0 * rocketR(t);
            if (i == 0) {
                g.m(x, rocketY(t));
            } else {
                g.l(x, rocketY(t));
            }
        }
        for (int i = n; i >= 0; i--) {
            float t = t0 + (t1 - t0) * i / n;
            g.l(s1 * rocketR(t), rocketY(t));
        }
        g.z();
    }

    /** A retro rocket on its fins, nose 2.5 up: cropped by most panels, which is the point. */
    private static void rocket(G g, int colour) {
        int body = g.lit(colour != 0 ? colour : 0xFFF1EEE6);
        int red = g.lit(0xFFE0453A);
        int steel = g.lit(0xFF5C6470);
        g.shadow(0.55f);
        g.poly(steel, 1f, -0.14f, -0.33f, 0.14f, -0.33f, 0.18f, -0.17f, -0.18f, -0.17f);
        g.cseg(-0.12f, -0.22f, 0.12f, -0.22f, 0.6f, hi(steel, 0.3f));
        for (int s = -1; s <= 1; s += 2) {
            g.b();
            g.m(s * rocketR(0.33f) * 0.95f, rocketY(0.33f));
            g.c(s * 0.42f, -0.88f, s * 0.6f, -0.35f, s * 0.6f, 0.0f);
            g.q(s * 0.45f, -0.06f, s * 0.36f, -0.08f);
            g.q(s * 0.28f, -0.14f, s * rocketR(0.0f) * 0.95f, rocketY(0.0f));
            g.z();
            g.shape(red, 1f);
        }
        g.b();
        g.m(0.36f, -0.08f);
        g.q(0.5f, -0.3f, 0.28f, -0.75f);
        g.cline(1f, dk(red, 0.28f));
        rocketP(g, 0f, 1f, -1f, 1f);
        g.fill(body);
        rocketP(g, 0.74f, 1f, -1f, 1f);
        g.fill(red);
        rocketP(g, 0.06f, 0.12f, -1f, 1f);
        g.fill(red);
        rocketP(g, 0f, 1f, 0.45f, 1f);
        g.cfill(a(0xFF000000, 46));
        rocketP(g, 0.03f, 0.94f, -0.62f, -0.44f);
        g.cfill(a(WHITE, 150));
        rocketP(g, 0f, 1f, -1f, 1f);
        g.line(1.1f);
        float[] seams = {0.06f, 0.12f, 0.36f, 0.74f};
        for (float t : seams) {
            float rr = rocketR(t);
            float y = rocketY(t);
            g.b();
            g.m(-rr, y);
            g.q(0f, y + 0.05f, rr, y);
            g.line(0.7f);
        }
        float wy = rocketY(0.52f);
        g.circle(0f, wy, 0.125f, g.lit(0xFFB9C2CC), 1f);
        g.circle(0f, wy, 0.088f, g.lit(0xFF4FA7E0), 0.8f);
        g.ovalP(-0.028f, wy - 0.03f, 0.03f, 0.022f);
        g.cfill(a(WHITE, 200));
        for (int i = 0; i < 8; i++) {
            double an = Math.toRadians(i * 45 + 20);
            g.ovalP((float) Math.cos(an) * 0.106f, wy + (float) Math.sin(an) * 0.106f, 0.006f, 0.006f);
            g.cfill(g.lit(0xFF6A7380));
        }
        g.b();
        g.m(-0.05f, rocketY(0.3f));
        g.q(0f, -1.05f, 0.05f, -0.05f);
        g.q(0.06f, 0f, 0f, 0f);
        g.q(-0.06f, 0f, -0.05f, -0.05f);
        g.q(-0.07f, -0.7f, -0.05f, rocketY(0.3f));
        g.z();
        g.shape(red, 1f);
        g.cseg(-0.02f, rocketY(0.28f), -0.03f, -0.1f, 0.8f, hi(red, 0.35f));
    }

    /** A tongue-topped flame shape; tongues taller in the middle, never evenly. */
    private static void flameP(G g, float cx, float base, float w, float h, int n, float lean) {
        float x0 = cx - w / 2f;
        g.b();
        g.m(x0, base);
        float px = x0;
        float py = base;
        for (int i = 0; i < n; i++) {
            float f = (i + 0.5f) / n;
            float hh = h * (0.5f + 0.5f * (float) Math.sin(Math.PI * f)) * g.r(0.72f, 1.08f);
            float tx = x0 + w * f + g.r(-0.12f, 0.12f) * w / n + lean * hh * 0.25f;
            float ty = base - hh;
            g.q(px + (tx - px) * 0.2f, py - (py - ty) * 0.8f, tx, ty);
            float vx = x0 + w * (i + 1f) / n;
            float vy = i == n - 1 ? base : base - h * g.r(0.22f, 0.42f);
            g.q(tx + (vx - tx) * 0.1f, ty + (vy - ty) * 0.55f, vx, vy);
            px = vx;
            py = vy;
        }
        g.q(cx, base + w * 0.18f, x0, base);
        g.z();
    }

    /** Crossed logs in a ring of stones, three-tone flames, sparks, and a glow on everything. */
    private static void campfire(G g, int colour) {
        // after dark the fire is the light: the stones go warm and catch it on top
        int stone = g.dark() ? ComicInk.mix(g.lit(0xFF8C8884), 0xFFA27A62, 0.45f) : g.lit(0xFF8C8884);
        int shine = g.dark() ? a(0xFFFFB066, 200) : a(WHITE, 110);
        int log = g.lit(0xFF7A4A28);
        int cut = g.lit(0xFFE0B27A);
        int outer = colour != 0 ? colour : 0xFFF0602A;
        g.glow(0f, -0.16f, g.dark() ? 0.7f : 0.4f, 0xFFFFA850, 6, g.lightAlpha(11, 19, 24));
        g.ovalP(0f, 0f, 0.5f, 0.07f);
        g.cfill(a(0xFFFFA850, g.lightAlpha(30, 50, 70)));
        for (int i = 0; i < 4; i++) {
            float sx = -0.27f + i * 0.17f + g.r(-0.03f, 0.03f);
            g.oval(sx, -0.05f, g.r(0.055f, 0.075f), g.r(0.035f, 0.045f), dk(stone, 0.15f), 0.8f);
        }
        g.tube(-0.22f, -0.03f, 0.2f, -0.12f, 0.035f, dk(log, 0.15f), 0.9f);
        flameP(g, 0f, -0.04f, 0.32f, 0.42f, 5, 0.2f);
        g.shape(outer, 1f);
        flameP(g, 0.01f, -0.04f, 0.22f, 0.3f, 4, 0.15f);
        g.cfill(0xFFFFA42E);
        flameP(g, 0.01f, -0.04f, 0.12f, 0.17f, 3, 0.1f);
        g.cfill(0xFFFFE89A);
        for (int s = -1; s <= 1; s += 2) {
            float x0 = s * 0.25f;
            float y0 = -0.02f;
            float x1 = -s * 0.06f;
            float y1 = -0.1f;
            g.tube(x0, y0, x1, y1, 0.034f, log, 0.9f);
            g.oval(x0, y0, 0.03f, 0.036f, cut, 0.7f);
            g.ovalP(x0, y0, 0.013f, 0.016f);
            g.line(0.4f);
            g.cseg(x0 * 0.6f, y0 - 0.025f, x1 * 0.7f, y1 - 0.02f, 0.6f, hi(log, 0.3f));
        }
        float x = -0.46f;
        while (x < 0.4f) {
            float rw = g.r(0.04f, 0.1f);
            float rh = rw * g.r(0.5f, 0.75f);
            float sy = g.r(-0.012f, 0.012f);
            int tone = g.r(0f, 1f) < 0.35f ? dk(stone, 0.12f) : stone;
            g.oval(x + rw, sy - rh * 0.3f, rw, rh, tone, 0.9f);
            boolean leftOfFire = x + rw < 0f;
            g.b();
            g.arc(x + rw, sy - rh * 0.3f, rw * 0.7f, rh * 0.62f, leftOfFire ? 262f : 198f, leftOfFire ? 342f : 278f, true);
            g.cline(1.7f, shine);
            x += rw * g.r(1.3f, 2.3f);
        }
        for (int i = 0; i < 6; i++) {
            float ex = g.r(-0.18f, 0.2f);
            float ey = g.r(-0.62f, -0.42f);
            float er = g.r(0.006f, 0.012f);
            g.ovalP(ex, ey, er, er * 1.4f);
            g.cfill(i % 2 == 0 ? 0xFFFFD36B : 0xFFFF8A3D);
        }
    }

    /* ---------------------------------------------------------------- egg, radio, launch */

    /** The outline of an egg standing on (cx, by): narrow end up, widest a little below the middle. */
    private static void eggP(G g, float cx, float by, float rad, float tall) {
        g.b();
        g.m(cx, by);
        g.c(cx + rad * 0.58f, by, cx + rad, by - tall * 0.17f, cx + rad, by - tall * 0.42f);
        g.c(cx + rad, by - tall * 0.73f, cx + rad * 0.52f, by - tall, cx, by - tall);
        g.c(cx - rad * 0.52f, by - tall, cx - rad, by - tall * 0.73f, cx - rad, by - tall * 0.42f);
        g.c(cx - rad, by - tall * 0.17f, cx - rad * 0.58f, by, cx, by);
        g.z();
    }

    /** Where the jewelled band crosses the egg, for t in -1..1 across its face (it bows toward us). */
    private static float bandY(float yb, float rad, float t) {
        return yb + (1f - t * t) * rad * 0.24f;
    }

    /**
     * A jewelled golden egg: an ornate museum treasure on a little claw stand. Enamel band round
     * its waist set with a ruby and pearls, filigree up to a crowned tip. Held, it sits on the palm
     * without the stand. The colour tints the gold.
     */
    private static void egg(G g, int colour) {
        // treasure keeps its gleam in the dark: only part of the time-of-day tint
        int gold = soft(g.k, colour != 0 ? colour : 0xFFF2B935, 0.5f);
        int goldDk = dk(gold, 0.3f);
        int goldHi = hi(gold, 0.5f);
        int enamel = soft(g.k, 0xFF2346A6, 0.5f);
        int ruby = soft(g.k, 0xFFD3243F, 0.4f);
        int pearl = soft(g.k, 0xFFF6F1E6, 0.4f);
        float sc = g.held ? 1.15f : 1f;
        float rad = 0.095f * sc;
        float tall = 0.27f * sc;
        float by = 0f;
        if (!g.held) {
            g.shadow(0.1f);
            // the stand: a round foot, a short stem and three claws holding the egg
            g.b();
            g.m(-0.072f, 0f);
            g.q(-0.07f, -0.022f, -0.026f, -0.026f);
            g.l(-0.016f, -0.046f);
            g.l(0.016f, -0.046f);
            g.l(0.026f, -0.026f);
            g.q(0.07f, -0.022f, 0.072f, 0f);
            g.z();
            g.shape(goldDk, 0.9f);
            g.cseg(-0.05f, -0.012f, -0.012f, -0.02f, 0.8f, goldHi);
            by = -0.042f;
        }
        float yb = by - tall * 0.45f;
        // body, its shadow side and the light on it
        eggP(g, 0f, by, rad, tall);
        g.fill(gold);
        g.b();
        g.m(0f, by);
        g.c(rad * 0.58f, by, rad, by - tall * 0.17f, rad, by - tall * 0.42f);
        g.c(rad, by - tall * 0.73f, rad * 0.52f, by - tall, 0f, by - tall);
        g.c(rad * 0.45f, by - tall * 0.86f, rad * 0.62f, by - tall * 0.3f, 0f, by);
        g.z();
        g.cfill(goldDk);
        // filigree: two meridians from the tip down to the band, with seed pearls on them
        for (int s = -1; s <= 1; s += 2) {
            float mx = s * rad * 0.5f;
            g.b();
            g.m(0f, by - tall + 0.004f);
            g.q(mx * 1.15f, by - tall * 0.8f, mx, bandY(yb, rad, s * 0.5f) - rad * 0.12f);
            g.line(0.55f);
            g.cline(0.5f, goldHi);
            for (int i = 0; i < 3; i++) {
                float t = 0.3f + i * 0.22f + g.r(-0.03f, 0.03f);
                float qx = 2f * (1f - t) * t * mx * 1.15f + t * t * mx;
                float qy = (1f - t) * (1f - t) * (by - tall) + 2f * (1f - t) * t * (by - tall * 0.8f)
                        + t * t * (bandY(yb, rad, s * 0.5f) - rad * 0.12f);
                g.circle(qx, qy, 0.0055f * sc, pearl, 0.35f);
            }
        }
        // the lower lattice: two short swags under the band
        for (int s = -1; s <= 1; s += 2) {
            g.b();
            g.m(s * rad * 0.15f, bandY(yb, rad, s * 0.15f) + rad * 0.14f);
            g.q(s * rad * 0.55f, by - tall * 0.12f, s * rad * 0.85f, bandY(yb, rad, s * 0.85f) + rad * 0.1f);
            g.line(0.5f);
            g.cline(0.45f, goldHi);
        }
        // the enamel band round its waist, edged in gold
        float bw = rad * 0.13f;
        g.b();
        for (int i = 0; i <= 12; i++) {
            float t = -0.985f + 1.97f * i / 12f;
            float x = t * rad;
            float y = bandY(yb, rad, t) - bw;
            if (i == 0) {
                g.m(x, y);
            } else {
                g.l(x, y);
            }
        }
        for (int i = 12; i >= 0; i--) {
            float t = -0.985f + 1.97f * i / 12f;
            g.l(t * rad, bandY(yb, rad, t) + bw);
        }
        g.z();
        g.shape(enamel, 0.6f);
        g.b();
        for (int i = 0; i <= 12; i++) {
            float t = -0.95f + 1.9f * i / 12f;
            if (i == 0) {
                g.m(t * rad, bandY(yb, rad, t) - bw * 0.55f);
            } else {
                g.l(t * rad, bandY(yb, rad, t) - bw * 0.55f);
            }
        }
        g.cline(0.5f, a(WHITE, 120));
        // pearls along the band, not quite evenly, and the ruby at the front
        float[] ts = {-0.8f, -0.52f, 0.47f, 0.76f};
        for (float t0 : ts) {
            float t = t0 + g.r(-0.04f, 0.04f);
            float pr = rad * (0.085f + 0.03f * (1f - Math.abs(t)));
            g.circle(t * rad, bandY(yb, rad, t), pr, pearl, 0.45f);
        }
        float ry = bandY(yb, rad, 0f);
        float rr = rad * 0.2f;
        g.oval(0f, ry, rr * 1.15f, rr * 1.15f, goldDk, 0.6f);
        g.polyP(0f, ry - rr, rr * 0.85f, ry, 0f, ry + rr, -rr * 0.85f, ry);
        g.shape(ruby, 0.6f);
        g.polyP(-rr * 0.2f, ry - rr * 0.55f, rr * 0.35f, ry - rr * 0.1f, -rr * 0.1f, ry);
        g.cfill(a(WHITE, 200));
        // the crown at the tip: three points round a small gem
        float ty = by - tall;
        g.poly(gold, 0.6f, -0.022f * sc, ty + 0.012f * sc, -0.026f * sc, ty - 0.018f * sc, -0.01f * sc, ty - 0.004f * sc,
                0f, ty - 0.026f * sc, 0.01f * sc, ty - 0.004f * sc, 0.026f * sc, ty - 0.018f * sc, 0.022f * sc, ty + 0.012f * sc);
        g.circle(0f, ty - 0.004f * sc, 0.009f * sc, g.lit(0xFF3FC6E0), 0.45f);
        // the highlight that makes it gold rather than yellow
        g.b();
        g.m(-rad * 0.62f, by - tall * 0.38f);
        g.c(-rad * 0.7f, by - tall * 0.62f, -rad * 0.45f, by - tall * 0.82f, -rad * 0.18f, by - tall * 0.9f);
        g.c(-rad * 0.38f, by - tall * 0.78f, -rad * 0.5f, by - tall * 0.6f, -rad * 0.62f, by - tall * 0.38f);
        g.z();
        g.cfill(a(WHITE, 190));
        g.ovalP(-rad * 0.55f, by - tall * 0.22f, rad * 0.06f, rad * 0.08f);
        g.cfill(a(WHITE, 170));
        eggP(g, 0f, by, rad, tall);
        g.line(1f);
        g.glint(-rad * 0.3f, by - tall * 0.86f, 0.03f * sc, a(WHITE, 240));
        g.glint(rad * 0.62f, by - tall * 0.2f, 0.018f * sc, a(goldHi, 230));
    }

    /**
     * A handheld two-way radio: a rugged body with a stubby rubber antenna, channel knob, speaker
     * grille and a little lit screen. Stands on its base, which is where the hand grips it.
     */
    private static void radio(G g, int colour) {
        int body = g.lit(colour != 0 ? colour : 0xFF35424F);
        int bodyDk = dk(body, 0.32f);
        int rubber = g.lit(0xFF1C2126);
        int bumper = g.lit(0xFFF0A22E);
        boolean night = g.dark();
        int screen = night ? 0xFF9BF28A : g.lit(0xFFB8E6A8);
        float l = -0.052f;
        float r = 0.052f;
        float top = -0.2f;
        g.shadow(0.06f);
        // antenna, channel knob and the red talk light on top
        g.tube(-0.03f, top + 0.004f, -0.03f, top - 0.085f, 0.012f, rubber, 0.8f);
        g.cseg(-0.034f, top - 0.02f, -0.034f, top - 0.075f, 0.6f, hi(rubber, 0.25f));
        g.rrect(0.012f, top - 0.028f, 0.034f, top + 0.004f, 0.005f, rubber, 0.7f);
        for (int i = 0; i < 3; i++) {
            float x = 0.016f + i * 0.0075f;
            g.cseg(x, top - 0.024f, x, top - 0.004f, 0.4f, hi(rubber, 0.3f));
        }
        g.circle(0.044f, top - 0.008f, 0.007f, night ? 0xFFFF4B4B : g.lit(0xFFE0393E), 0.45f);
        // body: rounded, a darker side, the bumper strip down the edge
        g.rrect(l, top, r, 0f, 0.02f, body, 1f);
        g.rrectP(r - 0.018f, top + 0.012f, r - 0.004f, -0.012f, 0.006f);
        g.cfill(bodyDk);
        g.rrect(l - 0.008f, top + 0.05f, l + 0.004f, -0.04f, 0.005f, bumper, 0.6f);
        g.rrect(l - 0.01f, top + 0.065f, l - 0.002f, top + 0.1f, 0.004f, rubber, 0.5f);
        // screen with a channel number
        g.rrect(l + 0.014f, top + 0.024f, r - 0.016f, top + 0.064f, 0.006f, screen, 0.6f);
        g.cseg(l + 0.02f, top + 0.04f, l + 0.042f, top + 0.04f, 0.9f, dk(screen, 0.45f));
        g.cseg(l + 0.02f, top + 0.05f, l + 0.034f, top + 0.05f, 0.9f, dk(screen, 0.45f));
        if (night) {
            g.glow(0f, top + 0.044f, 0.07f, 0xFF9BF28A, 2, g.lightAlpha(0, 30, 45));
        }
        // speaker grille: slots of a few lengths
        for (int i = 0; i < 4; i++) {
            float y = top + 0.085f + i * 0.016f;
            float inset = i == 0 || i == 3 ? 0.012f : 0f;
            g.seg(l + 0.018f + inset, y, r - 0.02f - inset, y, 0.7f);
        }
        // push-to-talk button and a highlight down the near edge
        g.rrect(-0.014f, top + 0.16f, 0.014f, top + 0.176f, 0.006f, bodyDk, 0.5f);
        g.cseg(l + 0.008f, top + 0.02f, l + 0.008f, -0.025f, 0.8f, a(WHITE, 110));
        g.glint(l + 0.02f, top + 0.03f, 0.014f, a(WHITE, 200));
    }

    private static void launchHullP(G g) {
        g.b();
        g.m(-0.8f, -0.276f);
        g.c(-0.3f, -0.276f, 0.3f, -0.28f, 0.55f, -0.31f);
        g.c(0.66f, -0.33f, 0.74f, -0.35f, 0.82f, -0.38f);
        g.c(0.76f, -0.22f, 0.66f, -0.06f, 0.45f, 0.02f);
        g.l(-0.74f, 0.02f);
        g.l(-0.79f, -0.04f);
        g.z();
    }

    /**
     * A small motor launch, bow to the right: harbour patrol or pilot boat, 1.6 long. Its deck is
     * the top of the hull, 0.276 above the waterline, which is a lift of 0.16 for a figure standing
     * on it in a wide shot. A white wheelhouse with a searchlight and a blue lamp; it moves out of
     * the way of anyone standing on board when the launch is drawn in front of the cast. The label,
     * if any, is lettered on the white topsides.
     */
    private static void launch(G g, int colour, String label) {
        int hull = g.lit(colour != 0 ? colour : 0xFF22406E);
        int white = g.lit(0xFFF4F1EA);
        int boot = g.lit(0xFFC2393A);
        int metal = g.lit(0xFFB9C2CC);
        int wood = g.lit(0xFFB98552);
        boolean lights = g.dark();
        int window = lights ? 0xFFFFD877 : g.lit(0xFF2C3D55);
        // where the wheelhouse goes: amidships-forward, unless somebody stands there
        float[] crew = g.occupants(0.85f);
        float whL = 0.04f;
        float whR = 0.44f;
        for (float cx : crew) {
            if (cx > whL - 0.12f && cx < whR + 0.12f) {
                whL = -0.66f;
                whR = -0.28f;
            }
        }
        boolean house = true;
        for (float cx : crew) {
            if (whL < 0f && cx > whL - 0.12f && cx < whR + 0.12f) {
                house = false;
            }
        }
        float deck = -0.276f;
        float roof = -0.9f;
        g.ovalP(0f, 0.022f, 0.95f, 0.04f);
        g.cfill(0x38102840);
        // the searchlight's beam reaches out ahead at night, behind everything else
        if (lights && house && crew.length == 0) {
            float sx = whR - 0.08f;
            g.polyP(sx + 0.04f, roof - 0.07f, sx + 1.9f, roof - 0.32f, sx + 1.9f, roof + 0.42f, sx + 0.04f, roof - 0.035f);
            g.cfill(a(0xFFFFF4C2, g.lightAlpha(0, 34, 50)));
        }
        // the wheelhouse: white box, a raked front, windows, a roof that overhangs
        if (house) {
            g.polyP(whL, deck, whR, deck, whR, roof + 0.2f, whR - 0.07f, roof, whL, roof);
            g.shape(white, 1f);
            g.rectP(whL + 0.01f, deck - 0.1f, whR - 0.004f, deck - 0.004f);
            g.cfill(dk(white, 0.12f));
            float span = whR - whL;
            int panes = 3;
            for (int i = 0; i < panes; i++) {
                float x0 = whL + 0.035f + i * (span - 0.07f) / panes;
                float x1 = x0 + (span - 0.07f) / panes - 0.03f;
                float y0 = roof + 0.06f;
                if (i == panes - 1) {
                    g.poly(window, 0.7f, x0, y0, x1 - 0.035f, y0, x1 + 0.005f, y0 + 0.11f, x1 + 0.005f, roof + 0.25f, x0, roof + 0.25f);
                } else {
                    g.rect(x0, y0, x1, roof + 0.25f, window, 0.7f);
                }
                if (!lights) {
                    g.polyP(x0 + 0.02f, y0, x0 + 0.045f, y0, x0 + 0.01f, roof + 0.25f, x0 - 0.002f, roof + 0.25f, x0 - 0.002f, y0 + 0.05f);
                    g.cfill(a(WHITE, 140));
                }
            }
            if (lights) {
                g.glow((whL + whR) / 2f, roof + 0.13f, 0.32f, 0xFFFFD877, 3, g.lightAlpha(0, 18, 28));
            }
            // the life ring on the side
            float lx = whL + span * 0.5f;
            float ly = deck - 0.17f;
            g.ringP(lx, ly, 0.05f, 0.028f);
            g.shape(g.lit(0xFFF06A2B), 0.7f);
            for (int i = 0; i < 4; i++) {
                double an = Math.toRadians(45 + i * 90);
                g.cseg(lx + (float) Math.cos(an) * 0.029f, ly + (float) Math.sin(an) * 0.029f,
                        lx + (float) Math.cos(an) * 0.049f, ly + (float) Math.sin(an) * 0.049f, 2.2f, white);
            }
            g.ringP(lx, ly, 0.05f, 0.028f);
            g.line(0.7f);
            // roof, mast and lights
            g.rrect(whL - 0.03f, roof - 0.03f, whR + 0.01f, roof + 0.006f, 0.01f, g.lit(0xFFDAD6CF), 0.9f);
            float mx = whL + 0.1f;
            g.tube(mx, roof - 0.03f, mx, roof - 0.27f, 0.01f, metal, 0.7f);
            g.seg(mx - 0.06f, roof - 0.2f, mx + 0.06f, roof - 0.2f, 0.7f);
            g.circle(mx, roof - 0.285f, 0.016f, lights ? 0xFFFFF3C8 : g.lit(WHITE), 0.5f);
            float bx = (whL + whR) / 2f + 0.02f;
            g.rrect(bx - 0.035f, roof - 0.085f, bx + 0.035f, roof - 0.03f, 0.016f, lights ? 0xFF6FA8FF : g.lit(0xFF3D7BE0), 0.7f);
            g.cseg(bx - 0.018f, roof - 0.07f, bx - 0.018f, roof - 0.045f, 0.8f, a(WHITE, 190));
            if (lights) {
                g.glow(bx, roof - 0.057f, 0.16f, 0xFF6FA8FF, 3, g.lightAlpha(0, 30, 44));
            }
            float sx = whR - 0.08f;
            g.rect(sx - 0.012f, roof - 0.06f, sx + 0.012f, roof - 0.03f, metal, 0.5f);
            g.b();
            g.m(sx - 0.035f, roof - 0.115f);
            g.l(sx + 0.035f, roof - 0.115f);
            g.l(sx + 0.05f, roof - 0.05f);
            g.l(sx - 0.035f, roof - 0.055f);
            g.z();
            g.shape(g.lit(0xFF59626E), 0.7f);
            g.oval(sx + 0.048f, roof - 0.083f, 0.012f, 0.033f, lights ? 0xFFFFF6D0 : g.lit(0xFFE8EEF2), 0.6f);
            if (lights) {
                g.glow(sx + 0.05f, roof - 0.083f, 0.1f, 0xFFFFF4C2, 3, g.lightAlpha(0, 40, 56));
            }
        }
        // the stern rail and flagstaff
        float railEnd = house && whL < 0f ? whL : -0.5f;
        g.seg(-0.78f, deck - 0.14f, railEnd, deck - 0.14f, 0.7f);
        g.cseg(-0.78f, deck - 0.14f, railEnd, deck - 0.14f, 0.6f, metal);
        for (float x : new float[]{-0.77f, -0.66f, -0.52f}) {
            if (x < railEnd) {
                g.seg(x, deck, x, deck - 0.14f, 0.55f);
            }
        }
        g.tube(-0.76f, deck, -0.8f, deck - 0.34f, 0.006f, wood, 0.6f);
        g.b();
        g.m(-0.8f, deck - 0.335f);
        g.c(-0.86f, deck - 0.345f, -0.9f, deck - 0.3f, -0.95f, deck - 0.31f);
        g.l(-0.94f, deck - 0.24f);
        g.c(-0.9f, deck - 0.235f, -0.86f, deck - 0.27f, -0.795f, deck - 0.26f);
        g.z();
        g.shape(g.lit(0xFF3D7BE0), 0.6f);
        // the bow rail
        g.b();
        g.m(0.52f, deck - 0.13f);
        g.c(0.62f, deck - 0.14f, 0.72f, deck - 0.17f, 0.8f, -0.48f);
        g.line(0.7f);
        g.cline(0.6f, metal);
        g.seg(0.6f, -0.305f, 0.61f, deck - 0.145f, 0.55f);
        g.seg(0.72f, -0.345f, 0.73f, deck - 0.175f, 0.55f);
        // the hull: dark below, white topsides, a red boot top at the water
        launchHullP(g);
        g.fill(hull);
        g.b();
        g.m(-0.8f, -0.276f);
        g.c(-0.3f, -0.276f, 0.3f, -0.28f, 0.55f, -0.31f);
        g.c(0.66f, -0.33f, 0.74f, -0.35f, 0.82f, -0.38f);
        g.c(0.8f, -0.32f, 0.78f, -0.27f, 0.76f, -0.24f);
        g.c(0.5f, -0.17f, -0.2f, -0.17f, -0.795f, -0.175f);
        g.z();
        g.fill(white);
        g.b();
        g.m(-0.79f, -0.21f);
        g.c(-0.2f, -0.205f, 0.5f, -0.205f, 0.78f, -0.29f);
        g.cline(0.9f, a(WHITE, 200));
        g.b();
        g.m(-0.795f, -0.175f);
        g.c(-0.2f, -0.17f, 0.5f, -0.17f, 0.76f, -0.24f);
        g.line(0.6f);
        g.polyP(-0.78f, -0.02f, 0.62f, -0.02f, 0.56f, 0.0f, 0.45f, 0.02f, -0.74f, 0.02f);
        g.cfill(boot);
        g.b();
        g.m(-0.7f, -0.12f);
        g.c(-0.2f, -0.115f, 0.4f, -0.1f, 0.66f, -0.13f);
        g.cline(0.8f, hi(hull, 0.25f));
        launchHullP(g);
        g.line(1f);
        // a rubbing strake along the sheer, fenders hung at odd places
        g.b();
        g.m(-0.8f, -0.272f);
        g.c(-0.3f, -0.272f, 0.3f, -0.276f, 0.55f, -0.306f);
        g.c(0.66f, -0.326f, 0.74f, -0.346f, 0.82f, -0.376f);
        g.line(2.2f);
        g.cline(1.1f, wood);
        float[] fenders = {-0.69f + g.r(-0.03f, 0.03f), 0.04f + g.r(-0.04f, 0.04f), 0.4f + g.r(-0.04f, 0.04f)};
        for (float fx : fenders) {
            float fy = -0.17f + g.r(-0.015f, 0.015f);
            g.seg(fx, -0.27f, fx + 0.005f, fy - 0.04f, 0.5f);
            g.rrect(fx - 0.022f, fy - 0.045f, fx + 0.028f, fy + 0.045f, 0.022f, g.lit(0xFFEDEDED), 0.7f);
            g.cseg(fx + 0.012f, fy - 0.03f, fx + 0.012f, fy + 0.03f, 0.7f, g.lit(0xFFBFC6CC));
        }
        // the anchor at the bow
        g.seg(0.68f, -0.3f, 0.68f, -0.24f, 0.7f);
        g.b();
        g.m(0.655f, -0.25f);
        g.q(0.68f, -0.225f, 0.705f, -0.25f);
        g.line(0.7f);
        // a name on the topsides, never mirrored
        String s = label == null ? "" : label.trim().toUpperCase(java.util.Locale.ROOT);
        if (!s.isEmpty()) {
            float size = 0.06f * g.f;
            float tw = g.k.pen.textWidth(s, size, ComicPen.FONT_BOLD);
            float maxW = 0.5f * g.f;
            if (tw > maxW) {
                size *= maxW / tw;
                tw = maxW;
            }
            float cx = -0.32f * g.f;
            g.k.pen.save();
            if (g.mirror) {
                g.k.pen.scale(-1f, 1f);
                cx = -cx;
            }
            g.k.text(s, cx - tw / 2f, -0.2f * g.f + size * 0.36f, size, ComicPen.FONT_BOLD);
            g.k.pen.restore();
        }
        waterline(g, -0.78f, 0.62f, 0.012f);
        // a wake boiling off the stern
        for (int i = 0; i < 3; i++) {
            float yy = g.r(-0.06f, 0.0f);
            float x0 = -0.8f - g.r(0.0f, 0.05f);
            float len = g.r(0.12f, 0.3f);
            g.b();
            g.m(x0, yy);
            g.q(x0 - len * 0.5f, yy - 0.03f, x0 - len, yy + g.r(-0.01f, 0.02f));
            g.cline(g.r(1.2f, 2.2f), a(g.lit(0xFFF6FBFF), 220));
        }
    }

    /** An A-frame tent in three-quarter view, door rolled back, guy lines out to pegs. */
    private static void tent(G g, int colour) {
        int canvas = g.lit(colour != 0 ? colour : 0xFFE77A2E);
        int side = dk(canvas, 0.24f);
        int inside = g.lit(0xFF2A211C);
        g.ovalP(0.1f, 0.005f, 0.75f, 0.04f);
        g.cfill(0x2E000000);
        g.poly(side, 1f, -0.15f, -0.72f, 0.42f, -0.65f, 0.76f, -0.01f, 0.25f, 0f);
        for (int i = 0; i < 2; i++) {
            float t = 0.35f + i * g.r(0.25f, 0.3f);
            g.seg(-0.15f + 0.57f * t, -0.72f + 0.07f * t, 0.25f + 0.51f * t, -0.01f * t, 0.45f);
        }
        g.cseg(-0.12f, -0.715f, 0.4f, -0.65f, 1f, hi(canvas, 0.3f));
        g.poly(canvas, 1f, -0.15f, -0.72f, 0.25f, 0f, -0.55f, 0f);
        g.b();
        g.m(-0.15f, -0.62f);
        g.q(-0.24f, -0.3f, -0.33f, 0f);
        g.l(0.04f, 0f);
        g.q(-0.07f, -0.3f, -0.15f, -0.62f);
        g.z();
        g.shape(inside, 0.8f);
        g.glow(-0.15f, -0.08f, 0.14f, 0xFFFFC870, 3, g.lightAlpha(0, 30, 40));
        g.poly(hi(canvas, 0.12f), 0.8f, -0.15f, -0.62f, -0.33f, 0f, -0.42f, 0f, -0.3f, -0.25f);
        g.poly(hi(canvas, 0.12f), 0.8f, -0.15f, -0.62f, 0.04f, 0f, 0.12f, 0f, 0.0f, -0.28f);
        g.oval(-0.34f, -0.24f, 0.035f, 0.05f, dk(canvas, 0.1f), 0.7f);
        g.oval(0.02f, -0.27f, 0.035f, 0.05f, dk(canvas, 0.1f), 0.7f);
        g.seg(-0.15f, -0.72f, -0.78f, 0f, 0.5f);
        g.seg(0.42f, -0.65f, 0.98f, 0f, 0.5f);
        g.poly(g.lit(0xFF6E5A44), 0.5f, -0.8f, 0.01f, -0.76f, 0.01f, -0.78f, -0.05f);
        g.poly(g.lit(0xFF6E5A44), 0.5f, 0.96f, 0.01f, 1.0f, 0.01f, 0.98f, -0.05f);
        g.circle(-0.15f, -0.735f, 0.018f, g.lit(0xFF6E5A44), 0.6f);
    }

    /** A gold cup on a wooden base, handles out to the sides. */
    private static void trophy(G g, int colour) {
        int gold = g.lit(colour != 0 ? colour : 0xFFF2B630);
        int goldDk = dk(gold, 0.25f);
        int base = g.lit(0xFF3B2A22);
        g.shadow(0.12f);
        g.bandP(-0.12f, -0.3f, 0.07f, 0.04f, 90f, 270f);
        g.shape(gold, 0.8f);
        g.bandP(0.12f, -0.3f, 0.07f, 0.04f, -90f, 90f);
        g.shape(gold, 0.8f);
        g.rrect(-0.11f, -0.085f, 0.11f, 0f, 0.01f, base, 1f);
        g.rrect(-0.06f, -0.065f, 0.06f, -0.025f, 0.006f, gold, 0.6f);
        g.poly(gold, 0.9f, -0.07f, -0.11f, 0.07f, -0.11f, 0.09f, -0.085f, -0.09f, -0.085f);
        g.poly(gold, 0.9f, -0.022f, -0.19f, 0.022f, -0.19f, 0.018f, -0.11f, -0.018f, -0.11f);
        g.oval(0f, -0.15f, 0.035f, 0.014f, gold, 0.8f);
        g.b();
        g.m(-0.125f, -0.37f);
        g.c(-0.125f, -0.25f, -0.07f, -0.19f, 0f, -0.185f);
        g.c(0.07f, -0.19f, 0.125f, -0.25f, 0.125f, -0.37f);
        g.z();
        g.fill(gold);
        g.b();
        g.m(0.04f, -0.37f);
        g.l(0.125f, -0.37f);
        g.c(0.125f, -0.25f, 0.07f, -0.19f, 0f, -0.185f);
        g.c(0.06f, -0.22f, 0.07f, -0.3f, 0.04f, -0.37f);
        g.z();
        g.cfill(goldDk);
        g.b();
        g.m(-0.085f, -0.355f);
        g.q(-0.09f, -0.27f, -0.05f, -0.22f);
        g.cline(1.2f, a(WHITE, 200));
        g.b();
        g.m(-0.125f, -0.37f);
        g.c(-0.125f, -0.25f, -0.07f, -0.19f, 0f, -0.185f);
        g.c(0.07f, -0.19f, 0.125f, -0.25f, 0.125f, -0.37f);
        g.line(1f);
        g.starP(0f, -0.29f, 0.04f, 0.017f, 0f);
        g.shape(hi(gold, 0.4f), 0.5f);
        g.oval(0f, -0.37f, 0.125f, 0.026f, goldDk, 0.9f);
        g.glint(-0.08f, -0.39f, 0.05f, WHITE);
    }

    /** An old iron key. Held by its bow, which sits on the hand. */
    private static void key(G g, int colour) {
        int brass = g.lit(colour != 0 ? colour : 0xFFE0AE45);
        g.translate(0f, -0.055f);
        g.rotate(22f, 0f, 0f);
        g.tube(0f, -0.04f, 0f, -0.235f, 0.012f, brass, 0.8f);
        g.b();
        g.m(0.01f, -0.21f);
        g.l(0.062f, -0.21f);
        g.l(0.062f, -0.193f);
        g.l(0.046f, -0.193f);
        g.l(0.046f, -0.178f);
        g.l(0.062f, -0.178f);
        g.l(0.062f, -0.158f);
        g.l(0.01f, -0.158f);
        g.z();
        g.shape(brass, 0.8f);
        g.rect(-0.022f, -0.075f, 0.022f, -0.058f, brass, 0.7f);
        g.ringP(0f, 0f, 0.055f, 0.026f);
        g.shape(brass, 0.9f);
        g.bandP(0f, 0f, 0.05f, 0.033f, 120f, 220f);
        g.cfill(a(WHITE, 140));
        g.cseg(-0.004f, -0.08f, -0.004f, -0.22f, 0.6f, hi(brass, 0.4f));
    }

    private static void swordP(G g, float gy, int dir, int steel, int guard, int grip) {
        // dir -1: blade up from a grip centred on gy; +1: blade down from a grip above gy
        float g0 = gy + 0.05f * -dir;
        float g1 = gy - 0.05f * -dir;
        float bladeBase = g1 + 0.03f * dir;
        float tip = bladeBase + 0.56f * dir;
        float hw = 0.027f;
        g.b();
        g.m(-hw, bladeBase);
        g.l(-hw, tip - 0.07f * dir);
        g.l(0f, tip);
        g.l(hw, tip - 0.07f * dir);
        g.l(hw, bladeBase);
        g.z();
        g.fill(steel);
        g.polyP(0f, bladeBase, hw, bladeBase, hw, tip - 0.07f * dir, 0f, tip);
        g.cfill(dk(steel, 0.3f));
        g.b();
        g.m(-hw, bladeBase);
        g.l(-hw, tip - 0.07f * dir);
        g.l(0f, tip);
        g.l(hw, tip - 0.07f * dir);
        g.l(hw, bladeBase);
        g.z();
        g.line(1f);
        g.seg(0f, bladeBase + 0.02f * dir, 0f, tip - 0.12f * dir, 0.5f);
        g.rrect(-0.018f, Math.min(g0, g1), 0.018f, Math.max(g0, g1), 0.008f, grip, 0.9f);
        for (int i = 1; i < 4; i++) {
            float y = g0 + (g1 - g0) * i / 4f;
            g.seg(-0.018f, y + 0.008f, 0.018f, y - 0.008f, 0.45f);
        }
        g.rrect(-0.095f, g1 + Math.min(0f, 0.03f * dir), 0.095f, g1 + Math.max(0f, 0.03f * dir), 0.012f, guard, 0.9f);
        g.circle(0f, g0 - 0.018f * dir, 0.024f, guard, 0.9f);
        g.glint(0f, tip - 0.16f * dir, 0.045f, WHITE);
    }

    /** A sword: in a hand, gripped with the blade up; on the ground, planted point-down. */
    private static void sword(G g, int colour) {
        int steel = g.lit(0xFFDCE3EC);
        int guard = g.lit(colour != 0 ? colour : 0xFFE0A93A);
        int grip = g.lit(0xFF6B3F25);
        if (g.held) {
            g.rotate(12f, 0f, 0f);
            swordP(g, 0f, -1, steel, guard, grip);
        } else {
            g.rotate(-6f, 0f, 0f);
            swordP(g, -0.6f, 1, steel, guard, grip);
            g.b();
            g.m(-0.09f, 0.004f);
            g.q(0f, -0.04f, 0.09f, 0.004f);
            g.z();
            g.shape(g.lit(0xFF8A6A48), 0.8f);
        }
    }

    private static void shieldP(G g, float s) {
        float cy = -0.22f;
        g.b();
        g.m(-0.17f * s, cy + (-0.42f - cy) * s);
        g.q(0f, cy + (-0.45f - cy) * s, 0.17f * s, cy + (-0.42f - cy) * s);
        g.l(0.17f * s, cy + (-0.24f - cy) * s);
        g.c(0.17f * s, cy + (-0.12f - cy) * s, 0.08f * s, cy + (-0.04f - cy) * s, 0f, cy + (0f - cy) * s);
        g.c(-0.08f * s, cy + (-0.04f - cy) * s, -0.17f * s, cy + (-0.12f - cy) * s, -0.17f * s, cy + (-0.24f - cy) * s);
        g.z();
    }

    /** A heater shield with a gold rim and chevron, standing on its point. */
    private static void shield(G g, int colour) {
        int field = g.lit(colour != 0 ? colour : 0xFF2F5FB8);
        int rim = g.lit(0xFFD9A441);
        int light = g.lit(0xFFF4EEDD);
        g.translate(0f, 0.02f);
        g.shadow(0.15f);
        shieldP(g, 1f);
        g.shape(rim, 1f);
        shieldP(g, 0.85f);
        g.fill(field);
        g.polyP(0f, -0.4f, 0.15f, -0.39f, 0.15f, -0.24f, 0f, -0.02f);
        g.cfill(dk(field, 0.22f));
        g.poly(light, 0.8f, -0.12f, -0.16f, 0f, -0.29f, 0.12f, -0.16f, 0.12f, -0.1f, 0f, -0.225f, -0.12f, -0.1f);
        g.b();
        g.m(-0.11f, -0.375f);
        g.q(-0.125f, -0.3f, -0.1f, -0.22f);
        g.cline(1.3f, a(WHITE, 140));
        shieldP(g, 0.85f);
        g.line(0.7f);
        float[][] rivets = {{-0.15f, -0.4f}, {0.15f, -0.4f}, {-0.153f, -0.25f}, {0.153f, -0.25f}, {0f, -0.03f}};
        for (float[] p : rivets) {
            g.ovalP(p[0], p[1], 0.009f, 0.009f);
            g.fill(dk(rim, 0.4f));
        }
    }

    /** A round-bottomed flask, corked, with bubbles in it. */
    private static void potion(G g, int colour) {
        int liquid = colour != 0 ? g.lit(colour) : g.lit(0xFFD94FBF);
        int glass = g.lit(0xFFDDF1F4);
        int cork = g.lit(0xFFB07A45);
        float cy = -0.085f;
        float r = 0.085f;
        g.glow(0f, cy, 0.18f, liquid, 4, g.lightAlpha(10, 22, 30));
        g.shadow(0.06f);
        flaskP(g, cy, r);
        g.fill(glass);
        float yl = cy - 0.015f;
        float hx = (float) Math.sqrt(r * r - (yl - cy) * (yl - cy));
        float aL = (float) Math.toDegrees(Math.atan2(yl - cy, -hx));
        float aR = (float) Math.toDegrees(Math.atan2(yl - cy, hx));
        g.b();
        g.m(-hx, yl);
        g.q(0f, yl - 0.012f, hx, yl);
        g.arc(0f, cy, r, r, aR, aL + (aL < aR ? 360f : 0f) - 360f, false);
        g.z();
        g.fill(liquid);
        g.b();
        g.m(-hx, yl);
        g.q(0f, yl - 0.012f, hx, yl);
        g.line(0.5f);
        g.ovalP(0.03f, cy + 0.03f, 0.04f, 0.028f);
        g.cfill(dk(liquid, 0.2f));
        g.circle(-0.02f, cy + 0.03f, 0.011f, hi(liquid, 0.5f), 0.35f);
        g.circle(0.025f, cy + 0.0f, 0.007f, hi(liquid, 0.5f), 0.35f);
        g.circle(0.0f, cy - 0.03f, 0.005f, hi(liquid, 0.5f), 0.3f);
        g.ovalP(-0.042f, cy - 0.04f, 0.016f, 0.026f);
        g.cfill(a(WHITE, 220));
        flaskP(g, cy, r);
        g.line(1f);
        g.rrect(-0.035f, -0.212f, 0.035f, -0.197f, 0.006f, glass, 0.8f);
        g.rrect(-0.022f, -0.245f, 0.022f, -0.206f, 0.008f, cork, 0.8f);
        g.glint(0.05f, -0.235f, 0.03f, WHITE);
    }

    private static void flaskP(G g, float cy, float r) {
        float nw = 0.024f;
        float ny = cy - (float) Math.sqrt(r * r - nw * nw);
        float a0 = (float) Math.toDegrees(Math.atan2(ny - cy, -nw));
        float a1 = (float) Math.toDegrees(Math.atan2(ny - cy, nw));
        g.b();
        g.m(-nw, -0.2f);
        g.l(-nw, ny);
        g.arc(0f, cy, r, r, a0, a1 - 360f, false);
        g.l(nw, -0.2f);
        g.z();
    }

    /** A big gold coin on its edge, turned a little to show its thickness. */
    private static void coin(G g, int colour) {
        int gold = g.lit(colour != 0 ? colour : 0xFFF2B630);
        int edge = dk(gold, 0.3f);
        float cy = -0.075f;
        float rx = 0.062f;
        float ry = 0.075f;
        float t = 0.016f;
        g.shadow(0.06f);
        g.b();
        g.m(0f, cy - ry);
        g.l(t, cy - ry);
        g.c(t + rx * 0.5523f, cy - ry, t + rx, cy - ry * 0.5523f, t + rx, cy);
        g.c(t + rx, cy + ry * 0.5523f, t + rx * 0.5523f, cy + ry, t, cy + ry);
        g.l(0f, cy + ry);
        g.z();
        g.shape(edge, 1f);
        for (int i = 0; i < 4; i++) {
            float yy = cy - ry * 0.7f + i * ry * 0.46f;
            g.seg(rx + 0.004f, yy, rx + t - 0.002f, yy, 0.4f);
        }
        g.oval(0f, cy, rx, ry, gold, 1f);
        g.ovalP(0f, cy, rx * 0.78f, ry * 0.78f);
        g.line(0.5f);
        g.starP(0f, cy + 0.003f, 0.036f, 0.016f, 0f);
        g.shape(dk(gold, 0.12f), 0.5f);
        g.bandP(0f, cy, rx * 0.95f, rx * 0.82f, 190f, 250f);
        g.cfill(a(WHITE, 170));
        g.glint(0.04f, cy - 0.06f, 0.035f, WHITE);
    }

    /** A football: a centre patch and part-patches cut by the rim, so it reads as round. */
    private static void ball(G g, int colour) {
        int skin = colour != 0 ? g.lit(colour) : g.lit(0xFFF7F7F4);
        int patch = colour != 0 ? dk(g.lit(colour), 0.55f) : g.lit(0xFF1E2026);
        float r = 0.08f;
        float cy = -r;
        g.shadow(0.07f);
        g.circle(0f, cy, r, skin, 1f);
        g.bandP(0f, cy, r, r * 0.55f, -20f, 110f);
        g.cfill(dk(skin, 0.14f));
        float pr = 0.028f;
        float pcx = -0.008f;
        float pcy = cy - 0.006f;
        float[] vx = new float[5];
        float[] vy = new float[5];
        for (int i = 0; i < 5; i++) {
            double an = Math.toRadians(-90 + i * 72 + 8);
            vx[i] = pcx + (float) Math.cos(an) * pr;
            vy[i] = pcy + (float) Math.sin(an) * pr;
        }
        for (int i = 0; i < 5; i++) {
            double an = Math.toRadians(-90 + i * 72 + 8);
            float ex = (float) Math.cos(an);
            float ey = (float) Math.sin(an);
            g.seg(vx[i], vy[i], pcx + ex * r * 0.72f, pcy + ey * r * 0.72f, 0.5f);
            double a0 = Math.toDegrees(an) - 22;
            g.b();
            g.arc(0f, cy, r, r, (float) a0, (float) a0 + 44f, true);
            g.l(pcx + ex * r * 0.7f + (float) Math.cos(an + 0.5) * r * 0.12f,
                    pcy + ey * r * 0.7f + (float) Math.sin(an + 0.5) * r * 0.12f);
            g.l(pcx + ex * r * 0.66f, pcy + ey * r * 0.66f);
            g.l(pcx + ex * r * 0.7f + (float) Math.cos(an - 0.5) * r * 0.12f,
                    pcy + ey * r * 0.7f + (float) Math.sin(an - 0.5) * r * 0.12f);
            g.z();
            g.shape(patch, 0.5f);
        }
        g.polyP(vx[0], vy[0], vx[1], vy[1], vx[2], vy[2], vx[3], vy[3], vx[4], vy[4]);
        g.shape(patch, 0.5f);
        g.ovalP(0f, cy, r, r);
        g.line(1f);
        g.ovalP(-0.035f, cy - 0.04f, 0.018f, 0.012f);
        g.cfill(a(WHITE, 200));
    }

    /** A tall case clock: crested hood, a face at ten past ten, a pendulum behind glass. */
    private static void clock(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFF8A4F2A);
        int woodDk = dk(wood, 0.3f);
        int face = g.lit(0xFFF6EEDA);
        int brass = g.lit(0xFFE0B040);
        g.shadow(0.2f);
        g.rect(-0.18f, -0.22f, 0.18f, 0f, wood, 1f);
        g.rect(-0.2f, -0.03f, 0.2f, 0f, woodDk, 0.8f);
        g.rect(-0.14f, -0.84f, 0.14f, -0.22f, wood, 1f);
        g.rectP(0.07f, -0.84f, 0.14f, -0.22f);
        g.cfill(woodDk);
        g.rect(-0.08f, -0.76f, 0.08f, -0.32f, g.lit(0xFF3A2418), 0.8f);
        g.seg(0f, -0.76f, 0f, -0.42f, 0.7f);
        g.circle(0f, -0.4f, 0.045f, brass, 0.8f);
        g.ovalP(-0.012f, -0.41f, 0.015f, 0.012f);
        g.cfill(a(WHITE, 180));
        g.polyP(-0.06f, -0.76f, -0.03f, -0.76f, -0.08f, -0.55f, -0.08f, -0.62f);
        g.cfill(a(WHITE, 60));
        g.b();
        g.m(-0.2f, -0.84f);
        g.l(-0.2f, -1.12f);
        g.q(-0.1f, -1.2f, 0f, -1.17f);
        g.q(0.1f, -1.2f, 0.2f, -1.12f);
        g.l(0.2f, -0.84f);
        g.z();
        g.shape(wood, 1f);
        g.rect(-0.22f, -0.86f, 0.22f, -0.82f, woodDk, 0.8f);
        g.circle(0f, -0.985f, 0.135f, brass, 1f);
        g.circle(0f, -0.985f, 0.112f, face, 0.7f);
        for (int i = 0; i < 12; i++) {
            double an = Math.toRadians(i * 30);
            float r0 = i % 3 == 0 ? 0.08f : 0.092f;
            g.seg((float) Math.cos(an) * r0, -0.985f + (float) Math.sin(an) * r0,
                    (float) Math.cos(an) * 0.104f, -0.985f + (float) Math.sin(an) * 0.104f, i % 3 == 0 ? 0.8f : 0.45f);
        }
        g.seg(0f, -0.985f, -0.045f, -1.01f, 1.2f);
        g.seg(0f, -0.985f, 0.06f, -1.045f, 0.9f);
        g.circle(0f, -0.985f, 0.01f, g.lit(0xFF1E1F24), 0.3f);
        g.circle(0f, -1.18f, 0.02f, brass, 0.7f);
    }

    /** A brass telescope on a tripod; held, a spyglass pointing ahead. */
    private static void telescope(G g, int colour) {
        int tube = g.lit(colour != 0 ? colour : 0xFF2F4F7A);
        int brass = g.lit(0xFFD9A441);
        int wood = g.lit(0xFF8A5A33);
        if (g.held) {
            g.rotate(-10f, 0f, 0f);
            g.tubeP(-0.12f, 0f, 0.03f, 0f, 0.022f, 0.022f, false);
            g.shape(brass, 0.9f);
            g.tubeP(0.03f, 0f, 0.15f, 0f, 0.03f, 0.03f, false);
            g.shape(tube, 0.9f);
            g.tubeP(0.15f, 0f, 0.29f, 0f, 0.04f, 0.04f, false);
            g.shape(brass, 0.9f);
            g.rect(0.27f, -0.046f, 0.3f, 0.046f, dk(brass, 0.2f), 0.8f);
            g.rect(-0.14f, -0.016f, -0.12f, 0.016f, dk(brass, 0.2f), 0.7f);
            g.cseg(-0.1f, -0.012f, 0.27f, -0.026f, 0.6f, a(WHITE, 160));
            return;
        }
        g.shadow(0.32f);
        g.tube(0f, -0.6f, 0.06f, -0.02f, 0.016f, dk(wood, 0.25f), 0.7f);
        g.tube(0f, -0.6f, -0.3f, 0f, 0.018f, wood, 0.8f);
        g.tube(0f, -0.6f, 0.29f, 0f, 0.018f, wood, 0.8f);
        g.rect(-0.04f, -0.66f, 0.04f, -0.59f, brass, 0.8f);
        g.rotate(-28f, 0f, -0.68f);
        g.tubeP(-0.36f, -0.68f, 0.42f, -0.68f, 0.05f, 0.075f, false);
        g.shape(tube, 1f);
        g.tubeP(-0.36f, -0.68f + 0.02f, 0.42f, -0.68f + 0.035f, 0.02f, 0.03f, false);
        g.cfill(dk(tube, 0.25f));
        g.cseg(-0.3f, -0.72f, 0.4f, -0.735f, 0.8f, a(WHITE, 140));
        g.rect(0.38f, -0.765f, 0.44f, -0.595f, brass, 0.9f);
        g.rect(0.0f, -0.745f, 0.04f, -0.618f, brass, 0.8f);
        g.rect(-0.38f, -0.735f, -0.33f, -0.625f, brass, 0.8f);
        g.tubeP(-0.48f, -0.68f, -0.38f, -0.68f, 0.022f, 0.026f, false);
        g.shape(brass, 0.8f);
        g.oval(0.44f, -0.68f, 0.018f, 0.083f, g.lit(0xFF9FD3EE), 0.7f);
    }

    /** A brolly, gores in two colours, the crook of the handle at the bottom. */
    private static void umbrella(G g, int colour) {
        int main = g.lit(colour != 0 ? colour : 0xFFE8483B);
        int alt = g.lit(0xFFF7F2E8);
        int handle = g.lit(0xFF3A2A22);
        float hwC = 0.44f;
        float H = 0.95f;
        float dome = hwC * 0.6f;
        float rim = -H + dome;
        g.shadow(0.05f);
        g.tube(0f, -H + 0.02f, 0f, -0.06f, 0.012f, g.lit(0xFF4A4E56), 0.7f);
        g.b();
        g.m(0f, -0.07f);
        g.l(0f, -0.02f);
        g.q(0f, 0.035f, 0.045f, 0.03f);
        g.q(0.075f, 0.025f, 0.07f, -0.01f);
        g.line(3.6f);
        g.cline(2f, handle);
        float[] tx = new float[6];
        float[] ty = new float[6];
        for (int i = 0; i <= 5; i++) {
            tx[i] = hwC * (float) Math.cos(Math.PI * i / 5.0);
            ty[i] = rim + 0.06f * hwC * (float) Math.sin(Math.PI * i / 5.0);
        }
        float c = rim - dome / 0.75f;
        g.b();
        g.m(tx[0], ty[0]);
        g.c(tx[0], c * 0.55f + rim * 0.45f, hwC * 0.55f, -H, 0f, -H);
        g.c(-hwC * 0.55f, -H, tx[5], c * 0.55f + rim * 0.45f, tx[5], ty[5]);
        for (int i = 5; i > 0; i--) {
            float mx = (tx[i] + tx[i - 1]) / 2f;
            float my = (ty[i] + ty[i - 1]) / 2f - 0.05f * hwC;
            g.q(mx, my, tx[i - 1], ty[i - 1]);
        }
        g.z();
        g.fill(main);
        for (int i = 1; i <= 3; i += 2) {
            g.b();
            g.m(0f, -H);
            g.q(tx[i] * 1.02f, -H + 0.02f, tx[i], ty[i]);
            float mx = (tx[i] + tx[i + 1]) / 2f;
            float my = (ty[i] + ty[i + 1]) / 2f - 0.05f * hwC;
            g.q(mx, my, tx[i + 1], ty[i + 1]);
            g.q(tx[i + 1] * 1.02f, -H + 0.02f, 0f, -H);
            g.z();
            g.fill(alt);
        }
        g.b();
        g.m(-hwC * 0.25f, -H + dome * 0.15f);
        g.q(-hwC * 0.6f, -H + dome * 0.25f, -hwC * 0.78f, rim - dome * 0.2f);
        g.cline(1.2f, a(WHITE, 150));
        g.b();
        g.m(tx[0], ty[0]);
        g.c(tx[0], c * 0.55f + rim * 0.45f, hwC * 0.55f, -H, 0f, -H);
        g.c(-hwC * 0.55f, -H, tx[5], c * 0.55f + rim * 0.45f, tx[5], ty[5]);
        for (int i = 5; i > 0; i--) {
            float mx = (tx[i] + tx[i - 1]) / 2f;
            float my = (ty[i] + ty[i - 1]) / 2f - 0.05f * hwC;
            g.q(mx, my, tx[i - 1], ty[i - 1]);
        }
        g.z();
        g.line(1f);
        for (int i = 1; i < 5; i++) {
            g.b();
            g.m(0f, -H);
            g.q(tx[i] * 1.02f, -H + 0.02f, tx[i], ty[i]);
            g.line(0.55f);
        }
        g.tube(0f, -H, 0f, -H - 0.06f, 0.009f, g.lit(0xFF4A4E56), 0.6f);
    }

    /** A sealed envelope, back up, red wax on the flap. */
    private static void letter(G g, int colour) {
        int paper = g.lit(colour != 0 ? colour : 0xFFF6F0E2);
        int wax = g.lit(0xFFC8322E);
        g.rotate(-8f, 0f, -0.07f);
        g.shadow(0.1f);
        g.rect(-0.105f, -0.15f, 0.105f, 0f, paper, 1f);
        g.polyP(-0.105f, 0f, 0f, -0.065f, 0.105f, 0f);
        g.cfill(dk(paper, 0.07f));
        g.seg(-0.105f, 0f, -0.012f, -0.058f, 0.5f);
        g.seg(0.105f, 0f, 0.012f, -0.058f, 0.5f);
        g.poly(dk(paper, 0.04f), 0.8f, -0.105f, -0.15f, 0.105f, -0.15f, 0f, -0.058f);
        g.cseg(-0.09f, -0.143f, 0.09f, -0.143f, 0.6f, a(WHITE, 200));
        g.b();
        g.m(0f, -0.088f);
        for (int i = 1; i <= 8; i++) {
            double an = Math.toRadians(-90 + i * 45);
            float rr = i % 2 == 0 ? 0.026f : 0.022f;
            g.l((float) Math.cos(an) * rr, -0.062f + (float) Math.sin(an) * rr);
        }
        g.z();
        g.shape(wax, 0.7f);
        g.ovalP(0f, -0.062f, 0.013f, 0.013f);
        g.line(0.4f);
        g.ovalP(-0.008f, -0.07f, 0.006f, 0.004f);
        g.cfill(a(WHITE, 180));
    }

    /** A party balloon on a string; the string's end is on the ground (or in the hand). */
    private static void balloon(G g, int colour) {
        int skin = g.lit(colour != 0 ? colour : 0xFFE8483B);
        g.b();
        g.m(0f, 0f);
        g.c(0.06f, -0.14f, -0.06f, -0.3f, 0.02f, -0.46f);
        g.line(0.7f);
        g.poly(skin, 0.6f, 0.002f, -0.462f, 0.038f, -0.462f, 0.02f, -0.492f);
        g.b();
        g.m(0.02f, -0.49f);
        g.c(-0.09f, -0.52f, -0.12f, -0.6f, -0.12f, -0.66f);
        g.c(-0.12f, -0.75f, -0.06f, -0.81f, 0.02f, -0.81f);
        g.c(0.1f, -0.81f, 0.16f, -0.75f, 0.16f, -0.66f);
        g.c(0.16f, -0.6f, 0.13f, -0.52f, 0.02f, -0.49f);
        g.z();
        g.shape(skin, 1f);
        g.b();
        g.m(0.09f, -0.785f);
        g.c(0.155f, -0.75f, 0.17f, -0.6f, 0.09f, -0.515f);
        g.c(0.13f, -0.6f, 0.135f, -0.72f, 0.09f, -0.785f);
        g.z();
        g.cfill(dk(skin, 0.25f));
        g.ovalP(-0.045f, -0.71f, 0.024f, 0.046f);
        g.cfill(a(WHITE, 220));
        g.ovalP(-0.012f, -0.77f, 0.01f, 0.008f);
        g.cfill(a(WHITE, 200));
        g.b();
        g.m(0.02f, -0.49f);
        g.c(-0.09f, -0.52f, -0.12f, -0.6f, -0.12f, -0.66f);
        g.c(-0.12f, -0.75f, -0.06f, -0.81f, 0.02f, -0.81f);
        g.c(0.1f, -0.81f, 0.16f, -0.75f, 0.16f, -0.66f);
        g.c(0.16f, -0.6f, 0.13f, -0.52f, 0.02f, -0.49f);
        g.z();
        g.line(1f);
    }

    private static void bladeP(G g) {
        g.b();
        g.m(0f, -1.3f);
        g.c(0.02f, -1.36f, 0.1f, -1.38f, 0.11f, -1.45f);
        g.l(0.105f, -1.6f);
        g.c(0.1f, -1.65f, 0.06f, -1.67f, 0f, -1.665f);
        g.c(-0.03f, -1.66f, -0.045f, -1.62f, -0.045f, -1.58f);
        g.l(-0.04f, -1.42f);
        g.c(-0.035f, -1.37f, -0.015f, -1.33f, 0f, -1.3f);
        g.z();
    }

    /** A sculling oar standing blade-up, as clubs keep them: grip, sleeve and button, hatchet blade. */
    private static void oar(G g, int colour) {
        int blade = g.lit(colour != 0 ? colour : 0xFF2F6FD8);
        int shaft = g.lit(0xFF2B2F36);
        int grip = g.lit(0xFFD8C6A0);
        g.rotate(5f, 0f, 0f);
        g.shadow(0.06f);
        g.tubeP(0f, -0.13f, 0f, -1.32f, 0.016f, 0.012f, false);
        g.shape(shaft, 0.8f);
        g.cseg(-0.006f, -0.16f, -0.005f, -1.28f, 0.6f, a(WHITE, 110));
        g.rrect(-0.022f, -0.14f, 0.022f, 0f, 0.016f, grip, 0.8f);
        g.rect(-0.021f, -0.6f, 0.021f, -0.48f, g.lit(0xFFF2F2EE), 0.7f);
        g.rrect(-0.034f, -0.6f, 0.034f, -0.575f, 0.006f, g.lit(0xFF2E3138), 0.7f);
        bladeP(g);
        g.fill(blade);
        g.polyP(-0.045f, -1.6f, 0.105f, -1.6f, 0.104f, -1.565f, -0.045f, -1.565f);
        g.cfill(g.lit(0xFFF4F4F0));
        g.polyP(0.05f, -1.37f, 0.11f, -1.45f, 0.105f, -1.6f, 0.07f, -1.66f, 0.06f, -1.45f);
        g.cfill(a(0xFF000000, 50));
        bladeP(g);
        g.line(1f);
    }

    private static float barrelHw(float y) {
        float s = -y / 0.44f;
        return 0.17f + 0.15f * s * (1f - s);
    }

    /** A barrel: bulging staves of uneven widths, iron hoops that follow the curve. */
    private static void barrel(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFFB8783F);
        int iron = g.lit(0xFF3A3C42);
        g.shadow(0.22f);
        g.b();
        g.m(-0.17f, 0f);
        g.q(-0.245f, -0.22f, -0.17f, -0.44f);
        g.q(0f, -0.41f, 0.17f, -0.44f);
        g.q(0.245f, -0.22f, 0.17f, 0f);
        g.q(0f, 0.03f, -0.17f, 0f);
        g.z();
        g.fill(wood);
        g.b();
        g.m(0.08f, -0.425f);
        g.q(0.2f, -0.22f, 0.09f, 0.012f);
        g.l(0.17f, 0f);
        g.q(0.245f, -0.22f, 0.17f, -0.44f);
        g.z();
        g.cfill(dk(wood, 0.28f));
        float th = (float) Math.toRadians(-72);
        while (true) {
            th += (float) Math.toRadians(g.r(20f, 33f));
            if (th > Math.toRadians(70)) {
                break;
            }
            float sx = (float) Math.sin(th);
            g.b();
            g.m(sx * barrelHw(0f), 0.012f * (float) Math.cos(th));
            g.q(sx * (barrelHw(-0.22f) * 2f - (barrelHw(0f) + barrelHw(-0.44f)) / 2f), -0.22f,
                    sx * barrelHw(-0.44f), -0.44f + 0.03f * (float) Math.cos(th));
            g.line(0.45f);
        }
        g.cseg(-0.12f, -0.38f, -0.15f, -0.08f, 1.2f, hi(wood, 0.3f));
        float[] hoops = {-0.03f, -0.13f, -0.31f, -0.41f};
        for (float hy : hoops) {
            float y0 = hy - 0.017f;
            float y1 = hy + 0.017f;
            float sag = 0.03f;
            g.b();
            g.m(-barrelHw(y0), y0);
            g.q(0f, y0 + sag * 2f, barrelHw(y0), y0);
            g.l(barrelHw(y1), y1);
            g.q(0f, y1 + sag * 2f, -barrelHw(y1), y1);
            g.z();
            g.shape(iron, 0.7f);
            g.b();
            g.m(-barrelHw(y0) * 0.8f, y0 + 0.012f);
            g.q(-barrelHw(y0) * 0.4f, y0 + 0.035f, -barrelHw(y0) * 0.05f, y0 + 0.032f);
            g.cline(0.6f, hi(iron, 0.4f));
        }
        g.b();
        g.m(-0.17f, 0f);
        g.q(-0.245f, -0.22f, -0.17f, -0.44f);
        g.m(0.17f, -0.44f);
        g.q(0.245f, -0.22f, 0.17f, 0f);
        g.q(0f, 0.03f, -0.17f, 0f);
        g.line(1f);
        g.oval(0f, -0.44f, 0.17f, 0.035f, hi(wood, 0.12f), 1f);
        g.oval(0f, -0.438f, 0.14f, 0.025f, dk(wood, 0.08f), 0.5f);
        g.seg(-0.08f, -0.452f, 0.09f, -0.452f, 0.4f);
        g.seg(-0.11f, -0.432f, 0.1f, -0.43f, 0.4f);
        g.circle(0.05f, -0.21f, 0.014f, dk(wood, 0.45f), 0.5f);
    }

    /** A park bench: wooden slats on curly iron ends. */
    private static void bench(G g, int colour) {
        int wood = g.lit(colour != 0 ? colour : 0xFFB9783E);
        int iron = g.lit(0xFF2E3238);
        int ironHi = g.lit(0xFF6A7080);
        g.shadow(0.58f);
        for (int s = -1; s <= 1; s += 2) {
            g.b();
            g.m(s * 0.43f, -0.53f);
            g.q(s * 0.45f, -0.3f, s * 0.41f, -0.03f);
            g.line(3.2f);
            g.cline(1.6f, iron);
        }
        float[] backs = {-0.52f, -0.445f, -0.37f};
        for (float by : backs) {
            float t = g.r(0.055f, 0.065f);
            g.rect(-0.53f, by, 0.53f, by + t, dk(wood, 0.08f), 0.9f);
            g.cseg(-0.5f, by + 0.012f, 0.5f, by + 0.012f, 0.6f, hi(wood, 0.3f));
        }
        g.rect(-0.54f, -0.29f, 0.54f, -0.265f, dk(wood, 0.18f), 0.9f);
        g.rect(-0.56f, -0.262f, 0.56f, -0.228f, wood, 0.9f);
        g.cseg(-0.54f, -0.255f, 0.54f, -0.255f, 0.6f, hi(wood, 0.35f));
        g.tube(0f, -0.23f, 0f, -0.02f, 0.016f, iron, 0.6f);
        for (int s = -1; s <= 1; s += 2) {
            float x = s * 0.48f;
            g.b();
            g.m(x, -0.23f);
            g.q(x + s * 0.03f, -0.12f, x - s * 0.005f, 0f);
            g.line(3.4f);
            g.cline(1.7f, iron);
            g.b();
            g.m(s * 0.43f, -0.42f);
            g.c(s * 0.5f, -0.42f, s * 0.53f, -0.37f, s * 0.5f, -0.33f);
            g.q(s * 0.48f, -0.29f, x, -0.24f);
            g.line(3.2f);
            g.cline(1.6f, iron);
            g.b();
            g.arc(s * 0.505f, -0.355f, 0.022f, 0.022f, s > 0 ? -90f : 270f, s > 0 ? 160f : 20f, true);
            g.line(1.2f);
            g.cseg(x - s * 0.006f, -0.2f, x, -0.05f, 0.6f, ironHi);
        }
    }

    /* ================================================================ panel effects */

    /** An effect over the whole panel ({@link ComicVocab#PANEL_FX}). */
    static void fx(ComicInk ink, String fx) {
        if (fx == null) {
            return;
        }
        G g = new G(ink, 1f);
        g.lw = 1f;
        switch (fx) {
            case "speed": speed(g); break;
            case "impact": impact(g); break;
            case "splash": splash(g); break;
            case "sparkle": sparkle(g); break;
            case "smoke": smoke(g); break;
            case "shake": shake(g); break;
            case "glow": glowFx(g); break;
            case "confetti": confetti(g); break;
            case "bubbles": bubbles(g); break;
            case "embers": embers(g); break;
            case "wind": wind(g); break;
            default: break;
        }
    }

    /** Heads drawn so far: {x, y, radius}. Effects keep their marks off faces. */
    private static List<float[]> heads(ComicInk ink) {
        List<float[]> out = new ArrayList<>();
        for (Map.Entry<String, float[]> e : ink.anchors.entrySet()) {
            float[] a = e.getValue();
            if (a != null && a.length >= 3 && a[2] > 0f) {
                out.add(a);
            }
        }
        return out;
    }

    private static boolean nearHead(List<float[]> heads, float x, float y, float pad) {
        for (float[] h : heads) {
            float dx = x - h[0];
            float dy = y - h[1];
            float rr = h[2] * 1.35f + pad;
            if (dx * dx + dy * dy < rr * rr) {
                return true;
            }
        }
        return false;
    }

    /** Where the action is: the middle of the cast (at chest height), or the panel's middle. */
    private static float[] focus(ComicInk ink, List<float[]> heads) {
        if (heads.isEmpty()) {
            return new float[]{ink.w * 0.5f, ink.h * 0.5f};
        }
        float x = 0f;
        float y = 0f;
        for (float[] h : heads) {
            x += h[0];
            y += h[1] + h[2] * 1.6f;
        }
        return new float[]{x / heads.size(), Math.min(ink.h * 0.8f, y / heads.size())};
    }

    /** Each figure's box, head to feet: {left, top, right, bottom}. */
    private static List<float[]> bodies(ComicInk ink, List<float[]> heads) {
        List<float[]> out = new ArrayList<>();
        float floor = Math.min(ink.h, ink.groundY()) + ink.u * 4f;
        for (float[] hd : heads) {
            float r = hd[2];
            out.add(new float[]{hd[0] - r * 2.4f, hd[1] - r * 1.7f, hd[0] + r * 2.4f, Math.max(floor, hd[1] + r * 3f)});
        }
        return out;
    }

    /** True when a small mark at (x, y) would sit on somebody's body, below the head. */
    private static boolean onBody(ComicInk ink, List<float[]> heads, float x, float y, float r) {
        float floor = Math.min(ink.h, ink.groundY()) + ink.u * 4f;
        for (float[] hd : heads) {
            float hr = hd[2];
            if (Math.abs(x - hd[0]) < hr * 2.3f + r && y > hd[1] + hr * 0.9f - r && y < Math.max(floor, hd[1] + hr * 3f) + r) {
                return true;
            }
        }
        return false;
    }

    /** The stretches of a horizontal line at y that miss every body box, as {start, end} pairs. */
    private static List<float[]> freeSpans(float y, float x0, float x1, List<float[]> boxes, float gap) {
        List<float[]> spans = new ArrayList<>();
        spans.add(new float[]{x0, x1});
        for (float[] b : boxes) {
            if (y < b[1] || y > b[3]) {
                continue;
            }
            List<float[]> next = new ArrayList<>();
            for (float[] sp : spans) {
                float l = b[0] - gap;
                float r = b[2] + gap;
                if (r <= sp[0] || l >= sp[1]) {
                    next.add(sp);
                    continue;
                }
                if (l > sp[0]) {
                    next.add(new float[]{sp[0], l});
                }
                if (r < sp[1]) {
                    next.add(new float[]{r, sp[1]});
                }
            }
            spans = next;
        }
        return spans;
    }

    /** A spindle: thin at both ends, thickest a third of the way from (x0,y0). */
    private static void spindleP(G g, float x0, float y0, float x1, float y1, float thick) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-3f) {
            len = 1e-3f;
        }
        float nx = -dy / len * thick / 2f;
        float ny = dx / len * thick / 2f;
        float mx = x0 + dx * 0.3f;
        float my = y0 + dy * 0.3f;
        g.b();
        g.m(x0, y0);
        g.q(mx + nx * 1.4f, my + ny * 1.4f, x1, y1);
        g.q(mx - nx * 1.4f, my - ny * 1.4f, x0, y0);
        g.z();
    }

    /** Horizontal speed lines in uneven clusters, in every gap but never across a figure. */
    private static void speed(G g) {
        ComicInk k = g.k;
        List<float[]> boxes = bodies(k, heads(k));
        float w = k.w;
        float h = k.h;
        float u = k.u;
        float y = h * g.r(0.0f, 0.03f);
        int count = 0;
        while (y < h * 0.995f && count < 90) {
            int c = 1 + k.randInt(4);
            for (int i = 0; i < c && y < h * 0.995f; i++, count++) {
                float thick = u * g.r(1.1f, 5f);
                float pick = k.rand();
                float lenF = g.r(0.12f, 0.55f);
                float at = k.rand();
                boolean pale = k.rand() < 0.2f;
                float wob = u * g.r(-1.5f, 1.5f);
                List<float[]> spans = freeSpans(y, -w * 0.02f, w * 1.02f, boxes, u * 8f);
                float total = 0f;
                for (float[] sp : spans) {
                    total += sp[1] - sp[0];
                }
                float target = pick * total;
                float[] chosen = null;
                for (float[] sp : spans) {
                    float len = sp[1] - sp[0];
                    if (target <= len) {
                        chosen = sp;
                        break;
                    }
                    target -= len;
                }
                if (chosen != null && chosen[1] - chosen[0] > w * 0.05f) {
                    float room = chosen[1] - chosen[0];
                    float len = Math.min(room, w * lenF);
                    float xa = chosen[0] + (room - len) * at;
                    boolean thickLeft = at > 0.5f;
                    if (thickLeft) {
                        spindleP(g, xa + len, y + wob, xa, y, thick);
                    } else {
                        spindleP(g, xa, y, xa + len, y + wob, thick);
                    }
                    if (pale) {
                        g.cfill(a(WHITE, 210));
                    } else {
                        g.fill(k.ink);
                        if (k.mode == ComicInk.Mode.PENCIL) {
                            g.line(0.5f);
                        }
                    }
                }
                y += h * g.r(0.006f, 0.018f);
            }
            y += h * g.r(0.02f, 0.075f);
        }
    }

    /** Focus lines rushing in from the edges toward the action, wedges of uneven weight. */
    private static void impact(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float[] fc = focus(k, hs);
        float fx = fc[0];
        float fy = fc[1];
        float r0 = k.h * 0.3f;
        for (float[] hd : hs) {
            float d = (float) Math.hypot(hd[0] - fx, hd[1] - fy) + hd[2] * 2.4f;
            r0 = Math.max(r0, d);
        }
        r0 = Math.min(r0, Math.min(k.w, k.h) * 0.62f);
        float far = (float) Math.hypot(k.w, k.h);
        int n = 64;
        for (int i = 0; i < n; i++) {
            float an = (i + g.r(-0.4f, 0.4f)) * (float) (Math.PI * 2 / n);
            boolean skip = k.rand() < 0.14f;
            float inner = r0 * g.r(0.92f, 1.4f);
            float thick = k.u * g.r(2f, 9f);
            if (skip) {
                continue;
            }
            float c = (float) Math.cos(an);
            float s = (float) Math.sin(an);
            float ox = fx + c * far;
            float oy = fy + s * far;
            float ix = fx + c * inner;
            float iy = fy + s * inner;
            float px = -s * thick;
            float py = c * thick;
            g.b();
            g.m(ox + px, oy + py);
            g.l(ix, iy);
            g.l(ox - px, oy - py);
            g.z();
            g.fill(k.ink);
            if (k.mode == ComicInk.Mode.PENCIL) {
                g.line(0.4f);
            }
        }
        // the hit itself, a jagged burst, wherever it does not land on somebody
        boolean clear = true;
        for (float[] hd : hs) {
            if (Math.abs(hd[0] - fx) < hd[2] * 3.2f) {
                clear = false;
            }
        }
        float br = Math.min(k.h * 0.16f, r0 * 0.45f);
        float rot = g.r(0f, 30f);
        float[] jag = new float[14];
        for (int i = 0; i < jag.length; i++) {
            jag[i] = g.r(0.75f, 1.15f);
        }
        if (clear) {
            for (int pass = 0; pass < 2; pass++) {
                float rr = pass == 0 ? br : br * 0.55f;
                g.b();
                for (int j = 0; j < 28; j++) {
                    double a2 = Math.toRadians(rot + j * (360.0 / 28));
                    float rj = (j & 1) == 0 ? rr * jag[(j / 2) % jag.length] : rr * 0.5f;
                    float x = fx + (float) Math.cos(a2) * rj * 1.25f;
                    float y = fy + (float) Math.sin(a2) * rj;
                    if (j == 0) {
                        g.m(x, y);
                    } else {
                        g.l(x, y);
                    }
                }
                g.z();
                g.shape(pass == 0 ? 0xFFFFF7D6 : 0xFFFFD23F, pass == 0 ? 2.6f : 1.4f);
            }
        }
    }

    private static void dropP(G g, float x, float y, float r, float dx, float dy) {
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-3f) {
            len = 1e-3f;
        }
        float ux = dx / len;
        float uy = dy / len;
        float tx = x - ux * r * 2.2f;
        float ty = y - uy * r * 2.2f;
        float nx = -uy * r;
        float ny = ux * r;
        float kk = 0.5523f;
        g.b();
        g.m(tx, ty);
        g.q(x - ux * r * 0.6f + nx * 1.1f, y - uy * r * 0.6f + ny * 1.1f, x + nx, y + ny);
        g.c(x + nx + ux * r * kk, y + ny + uy * r * kk, x + ux * r + nx * kk, y + uy * r + ny * kk, x + ux * r, y + uy * r);
        g.c(x + ux * r - nx * kk, y + uy * r - ny * kk, x - nx + ux * r * kk, y - ny + uy * r * kk, x - nx, y - ny);
        g.q(x - ux * r * 0.6f - nx * 1.1f, y - uy * r * 0.6f - ny * 1.1f, tx, ty);
        g.z();
    }

    /** A crown splash at the waterline: sheets thrown up either side, drops, foam at the base. */
    private static void splash(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        boolean wide = k.groundY() < k.h;
        float base = wide ? k.groundY() : k.h * 1.02f;
        float S = wide ? k.figureH() : k.h * 0.95f;
        float cx = k.w * 0.5f;
        if (!hs.isEmpty()) {
            cx = 0f;
            for (float[] hd : hs) {
                cx += hd[0];
            }
            cx /= hs.size();
        }
        // white water catches whatever light there is: it takes only a little of the night
        int water = soft(k, 0xFFDDF2FC, 0.22f);
        int waterDk = soft(k, 0xFF8FCBEB, 0.3f);
        int foam = soft(k, 0xFFF8FCFF, 0.18f);
        // never up to anybody's face: squash the sheets under the lowest chin over the splash
        float vs = 1f;
        for (float[] hd : hs) {
            if (Math.abs(hd[0] - cx) < S * 0.85f) {
                float room = base - (hd[1] + hd[2] * 1.7f);
                vs = Math.min(vs, Math.max(0.35f, room / (S * 0.5f)));
            }
        }
        for (int side = -1; side <= 1; side += 2) {
            float in = cx + side * S * g.r(0.12f, 0.17f);
            float out = cx + side * S * g.r(0.62f, 0.72f);
            int n = 4;
            g.b();
            g.m(in, base + S * 0.01f);
            float px = in;
            float py = base;
            float[] tipX = new float[n];
            float[] tipY = new float[n];
            for (int i = 0; i < n; i++) {
                float f = (i + 0.5f) / n;
                float hh = S * vs * (0.44f - 0.22f * f) * g.r(0.7f, 1.1f);
                float tx = in + (out - in) * f + side * S * g.r(0.04f, 0.1f);
                float ty = base - hh;
                g.q(px + side * S * 0.01f, py - hh * 0.75f, tx, ty);
                tipX[i] = tx;
                tipY[i] = ty;
                float vx = in + (out - in) * (i + 1f) / n;
                float vy = i == n - 1 ? base : base - hh * g.r(0.25f, 0.45f);
                g.q(tx - side * S * 0.01f, ty + (vy - ty) * 0.4f, vx, vy);
                px = vx;
                py = vy;
            }
            g.l(out, base + S * 0.01f);
            g.z();
            g.fill(water);
            g.b();
            g.m(in, base);
            g.q(in + side * S * 0.06f, base - S * vs * 0.2f, in + side * S * 0.16f, base - S * vs * 0.26f);
            g.q(in + side * S * 0.12f, base - S * vs * 0.12f, in + side * S * 0.22f, base);
            g.z();
            g.cfill(waterDk);
            g.b();
            g.m(in, base + S * 0.01f);
            px = in;
            py = base;
            for (int i = 0; i < n; i++) {
                float vx = in + (out - in) * (i + 1f) / n;
                float vy = i == n - 1 ? base : base - (base - tipY[i]) * 0.35f;
                g.q(px + side * S * 0.01f, py - (base - tipY[i]) * 0.75f, tipX[i], tipY[i]);
                g.q(tipX[i] - side * S * 0.01f, tipY[i] + (vy - tipY[i]) * 0.4f, vx, vy);
                px = vx;
                py = vy;
            }
            g.line(2.2f);
            for (int i = 0; i < n; i++) {
                int drops = 1 + k.randInt(3);
                for (int d = 0; d < drops; d++) {
                    float dx = side * g.r(0.2f, 1f);
                    float dy = -g.r(0.6f, 1.4f);
                    float dist = S * g.r(0.03f, 0.12f);
                    float rr = S * g.r(0.012f, 0.03f);
                    float x = tipX[i] + dx * dist;
                    float y = tipY[i] + dy * dist * vs;
                    if (nearHead(hs, x, y, rr + S * 0.04f)) {
                        continue;
                    }
                    dropP(g, x, y, rr, dx, dy);
                    g.shape(water, 1.6f);
                    g.ovalP(x - rr * 0.3f, y - rr * 0.3f, rr * 0.35f, rr * 0.35f);
                    g.cfill(a(WHITE, 220));
                }
            }
        }
        // foam boiling at the base, one outline round all of it
        int puffs = 8;
        float[] fx = new float[puffs];
        float[] fy = new float[puffs];
        float[] fr = new float[puffs];
        float px0 = cx - S * 0.74f;
        for (int i = 0; i < puffs; i++) {
            fr[i] = S * g.r(0.035f, 0.1f);
            px0 += fr[i] * g.r(0.9f, 1.6f);
            fx[i] = px0;
            px0 += fr[i] * g.r(0.6f, 1.3f);
            fy[i] = base - fr[i] * g.r(0.1f, 0.55f);
        }
        for (int i = 0; i < puffs; i++) {
            g.ovalP(fx[i], fy[i], fr[i] * 1.25f, fr[i]);
            g.line(2.4f);
        }
        for (int i = 0; i < puffs; i++) {
            g.ovalP(fx[i], fy[i], fr[i] * 1.25f, fr[i]);
            g.fill(foam);
        }
        for (int i = 0; i < puffs; i++) {
            g.ovalP(fx[i] + fr[i] * 0.2f, fy[i] + fr[i] * 0.35f, fr[i] * 0.9f, fr[i] * 0.55f);
            g.cfill(a(waterDk, 120));
        }
    }

    private static void star4P(G g, float cx, float cy, float r, float rot) {
        float t = r * 0.2f;
        double ar = Math.toRadians(rot);
        float c = (float) Math.cos(ar);
        float s = (float) Math.sin(ar);
        float[][] p = {{0, -r}, {t, -t}, {r, 0}, {t, t}, {0, r}, {-t, t}, {-r, 0}, {-t, -t}};
        g.b();
        g.m(cx + p[0][0] * c - p[0][1] * s, cy + p[0][0] * s + p[0][1] * c);
        for (int i = 0; i < 8; i += 2) {
            float[] ctl = p[i + 1];
            float[] nx = p[(i + 2) % 8];
            g.q(cx + ctl[0] * c - ctl[1] * s, cy + ctl[0] * s + ctl[1] * c,
                    cx + nx[0] * c - nx[1] * s, cy + nx[0] * s + nx[1] * c);
        }
        g.z();
    }

    /** Twinkles of uneven size, clustered about the action and kept off faces. */
    private static void sparkle(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float[] fc = focus(k, hs);
        float u = k.u;
        int n = 15;
        for (int i = 0; i < n; i++) {
            boolean big = i < 3;
            float rr = u * (big ? g.r(18f, 28f) : g.r(6f, 15f));
            float spread = k.rand();
            float an = g.r(0f, 6.283f);
            float x = fc[0] + (float) Math.cos(an) * k.w * 0.38f * (0.25f + spread);
            float y = fc[1] - k.h * 0.08f + (float) Math.sin(an) * k.h * 0.42f * (0.25f + spread);
            float rot = g.r(-12f, 12f);
            boolean companion = k.rand() < 0.4f;
            if (x < rr || x > k.w - rr || y < rr || y > k.h - rr || nearHead(hs, x, y, rr)) {
                continue;
            }
            g.glow(x, y, rr * 1.2f, 0xFFFFF1A8, 3, 40);
            star4P(g, x, y, rr, rot);
            g.shape(0xFFFFF7C8, big ? 1.6f : 1.2f);
            if (companion) {
                star4P(g, x + rr * 0.95f, y - rr * 0.8f, rr * 0.38f, rot + 45f);
                g.shape(0xFFFFFFFF, 1f);
            }
        }
        for (int i = 0; i < 9; i++) {
            float x = fc[0] + g.r(-0.45f, 0.45f) * k.w;
            float y = fc[1] + g.r(-0.5f, 0.3f) * k.h;
            float rr = u * g.r(1.6f, 3.4f);
            if (x < 0 || x > k.w || y < 0 || y > k.h || nearHead(hs, x, y, rr)) {
                continue;
            }
            g.ovalP(x, y, rr, rr);
            g.shape(0xFFFFF7C8, 0.9f);
        }
    }

    /** A colour that only takes part of the time-of-day tint: pale things stay pale after dark. */
    private static int soft(ComicInk k, int c, float tint) {
        return ComicInk.mix(c, k.lit(c), tint);
    }

    /**
     * Smoke: pale puffs rising from the panel's edges, and from a clear gap in the middle when
     * nobody stands there. Shaded underneath, lighter on top, thinning into wisps that have no
     * outline, so it reads as vapour rather than rock. It stays pale at night and never covers a face.
     */
    private static void smoke(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        List<float[]> boxes = bodies(k, hs);
        float base = Math.min(k.groundY(), k.h * 1.02f);
        int shade = soft(k, 0xFFB8C0CA, 0.4f);
        int body = soft(k, 0xFFD9DEE4, 0.32f);
        int top = soft(k, 0xFFFBFCFD, 0.22f);
        int clusters = 3;
        int per = 8;
        int wisps = 2;
        int n = clusters * per;
        float[] px = new float[n];
        float[] py = new float[n];
        float[] pr = new float[n];
        boolean[] on = new boolean[n];
        for (int c = 0; c < clusters; c++) {
            float cx = c == 0 ? k.w * g.r(0.02f, 0.13f) : c == 2 ? k.w * g.r(0.87f, 0.98f) : k.w * g.r(0.36f, 0.64f);
            float tall = k.h * g.r(0.17f, 0.3f);
            float phase = g.r(0f, 6.283f);
            float lean = c == 0 ? -1f : c == 2 ? 1f : (k.rand() < 0.5f ? -1f : 1f);
            float drift = lean * g.r(0.02f, 0.06f) * k.w;
            boolean clear = true;
            if (c == 1) {
                for (float[] b : boxes) {
                    if (cx > b[0] - k.h * 0.14f && cx < b[2] + k.h * 0.14f) {
                        clear = false;
                    }
                }
            }
            for (int i = 0; i < per; i++) {
                int j = c * per + i;
                float t = i < 3 ? 0f : (i - 2f) / (per - 3f);
                float spread = i < 3 ? (i - 1f) * k.h * g.r(0.07f, 0.1f) : 0f;
                pr[j] = k.h * (0.07f - 0.035f * t) * g.r(0.8f, 1.2f);
                px[j] = cx + spread + drift * t + (float) Math.sin(phase + t * 4f) * k.w * 0.02f;
                py[j] = base - k.h * 0.025f - t * tall + g.r(-0.015f, 0.015f) * k.h;
                boolean face = false;
                for (float[] hd : hs) {
                    float dx = px[j] - hd[0];
                    float dy = py[j] - hd[1];
                    float rr = pr[j] + hd[2] * 1.6f;
                    if (dx * dx + dy * dy < rr * rr) {
                        face = true;
                    }
                }
                on[j] = clear && !face;
            }
        }
        // the body of each column: one outline round all of it, shaded underneath, lit on top
        for (int i = 0; i < n; i++) {
            if (on[i] && i % per < per - wisps) {
                g.ovalP(px[i], py[i], pr[i] * 1.1f, pr[i]);
                g.line(2f);
            }
        }
        for (int i = 0; i < n; i++) {
            if (on[i] && i % per < per - wisps) {
                g.ovalP(px[i], py[i], pr[i] * 1.1f, pr[i]);
                g.fill(shade);
            }
        }
        for (int i = 0; i < n; i++) {
            if (on[i] && i % per < per - wisps) {
                g.ovalP(px[i] - pr[i] * 0.1f, py[i] - pr[i] * 0.16f, pr[i] * 0.92f, pr[i] * 0.8f);
                g.cfill(body);
            }
        }
        for (int i = 0; i < n; i++) {
            if (on[i] && i % per < per - wisps) {
                g.ovalP(px[i] - pr[i] * 0.22f, py[i] - pr[i] * 0.38f, pr[i] * 0.62f, pr[i] * 0.44f);
                g.cfill(top);
            }
        }
        // a curl here and there, drawn thin and broken
        for (int i = 0; i < n; i += 3) {
            if (on[i] && i % per < per - wisps) {
                g.b();
                g.arc(px[i], py[i], pr[i] * 0.7f, pr[i] * 0.62f, 200f, 290f, true);
                g.line(0.8f);
            }
        }
        // the top of each column thins out: soft puffs with no outline
        for (int i = 0; i < n; i++) {
            if (on[i] && i % per >= per - wisps) {
                g.ovalP(px[i], py[i], pr[i] * 1.15f, pr[i] * 0.95f);
                g.cfill(a(body, 150));
                g.ovalP(px[i] - pr[i] * 0.2f, py[i] - pr[i] * 0.3f, pr[i] * 0.6f, pr[i] * 0.45f);
                g.cfill(a(top, 170));
                g.b();
                g.arc(px[i], py[i], pr[i] * 1.12f, pr[i] * 0.92f, 190f, 250f, true);
                g.line(0.7f);
            }
        }
    }

    /** Tremble marks beside every figure and rumble zigzags along the ground. */
    private static void shake(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float u = k.u;
        if (hs.isEmpty()) {
            // nobody to tremble: the whole panel does, with marks along both edges
            for (int side = -1; side <= 1; side += 2) {
                int groups = 2 + k.randInt(2);
                for (int gi = 0; gi < groups; gi++) {
                    float cy = k.h * (0.15f + 0.6f * (gi + g.r(0.1f, 0.9f)) / groups);
                    float len = k.h * g.r(0.07f, 0.12f);
                    float x0 = side < 0 ? k.w * g.r(0.02f, 0.05f) : k.w * g.r(0.95f, 0.98f);
                    for (int i = 0; i < 3; i++) {
                        float cx = x0 - side * i * u * g.r(7f, 10f);
                        float l = len * (1f - i * 0.22f);
                        g.b();
                        g.m(cx, cy - l / 2f);
                        g.q(cx - side * u * 6f, cy, cx, cy + l / 2f);
                        g.line(g.r(2.2f, 3f));
                    }
                }
            }
        }
        for (float[] hd : hs) {
            float r = hd[2];
            for (int side = -1; side <= 1; side += 2) {
                int marks = 2 + k.randInt(2);
                float d = r * g.r(1.45f, 1.7f);
                for (int i = 0; i < marks; i++) {
                    float cy = hd[1] + g.r(-0.3f, 0.5f) * r;
                    float len = r * g.r(0.6f, 1.0f);
                    float cx = hd[0] + side * d;
                    g.b();
                    g.m(cx, cy - len / 2f);
                    g.q(cx + side * r * 0.22f, cy, cx, cy + len / 2f);
                    g.line(g.r(2.2f, 3.2f));
                    d += r * g.r(0.25f, 0.4f);
                }
                float by = hd[1] + r * g.r(2.6f, 3.4f);
                float bx = hd[0] + side * r * g.r(2.2f, 2.8f);
                if (by < k.h) {
                    for (int i = 0; i < 2; i++) {
                        float o = i * r * 0.35f;
                        g.b();
                        g.m(bx + side * o, by - r * 0.5f);
                        g.q(bx + side * (o + r * 0.2f), by, bx + side * o, by + r * 0.5f);
                        g.line(1.8f);
                    }
                }
            }
        }
        if (k.groundY() < k.h) {
            float gy = k.groundY();
            float x = k.w * g.r(0.02f, 0.1f);
            while (x < k.w * 0.95f) {
                float len = k.w * g.r(0.04f, 0.09f);
                int zig = 3 + k.randInt(3);
                float amp = u * g.r(2.5f, 4.5f);
                float yy = gy + u * g.r(2f, 9f);
                g.b();
                g.m(x, yy);
                for (int i = 1; i <= zig; i++) {
                    g.l(x + len * i / zig, yy + ((i & 1) == 0 ? -amp : amp));
                }
                g.line(1.6f);
                x += len + k.w * g.r(0.06f, 0.2f);
            }
            for (int i = 0; i < 6; i++) {
                float sx = k.w * g.r(0.05f, 0.95f);
                float sy = gy - k.h * g.r(0.02f, 0.12f);
                float sr = u * g.r(2f, 4f);
                if (!nearHead(hs, sx, sy, sr)) {
                    g.ovalP(sx, sy, sr * 1.2f, sr);
                    g.shape(k.lit(0xFFA89F94), 1f);
                }
            }
        }
    }

    /** A colour-only light: a soft glow about the action and a few faint rays. */
    private static void glowFx(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float[] fc = focus(k, hs);
        float cx = fc[0];
        float cy = fc[1] - k.h * 0.05f;
        // a light that lands on a face washes it out: put it beside the head instead
        for (float[] hd : hs) {
            if (Math.abs(cx - hd[0]) < hd[2] * 1.6f && Math.abs(cy - hd[1]) < hd[2] * 2.4f) {
                cx = hd[0] < k.w * 0.5f ? hd[0] + hd[2] * 2.4f : hd[0] - hd[2] * 2.4f;
                cy = hd[1];
            }
        }
        float core = k.h * 0.26f;
        for (float[] hd : hs) {
            float d = (float) Math.hypot(cx - hd[0], cy - hd[1]) - hd[2] * 1.15f;
            core = Math.min(core, Math.max(k.h * 0.08f, d));
        }
        boolean dark = !"day".equals(k.time);
        int warm = dark ? 0xFFFFD36A : 0xFFFFE6A0;
        int rays = 7;
        for (int i = 0; i < rays; i++) {
            float an = (i + g.r(-0.35f, 0.35f)) * (float) (Math.PI * 2 / rays);
            float half = g.r(0.04f, 0.11f);
            float len = k.h * g.r(0.7f, 1.1f);
            g.b();
            g.m(cx, cy);
            g.l(cx + (float) Math.cos(an - half) * len, cy + (float) Math.sin(an - half) * len);
            g.l(cx + (float) Math.cos(an + half) * len, cy + (float) Math.sin(an + half) * len);
            g.z();
            g.cfill(a(warm, dark ? 14 : 20));
        }
        g.glow(cx, cy, k.h * 0.75f, warm, 4, dark ? 17 : 25);
        g.glow(cx, cy, core, dark ? 0xFFFFEBB0 : 0xFFFFF6D8, 3, dark ? 18 : 21);
    }

    private static final int[] CONFETTI = {0xFFF0B132, 0xFF35D0BA, 0xFF3A6FD8, 0xFFE8483B, 0xFF9B6BD9,
            0xFF7ED957, 0xFFFF8FB8, 0xFFFFFFFF};

    /** Confetti: chips, curls and dots in party colours, thicker toward the top, never on faces. */
    private static void confetti(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float u = k.u;
        for (int i = 0; i < 3; i++) {
            float sx = k.w * g.r(0.05f, 0.95f);
            float len = k.h * g.r(0.14f, 0.3f);
            int col = CONFETTI[k.randInt(CONFETTI.length)];
            float amp = u * g.r(5f, 10f);
            int nn = 14;
            float[] xs = new float[nn];
            float[] ys = new float[nn];
            for (int j = 0; j < nn; j++) {
                float t = j / (nn - 1f);
                xs[j] = sx + (float) Math.sin(t * 9f) * amp * (0.4f + t);
                ys[j] = -u * 2f + t * len;
            }
            if (nearHead(hs, xs[nn - 1], ys[nn - 1], amp)) {
                continue;
            }
            ribbonP(g, xs, ys, u * 2.6f, u * 2.6f);
            g.shape(col, 0.9f);
        }
        int n = 84;
        for (int i = 0; i < n; i++) {
            float x = k.w * k.rand();
            float y = k.h * (float) Math.pow(k.rand(), 1.35) - u * 4f;
            int col = CONFETTI[k.randInt(CONFETTI.length)];
            int kind = k.randInt(10);
            float s = u * g.r(3.5f, 7.5f);
            float rot = g.r(0f, 6.283f);
            if (nearHead(hs, x, y, s * 2f)) {
                continue;
            }
            float c = (float) Math.cos(rot);
            float sn = (float) Math.sin(rot);
            if (kind < 6) {
                float hw = s;
                float hh = s * 0.45f;
                g.polyP(x - hw * c + hh * sn, y - hw * sn - hh * c, x + hw * c + hh * sn, y + hw * sn - hh * c,
                        x + hw * c - hh * sn, y + hw * sn + hh * c, x - hw * c - hh * sn, y - hw * sn + hh * c);
                g.shape(col, 0.8f);
            } else if (kind < 8) {
                float[] xs = new float[6];
                float[] ys = new float[6];
                for (int j = 0; j < 6; j++) {
                    float t = (j / 5f - 0.5f) * s * 3f;
                    float wob = (float) Math.sin(j * 1.6f) * s * 0.5f;
                    xs[j] = x + t * c - wob * sn;
                    ys[j] = y + t * sn + wob * c;
                }
                ribbonP(g, xs, ys, u * 1.6f, u * 1.6f);
                g.shape(col, 0.8f);
            } else {
                g.ovalP(x, y, s * 0.55f, s * 0.55f);
                g.shape(col, 0.8f);
            }
        }
    }

    /** A ribbon of varying width along a polyline. */
    private static void ribbonP(G g, float[] xs, float[] ys, float w0, float w1) {
        int n = xs.length;
        float[] lx = new float[n];
        float[] ly = new float[n];
        float[] rx = new float[n];
        float[] ry = new float[n];
        for (int i = 0; i < n; i++) {
            int a0 = Math.max(0, i - 1);
            int a1 = Math.min(n - 1, i + 1);
            float dx = xs[a1] - xs[a0];
            float dy = ys[a1] - ys[a0];
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 1e-4f) {
                len = 1e-4f;
            }
            float t = n == 1 ? 0f : i / (n - 1f);
            float ww;
            if (w0 == w1) {
                ww = w0 / 2f;
            } else {
                float bell = (float) Math.sin(Math.PI * Math.min(1f, t * 1.4f));
                ww = (w0 + (w1 - w0) * t) / 2f * Math.max(0.15f, bell);
            }
            lx[i] = xs[i] - dy / len * ww;
            ly[i] = ys[i] + dx / len * ww;
            rx[i] = xs[i] + dy / len * ww;
            ry[i] = ys[i] - dx / len * ww;
        }
        g.b();
        g.m(lx[0], ly[0]);
        for (int i = 1; i < n; i++) {
            g.l(lx[i], ly[i]);
        }
        for (int i = n - 1; i >= 0; i--) {
            g.l(rx[i], ry[i]);
        }
        g.z();
    }

    /** Bubbles rising: a stream from each head and from the bottom, plus strays. */
    private static void bubbles(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float u = k.u;
        List<float[]> sources = new ArrayList<>();
        for (float[] hd : hs) {
            sources.add(new float[]{hd[0] + hd[2] * 0.5f, hd[1] - hd[2] * 1.5f, 0.7f});
        }
        int floorStreams = 2 + k.randInt(2);
        for (int i = 0; i < floorStreams; i++) {
            sources.add(new float[]{k.w * g.r(0.06f, 0.94f), k.h * 1.02f, 1.2f});
        }
        for (float[] src : sources) {
            float x = src[0];
            float y = src[1];
            float rr = u * g.r(2.5f, 4f) * src[2];
            int n = 5 + k.randInt(4);
            for (int i = 0; i < n && y > -rr; i++) {
                x += u * g.r(-9f, 9f);
                y -= rr * 2.2f + u * g.r(4f, 18f);
                rr *= g.r(1.05f, 1.22f);
                if (!nearHead(hs, x, y, rr) && !onBody(k, hs, x, y, rr)) {
                    bubble(g, x, y, rr);
                }
            }
        }
        for (int i = 0; i < 7; i++) {
            float x = k.w * g.r(0.03f, 0.97f);
            float y = k.h * g.r(0.05f, 0.9f);
            float rr = u * g.r(2f, 7f);
            if (!nearHead(hs, x, y, rr) && !onBody(k, hs, x, y, rr)) {
                bubble(g, x, y, rr);
            }
        }
    }

    private static void bubble(G g, float x, float y, float r) {
        g.ovalP(x, y, r, r);
        g.cfill(a(0xFFE6F7FF, 90));
        g.line(Math.max(0.8f, Math.min(1.6f, r / g.k.u * 0.25f)));
        g.b();
        g.arc(x, y, r * 0.62f, r * 0.62f, 200f, 260f, true);
        g.cline(Math.max(0.8f, r / g.k.u * 0.22f), a(WHITE, 240));
        g.ovalP(x + r * 0.35f, y + r * 0.3f, r * 0.12f, r * 0.12f);
        g.cfill(a(WHITE, 200));
    }

    /** Embers drifting up: hot specks and short curling streaks, colour-only light. */
    private static void embers(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float u = k.u;
        int[] hot = {0xFFFFF0A0, 0xFFFFC34A, 0xFFFF8A2E, 0xFFFF5A2E};
        int n = 60;
        for (int i = 0; i < n; i++) {
            float x = k.w * k.rand();
            float y = k.h * (1f - (float) Math.pow(k.rand(), 1.5) * 0.9f);
            float len = u * g.r(6f, 22f);
            float bend = g.r(-1f, 1f);
            float th = u * g.r(1.6f, 3.8f);
            int col = hot[k.randInt(hot.length)];
            boolean spark = k.rand() < 0.15f;
            if (nearHead(hs, x, y, len)) {
                continue;
            }
            g.glow(x, y, th * 4f, col, 2, 40);
            g.b();
            g.m(x, y);
            g.q(x + bend * len * 0.5f, y + len * 0.5f, x + bend * len * 0.2f, y + len);
            g.cline(th * 0.8f, a(col, 170));
            g.ovalP(x, y, th * 0.8f, th * 0.8f);
            g.cfill(col);
            if (spark) {
                star4P(g, x, y, th * 3.4f, g.r(0f, 45f));
                g.shape(0xFFFFE27A, 0.8f);
            } else {
                g.r(0f, 1f);
            }
        }
    }

    /** Gusts: long tapered strokes that curl at the downwind end, with leaves tumbling along. */
    private static void wind(G g) {
        ComicInk k = g.k;
        List<float[]> hs = heads(k);
        float u = k.u;
        int gusts = 5;
        List<float[]> boxes = bodies(k, hs);
        List<float[]> placed = new ArrayList<>();
        for (int i = 0; i < gusts; i++) {
            float amp = u * g.r(6f, 16f);
            float curlR = u * g.r(8f, 15f);
            float wmax = u * g.r(4.5f, 7.5f);
            float phase = g.r(0f, 6.283f);
            float margin = amp + curlR * 2f + wmax;
            List<float[]> grown = new ArrayList<>();
            for (float[] b : boxes) {
                grown.add(new float[]{b[0], b[1] - margin, b[2], b[3] + margin});
            }
            float bestY = -1f;
            float bx0 = 0f;
            float bx1 = 0f;
            for (int t = 0; t < 5; t++) {
                float y = k.h * g.r(0.06f, 0.9f);
                float lenF = g.r(0.28f, 0.5f);
                float at = k.rand();
                if (bestY >= 0) {
                    continue;
                }
                boolean free = true;
                for (float[] p : placed) {
                    if (Math.abs(p[0] - y) < k.h * 0.08f) {
                        free = false;
                    }
                }
                if (!free) {
                    continue;
                }
                float[] best = null;
                for (float[] sp : freeSpans(y, -k.w * 0.03f, k.w * 1.03f, grown, u * 12f)) {
                    if (best == null || sp[1] - sp[0] > best[1] - best[0]) {
                        best = sp;
                    }
                }
                if (best == null || best[1] - best[0] < k.w * 0.12f + curlR * 2f) {
                    continue;
                }
                float room = best[1] - best[0] - curlR * 2f;
                float len = Math.min(room, k.w * lenF);
                bestY = y;
                bx0 = best[0] + (room - len) * at;
                bx1 = bx0 + len;
            }
            if (bestY < 0) {
                continue;
            }
            placed.add(new float[]{bestY});
            int nMain = 20;
            int nCurl = 16;
            float[] xs = new float[nMain + nCurl];
            float[] ys = new float[nMain + nCurl];
            for (int j = 0; j < nMain; j++) {
                float t = j / (nMain - 1f);
                xs[j] = bx0 + (bx1 - bx0) * t;
                ys[j] = bestY + (float) Math.sin(phase + t * 3.4f) * amp;
            }
            float ex = xs[nMain - 1];
            float ey = ys[nMain - 1];
            float ccx = ex;
            float ccy = ey - curlR;
            for (int j = 0; j < nCurl; j++) {
                float t = (j + 1f) / nCurl;
                double an = Math.PI / 2 - t * Math.PI * 1.7;
                float rr = curlR * (1f - t * 0.55f);
                xs[nMain + j] = ccx + (float) Math.cos(an) * rr;
                ys[nMain + j] = ccy + (float) Math.sin(an) * rr;
            }
            ribbonP(g, xs, ys, wmax, wmax * 0.25f);
            g.shape(a(WHITE, 235), 1f);
        }
        int[] leaves = {0xFF6FB84A, 0xFFE89A3A, 0xFFD9C24A};
        for (int i = 0; i < 4; i++) {
            float x = k.w * g.r(0.1f, 0.95f);
            float y = k.h * g.r(0.1f, 0.85f);
            float s = u * g.r(8f, 13f);
            float rot = g.r(0f, 6.283f);
            int col = leaves[k.randInt(leaves.length)];
            if (nearHead(hs, x, y, s * 2f)) {
                continue;
            }
            float c = (float) Math.cos(rot);
            float sn = (float) Math.sin(rot);
            g.b();
            g.m(x - s * c, y - s * sn);
            g.q(x - s * 0.5f * sn * 1.2f, y + s * 0.5f * c * 1.2f, x + s * c, y + s * sn);
            g.q(x + s * 0.5f * sn * 1.2f, y - s * 0.5f * c * 1.2f, x - s * c, y - s * sn);
            g.z();
            g.shape(k.lit(col), 1f);
            g.seg(x - s * c * 0.8f, y - s * sn * 0.8f, x + s * c * 0.7f, y + s * sn * 0.7f, 0.6f);
        }
    }
}
