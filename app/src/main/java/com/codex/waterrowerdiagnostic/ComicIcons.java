package com.codex.waterrowerdiagnostic;

/**
 * News pictures for COMICS: bold flat icons ({@link ComicVocab#ICONS}), never people. Each icon is
 * drawn on a 100-unit grid centred on (cx, cy) - x and y run -50..50 - through {@link G}, which maps
 * the grid to pixels and can rotate and scale parts of it. Everything is painted with the ComicInk
 * helpers, so the PENCIL, INK and COLOUR passes line up; icons use no randomness at all, and the
 * panel's background takes its jitter from {@link ComicInk#rand()} in the same order every pass.
 */
final class ComicIcons {

    private ComicIcons() {
    }

    /* ---------------------------------------------------------------- colours */

    private static final int WHITE = 0xFFFFFFFF;
    private static final int OFFWHITE = 0xFFF6F4EE;
    private static final int CREAM = 0xFFFFF1CF;
    private static final int YELLOW = 0xFFFFD43B;
    private static final int GOLD = 0xFFF2B233;
    private static final int ORANGE = 0xFFFF8A2B;
    private static final int RED = 0xFFE63B32;
    private static final int PINK = 0xFFFF94B0;
    private static final int BLUE = 0xFF2F7DE1;
    private static final int SKY = 0xFF86D3FF;
    private static final int NAVY = 0xFF233766;
    private static final int GREEN = 0xFF2DB35F;
    private static final int LEAF = 0xFF8BD444;
    private static final int TEAL = 0xFF20B2A3;
    private static final int PURPLE = 0xFF8B5BE0;
    private static final int GREY = 0xFFC6CDD7;
    private static final int STEEL = 0xFF7D8A9C;
    private static final int DARK = 0xFF22252E;
    private static final int BROWN = 0xFF8D5631;
    private static final int TAN = 0xFFE3B676;
    private static final int SILVER = 0xFFDDE3EA;
    private static final int SLATE = 0xFF6E7B90;
    private static final int GLINT = 0xC8FFFFFF;
    private static final int SHADOW = 0x2E000000;

    /** Line weights in units: silhouettes, inner parts, fine detail. */
    private static final float OUT = 4.2f;
    private static final float IN = 2.6f;
    private static final float FINE = 1.6f;

    /* ---------------------------------------------------------------- the panel */

    /**
     * The whole panel for scene "icon": a {@code tint}ed background (0 = the issue accent) and the
     * icon centred at (0.22w, 0.42h), fitting a 0.56h square. The lettering goes around it: a
     * kicker tag top-left above the icon, the caption in the right-hand column from x = 0.46w,
     * and a headline banner across the bottom ~28% - keep those areas calm.
     */
    static void panel(ComicInk ink, String icon, int tint) {
        int bg = tint != 0 ? tint : ink.accent;
        float w = ink.w;
        float h = ink.h;
        float u = ink.u;
        float cx = w * 0.22f;
        float cy = h * 0.42f;
        float size = h * 0.56f;

        // Ground: colour only, so the pencil and ink passes stay on clean paper.
        ink.begin();
        ink.moveTo(-2, -2);
        ink.lineTo(w + 2, -2);
        ink.lineTo(w + 2, h + 2);
        ink.lineTo(-2, h + 2);
        ink.close();
        ink.colourFill(bg);

        // Sunburst wedges from the icon: long to the left, short toward the words on the right.
        int wedges = 26;
        ink.begin();
        for (int i = 0; i < wedges; i += 2) {
            double a0 = (i + ink.rand(-0.25f, 0.25f)) * Math.PI * 2 / wedges;
            double a1 = (i + 1 + ink.rand(-0.2f, 0.2f)) * Math.PI * 2 / wedges;
            double mid = (a0 + a1) / 2;
            float t = smooth(-0.15f, 0.75f, (float) Math.cos(mid));
            float reach = w * (1.15f - 0.83f * t);
            ink.moveTo(cx, cy);
            ink.lineTo(cx + (float) Math.cos(a0) * reach, cy + (float) Math.sin(a0) * reach);
            ink.lineTo(cx + (float) Math.cos(a1) * reach, cy + (float) Math.sin(a1) * reach);
            ink.close();
        }
        ink.colourFill(ComicInk.withAlpha(0xFFFFFFFF, 0x24));

        // Halftone that fades out before the caption column.
        int dotC = ComicInk.mix(bg, 0xFF000000, 0.2f);
        float sp = 8.5f;
        float band = sp * u * 3;
        for (int k = 0; k < 7; k++) {
            float l = k * band;
            float r = l + band;
            float rad = 2.5f - k * 0.33f;
            if (l > w * 0.47f || rad < 0.5f) {
                break;
            }
            ink.dots(l, 0, Math.min(r, w * 0.47f) - u, h, dotC, sp, rad);
        }

        // The badge: a jagged comic burst in a pale version of the tint, with a hard shadow.
        int spikes = 17;
        float rOut = size * 0.66f;
        float rIn = size * 0.55f;
        float[] px = new float[spikes * 2];
        float[] py = new float[spikes * 2];
        for (int i = 0; i < spikes * 2; i++) {
            double a = (i + ink.rand(-0.2f, 0.2f)) * Math.PI / spikes - Math.PI / 2;
            float r = (i % 2 == 0) ? rOut * ink.rand(0.9f, 1.07f) : rIn * ink.rand(0.96f, 1.02f);
            px[i] = cx + (float) Math.cos(a) * r;
            py[i] = cy + (float) Math.sin(a) * r * 0.96f;
        }
        float sx = 6 * u;
        float sy = 7 * u;
        ink.begin();
        ink.moveTo(px[0] + sx, py[0] + sy);
        for (int i = 1; i < px.length; i++) {
            ink.lineTo(px[i] + sx, py[i] + sy);
        }
        ink.close();
        ink.colourFill(ComicInk.mix(bg, 0xFF000000, 0.38f));
        ink.begin();
        ink.moveTo(px[0], py[0]);
        for (int i = 1; i < px.length; i++) {
            ink.lineTo(px[i], py[i]);
        }
        ink.close();
        ink.shape(ComicInk.mix(bg, 0xFFFFFFFF, 0.8f), 3.4f);

        // Emanata: a few ink dashes flying off the burst, on the left side only.
        ink.begin();
        for (int i = 0; i < 9; i++) {
            double a = Math.toRadians(ink.rand(112, 248));
            float r0 = rOut * ink.rand(1.1f, 1.2f);
            float r1 = r0 + size * ink.rand(0.07f, 0.16f);
            ink.moveTo(cx + (float) Math.cos(a) * r0, cy + (float) Math.sin(a) * r0);
            ink.lineTo(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1);
        }
        ink.lineOnly(2.2f);

        G g = new G(ink, cx, cy, size);
        icon = icon == null ? "" : icon;
        extras(g, icon, false);
        draw(ink, icon, cx, cy, size);
        extras(g, icon, true);
    }

    private static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** Small supporting marks around the icon in the panel: stars by a rocket, lines by a train. */
    private static void extras(G g, String icon, boolean front) {
        switch (icon) {
            case "rocket":
                if (!front) {
                    puffs(g, -46, 40, 1f);
                } else {
                    sparkle(g, 40, -44, 7, WHITE);
                    sparkle(g, -38, -40, 5, YELLOW);
                    sparkle(g, 52, -10, 4, WHITE);
                }
                break;
            case "satellite":
            case "telescope":
            case "planet":
            case "moon":
                if (front) {
                    sparkle(g, 44, -42, 6, WHITE);
                    sparkle(g, -44, -36, 4.5f, YELLOW);
                    sparkle(g, -48, 34, 4, WHITE);
                    if (icon.equals("satellite")) {
                        signal(g, 38, 30, -30);
                    }
                }
                break;
            case "plane":
            case "train":
            case "car":
            case "ball":
                if (!front) {
                    motion(g, icon.equals("plane") ? -20 : 0);
                }
                break;
            case "chart-down":
                if (front) {
                    g.b();
                    g.m(50, -30);
                    g.l(50, -16);
                    g.m(57, -22);
                    g.l(57, -12);
                    g.line(IN);
                }
                break;
            case "chart-up":
            case "trophy":
            case "medal":
            case "coin":
                if (front) {
                    sparkle(g, 44, -40, 6.5f, WHITE);
                    sparkle(g, -46, -30, 4.5f, YELLOW);
                    sparkle(g, 50, 6, 4, WHITE);
                }
                break;
            case "heart":
                if (front) {
                    littleHeart(g, 44, -40, 0.24f);
                    littleHeart(g, -46, -30, 0.18f);
                }
                break;
            case "music":
                if (front) {
                    sparkle(g, 46, 30, 5, WHITE);
                    sparkle(g, -48, -34, 4, YELLOW);
                }
                break;
            case "water":
            case "wave":
                if (front) {
                    g.circ(-44, -30, 3.2f, WHITE, FINE);
                    g.circ(-50, -18, 2.2f, WHITE, FINE);
                    g.circ(48, -36, 2.6f, WHITE, FINE);
                }
                break;
            case "fire":
            case "volcano":
                if (front) {
                    g.circ(-40, -36, 2.6f, YELLOW, FINE);
                    g.circ(44, -40, 2.2f, ORANGE, FINE);
                    g.circ(48, -20, 1.8f, YELLOW, FINE);
                }
                break;
            case "gavel":
                if (front) {
                    impact(g, -30, 24);
                }
                break;
            case "wind":
                break;
            default:
                if (front) {
                    sparkle(g, 46, -40, 5.5f, WHITE);
                    sparkle(g, -46, -36, 4, YELLOW);
                }
        }
    }

    private static void sparkle(G g, float x, float y, float r, int fill) {
        g.b();
        g.starSub(x, y, r, r * 0.34f, 4, -90);
        g.paint(fill, FINE);
    }

    private static void littleHeart(G g, float x, float y, float s) {
        g.push(x, y, -12, s);
        g.b();
        heartSub(g, x, y);
        g.paint(PINK, IN);
        g.pop();
    }

    private static void puffs(G g, final float x, final float y, float s) {
        g.union(0xFFEEF0F4, IN,
                () -> g.circSub(x, y, 7 * s),
                () -> g.circSub(x + 9 * s, y + 3 * s, 6 * s),
                () -> g.circSub(x - 6 * s, y - 7 * s, 5 * s));
    }

    private static void motion(G g, float lift) {
        g.b();
        g.m(-62, -14 + lift);
        g.l(-44, -14 + lift);
        g.m(-66, 0 + lift);
        g.l(-46, 0 + lift);
        g.m(-60, 14 + lift);
        g.l(-48, 14 + lift);
        g.line(IN);
    }

    private static void signal(G g, float x, float y, float deg) {
        g.b();
        g.arc(x, y, 6, 6, deg - 40, deg + 40, true);
        g.arc(x, y, 12, 12, deg - 40, deg + 40, true);
        g.line(IN);
    }

    private static void impact(G g, float x, float y) {
        g.b();
        g.m(x - 6, y - 4);
        g.l(x - 14, y - 10);
        g.m(x - 8, y + 4);
        g.l(x - 17, y + 4);
        g.m(x - 4, y - 10);
        g.l(x - 6, y - 18);
        g.line(IN);
    }

    /* ---------------------------------------------------------------- one icon */

    /** One icon centred at (cx, cy), fitting a {@code size} square. */
    static void draw(ComicInk ink, String icon, float cx, float cy, float size) {
        G g = new G(ink, cx, cy, size);
        switch (icon == null ? "" : icon) {
            case "rocket": rocket(g); break;
            case "satellite": satellite(g); break;
            case "planet": planet(g); break;
            case "moon": moon(g); break;
            case "telescope": telescope(g); break;
            case "globe": globe(g); break;
            case "chip": chip(g); break;
            case "phone": phone(g); break;
            case "robot": robot(g); break;
            case "brain": brain(g); break;
            case "battery": battery(g); break;
            case "solar": solar(g); break;
            case "wind": wind(g); break;
            case "leaf": leaf(g); break;
            case "storm": storm(g); break;
            case "sun": sun(g); break;
            case "snowflake": snowflake(g); break;
            case "wave": wave(g); break;
            case "volcano": volcano(g); break;
            case "ship": ship(g); break;
            case "plane": plane(g); break;
            case "train": train(g); break;
            case "car": car(g); break;
            case "building": building(g); break;
            case "factory": factory(g); break;
            case "chart-up": chart(g, true); break;
            case "chart-down": chart(g, false); break;
            case "coin": coin(g); break;
            case "bank": bank(g); break;
            case "cart": cart(g); break;
            case "ball": ball(g); break;
            case "trophy": trophy(g); break;
            case "medal": medal(g); break;
            case "oar": oars(g); break;
            case "music": music(g); break;
            case "film": film(g); break;
            case "book": book(g); break;
            case "microscope": microscope(g); break;
            case "dna": dna(g); break;
            case "heart": heart(g); break;
            case "pill": pill(g); break;
            case "handshake": handshake(g); break;
            case "ballot": ballot(g); break;
            case "gavel": gavel(g); break;
            case "flag": flag(g); break;
            case "calendar": calendar(g); break;
            case "lightbulb": lightbulb(g); break;
            case "fire": fire(g); break;
            case "water": water(g); break;
            case "house": house(g); break;
            case "paw": paw(g); break;
            case "game": game(g); break;
            case "camera": camera(g); break;
            case "megaphone": megaphone(g); break;
            case "newspaper": newspaper(g); break;
            case "gear": gear(g); break;
            default:
                g.b();
                g.starSub(0, 0, 42, 18, 5, -90);
                g.paint(YELLOW, OUT);
        }
    }

    /* ---------------------------------------------------------------- space */

    private static void rocket(G g) {
        g.push(0, 2, 38, 1f);
        g.b();
        g.m(-10, 22);
        g.q(-18, 36, -6, 41);
        g.q(-4, 48, 0, 56);
        g.q(4, 48, 6, 41);
        g.q(18, 36, 10, 22);
        g.z();
        g.paint(ORANGE, OUT);
        g.b();
        g.m(-6, 22);
        g.q(-10, 33, 0, 47);
        g.q(10, 33, 6, 22);
        g.z();
        g.paint(YELLOW, 0);
        g.poly(RED, OUT, -11, -4, -26, 12, -27, 29, -12.5f, 18);
        g.poly(RED, OUT, 11, -4, 26, 12, 27, 29, 12.5f, 18);
        g.poly(STEEL, IN, -9, 17, 9, 17, 11, 25, -11, 25);
        rocketBody(g);
        g.paint(OFFWHITE, 0);
        g.b();
        g.m(4, -46);
        g.c(12, -36, 12.5f, -12, 9, 17);
        g.l(13, 18);
        g.c(15, -12, 15, -38, 0, -50);
        g.z();
        g.tone(0xFFD5DAE3);
        g.b();
        g.m(-12.32f, -26.2f);
        g.c(-10.46f, -36.37f, -6.75f, -44.6f, 0, -50);
        g.c(6.75f, -44.6f, 10.46f, -36.37f, 12.32f, -26.2f);
        g.q(0, -22, -12.32f, -26.2f);
        g.z();
        g.paint(RED, IN);
        rocketBody(g);
        g.line(OUT);
        g.poly(RED, IN, -2.5f, 6, 2.5f, 6, 3, 30, -3, 30);
        g.circ(0, -8, 8.5f, GREY, IN);
        g.circ(0, -8, 5.5f, SKY, IN);
        g.b();
        g.arc(0, -8, 3.4f, 3.4f, 190, 260, true);
        g.glint(1.6f, WHITE);
        g.b();
        g.m(-7, -33);
        g.q(-10.5f, -12, -9.5f, 12);
        g.glint(2.2f, 0xFFFFFFFF);
        g.pop();
    }

    private static void rocketBody(G g) {
        g.b();
        g.m(0, -50);
        g.c(15, -38, 15, -12, 13, 18);
        g.l(-13, 18);
        g.c(-15, -12, -15, -38, 0, -50);
        g.z();
    }

    private static void satellite(G g) {
        g.push(0, 0, -24, 1f);
        g.rect(-22, -2.2f, 22, 2.2f, GREY, IN);
        for (int s = -1; s <= 1; s += 2) {
            float l = s < 0 ? -49 : 20;
            float r = s < 0 ? -20 : 49;
            g.rect(l, -12, r, 12, BLUE, OUT);
            float third = (r - l) / 3f;
            g.b();
            g.m(l + third, -12);
            g.l(l + third, 12);
            g.m(l + 2 * third, -12);
            g.l(l + 2 * third, 12);
            g.m(l, 0);
            g.l(r, 0);
            g.lineC(FINE, NAVY);
            g.b();
            g.m(l + 3, 9);
            g.l(l + third + 2, -9);
            g.glint(2.4f, 0x88FFFFFF);
        }
        g.seg(0, -14, 0, -22, IN);
        g.b();
        g.m(-14, -31);
        g.q(0, -12, 14, -31);
        g.q(0, -25, -14, -31);
        g.z();
        g.paint(WHITE, IN);
        g.seg(0, -24, 0, -37, FINE);
        g.circ(0, -38, 2.6f, RED, FINE);
        g.seg(-5, 15, -9, 25, FINE);
        g.circ(-9, 26, 2.2f, RED, FINE);
        g.b();
        g.rrSub(-13, -15, 13, 15, 3);
        g.paint(GOLD, 0);
        g.b();
        g.m(3, -15);
        g.l(10, -15);
        g.q(13, -15, 13, -12);
        g.l(13, 12);
        g.q(13, 15, 10, 15);
        g.l(3, 15);
        g.z();
        g.tone(ComicInk.shade(GOLD, -0.2f));
        g.b();
        g.m(-9, -8);
        g.l(-4, -11);
        g.l(0, -6);
        g.m(-8, 7);
        g.l(-3, 3);
        g.l(1, 8);
        g.glint(1.4f, 0xAAFFFFFF);
        g.b();
        g.rrSub(-13, -15, 13, 15, 3);
        g.line(OUT);
        g.pop();
    }

    private static void planet(G g) {
        g.push(0, 0, -18, 1f);
        int ringDark = ComicInk.shade(TAN, -0.3f);
        g.b();
        g.arc(0, 0, 48, 13, 180, 360, true);
        g.arc(0, 0, 35, 8, 360, 180, false);
        g.z();
        g.paint(ringDark, OUT);
        g.b();
        g.circSub(0, 0, 27);
        g.paint(ORANGE, 0);
        g.b();
        g.m(-23.1f, -14);
        g.q(0, -10.5f, 23.1f, -14);
        g.l(26.1f, -7);
        g.q(0, -3.5f, -26.1f, -7);
        g.z();
        g.tone(ComicInk.shade(ORANGE, -0.2f));
        g.b();
        g.m(-26.7f, 4);
        g.q(0, 8, 26.7f, 4);
        g.l(25.1f, 10);
        g.q(0, 14, -25.1f, 10);
        g.z();
        g.tone(ComicInk.shade(ORANGE, 0.35f));
        g.b();
        g.crescentSub(0, 0, 27, -8, -8, 27);
        g.tone(SHADOW);
        g.b();
        g.circSub(0, 0, 27);
        g.line(OUT);
        g.b();
        g.arc(0, 0, 21, 21, 195, 245, true);
        g.glint(2.6f, GLINT);
        g.b();
        g.arc(0, 0, 48, 13, 0, 180, true);
        g.arc(0, 0, 35, 8, 180, 0, false);
        g.z();
        g.paint(TAN, OUT);
        g.b();
        g.arc(0, 0, 41.5f, 10.5f, 12, 168, true);
        g.lineC(FINE, ringDark);
        g.pop();
    }

    private static void moon(G g) {
        int body = 0xFFFFE27D;
        int crater = ComicInk.shade(body, -0.14f);
        g.b();
        g.crescentSub(-2, 2, 42, 17, -12, 33);
        g.paint(body, 0);
        g.circ(-25, -4, 5.5f, crater, IN);
        g.circ(-13, 24, 4.5f, crater, IN);
        g.circ(-32, 16, 3, crater, FINE);
        g.circ(8, 32, 3, crater, FINE);
        g.circ(-22, -22, 3, crater, FINE);
        g.b();
        g.crescentSub(-2, 2, 42, 17, -12, 33);
        g.line(OUT);
        g.b();
        g.arc(-2, 2, 36, 36, 150, 212, true);
        g.glint(2.8f, GLINT);
    }

    private static void telescope(G g) {
        g.poly(BROWN, IN, -1.5f, -2, 2.5f, -2, -19, 47, -25, 46);
        g.poly(BROWN, IN, 0, -2, 3, -2, 27, 45, 22, 47);
        g.poly(ComicInk.shade(BROWN, -0.2f), IN, -0.5f, -2, 2.5f, -2, 4.5f, 48, -0.5f, 48);
        g.seg(-12, 26, 14, 26, FINE);
        g.circ(1, -6, 5, DARK, IN);
        g.push(1, -10, -30, 1f);
        g.rect(-50, -3.5f, -40, 3.5f, STEEL, IN);
        g.b();
        g.polySub(-41, -6.5f, 12, -9.5f, 12, 9.5f, -41, 6.5f);
        g.paint(BLUE, 0);
        g.b();
        g.polySub(-41, 2, 12, 3, 12, 9.5f, -41, 6.5f);
        g.tone(ComicInk.shade(BLUE, -0.22f));
        g.b();
        g.polySub(-41, -6.5f, 12, -9.5f, 12, 9.5f, -41, 6.5f);
        g.line(OUT);
        g.rect(-16, -8, -10, 8, GOLD, IN);
        g.rr(-17, -17, 1, -11.5f, 2, GREY, IN);
        g.seg(-11, -11.5f, -11, -8, FINE);
        g.seg(-4, -11.5f, -4, -9, FINE);
        g.rr(11, -12, 30, 12, 2, RED, OUT);
        g.oval(30, 0, 3.5f, 10, SKY, IN);
        g.b();
        g.m(-34, -3.5f);
        g.l(8, -6);
        g.glint(2.2f, 0x99FFFFFF);
        g.pop();
    }

    private static void globe(G g) {
        float cy = -6;
        g.rr(-21, 40, 21, 47, 3, BROWN, OUT);
        g.rect(-3, 30, 3, 41, GOLD, IN);
        g.b();
        g.circSub(0, cy, 33);
        g.paint(0xFF3D8FE0, 0);
        g.b();
        g.m(-20, cy - 22);
        g.c(-12, cy - 27, -4, cy - 22, -7, cy - 15);
        g.c(-10, cy - 9, -3, cy - 6, -8, cy + 1);
        g.c(-12, cy + 7, -7, cy + 13, -12, cy + 19);
        g.c(-17, cy + 15, -16, cy + 6, -21, cy + 1);
        g.c(-26, cy - 4, -27, cy - 15, -20, cy - 22);
        g.z();
        g.paint(GREEN, IN);
        g.b();
        g.m(6, cy - 26);
        g.c(14, cy - 29, 22, cy - 24, 20, cy - 18);
        g.c(26, cy - 14, 27, cy - 5, 21, cy);
        g.c(17, cy + 5, 19, cy + 14, 11, cy + 19);
        g.c(5, cy + 13, 9, cy + 4, 3, cy - 2);
        g.c(-1, cy - 8, 3, cy - 15, 7, cy - 17);
        g.c(3, cy - 21, 2, cy - 24, 6, cy - 26);
        g.z();
        g.paint(GREEN, IN);
        g.oval(14, cy + 22, 5, 3, GREEN, FINE);
        g.b();
        g.arc(0, cy, 33, 9, 0, 180, true);
        g.lineC(FINE, 0x88FFFFFF);
        g.b();
        g.arc(0, cy, 14, 33, -90, 90, true);
        g.lineC(FINE, 0x88FFFFFF);
        g.b();
        g.crescentSub(0, cy, 33, -10, -10, 33);
        g.tone(SHADOW);
        g.b();
        g.circSub(0, cy, 33);
        g.line(OUT);
        g.b();
        g.arc(0, cy, 26, 26, 200, 250, true);
        g.glint(2.6f, GLINT);
        g.b();
        g.arc(0, cy, 40, 40, 80, 280, true);
        g.arc(0, cy, 36, 36, 280, 80, false);
        g.z();
        g.paint(GOLD, IN);
        g.circ(5.5f, cy - 38, 2.6f, GOLD, FINE);
        g.circ(5.5f, cy + 38, 2.6f, GOLD, FINE);
    }

    /* ---------------------------------------------------------------- tech */

    private static void chip(G g) {
        for (int i = 0; i < 5; i++) {
            float p = -18 + i * 9;
            g.rect(-40, p - 2.4f, -26, p + 2.4f, SILVER, IN);
            g.rect(26, p - 2.4f, 40, p + 2.4f, SILVER, IN);
            g.rect(p - 2.4f, -40, p + 2.4f, -26, SILVER, IN);
            g.rect(p - 2.4f, 26, p + 2.4f, 40, SILVER, IN);
        }
        g.rr(-29, -29, 29, 29, 4, DARK, OUT);
        g.b();
        g.m(-15, -6);
        g.l(-21, -6);
        g.l(-21, -15);
        g.m(-15, 6);
        g.l(-23, 6);
        g.m(15, -9);
        g.l(22, -9);
        g.l(22, -20);
        g.m(15, 4);
        g.l(21, 4);
        g.l(21, 14);
        g.m(-6, 15);
        g.l(-6, 23);
        g.m(8, 15);
        g.l(8, 19);
        g.l(15, 23);
        g.m(-8, -15);
        g.l(-8, -22);
        g.m(6, -15);
        g.l(6, -20);
        g.l(14, -23);
        g.lineC(1.8f, GOLD);
        g.rr(-15, -15, 15, 15, 2.5f, 0xFF56627A, IN);
        g.rr(-8, -8, 8, 8, 1.5f, GOLD, IN);
        g.b();
        g.m(-24, 18);
        g.l(-24, -21);
        g.q(-24, -24, -21, -24);
        g.l(18, -24);
        g.glint(1.8f, 0x55FFFFFF);
        g.circ(-21, -21, 2.2f, 0xFF56627A, 0);
    }

    private static void phone(G g) {
        g.push(0, 0, -14, 1f);
        g.rr(-22, -45, 22, 45, 8, DARK, OUT);
        g.b();
        g.rrSub(-18, -38, 18, 35, 3);
        g.grad(0xFF7FD8FF, 0xFF3D7BE6, -38, 35);
        g.line(IN);
        g.rr(-6, -42, 6, -40.2f, 1, STEEL, 0);
        int[] tc = {RED, GOLD, GREEN, PURPLE, ORANGE, TEAL, PINK, WHITE, YELLOW};
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                float x0 = -13 + c * 10;
                float y0 = -31 + r * 10;
                g.rr(x0, y0, x0 + 7, y0 + 7, 1.8f, tc[r * 3 + c], FINE);
            }
        }
        g.rr(-13, 4, 13, 16, 4, WHITE, FINE);
        g.b();
        g.m(-9, 8.5f);
        g.l(7, 8.5f);
        g.m(-9, 12);
        g.l(1, 12);
        g.lineC(FINE, GREY);
        g.rr(-7, 29, 7, 31, 1, WHITE, 0);
        g.b();
        g.m(-18, -8);
        g.l(6, -38);
        g.l(14, -38);
        g.l(-18, 4);
        g.z();
        g.tone(0x30FFFFFF);
        g.pop();
    }

    private static void robot(G g) {
        g.seg(0, -30, 0, -41, IN);
        g.circ(0, -43, 4.5f, RED, IN);
        g.rr(-38, -12, -29, 10, 2.5f, STEEL, IN);
        g.rr(29, -12, 38, 10, 2.5f, STEEL, IN);
        g.rr(-34, 34, 34, 52, 10, BLUE, OUT);
        g.rect(-12, 24, 12, 36, STEEL, IN);
        int head = 0xFFC9D3E0;
        g.b();
        g.rrSub(-30, -31, 30, 27, 9);
        g.paint(head, 0);
        g.b();
        g.m(17, -31);
        g.l(21, -31);
        g.q(30, -31, 30, -22);
        g.l(30, 18);
        g.q(30, 27, 21, 27);
        g.l(17, 27);
        g.z();
        g.tone(ComicInk.shade(head, -0.15f));
        g.b();
        g.rrSub(-30, -31, 30, 27, 9);
        g.line(OUT);
        g.rr(-23, -17, 23, 1, 8, DARK, IN);
        g.rr(-15, -11, 3, -5, 3, 0xFF62F0FF, 0);
        g.rr(-14, 9, 14, 18, 3, STEEL, IN);
        g.b();
        g.m(-7, 9);
        g.l(-7, 18);
        g.m(0, 9);
        g.l(0, 18);
        g.m(7, 9);
        g.l(7, 18);
        g.line(FINE);
        g.circ(-23, -24, 2.2f, STEEL, FINE);
        g.circ(23, -24, 2.2f, STEEL, FINE);
        g.circ(-23, 21, 2.2f, STEEL, FINE);
        g.circ(23, 21, 2.2f, STEEL, FINE);
        g.circ(0, 43, 3.5f, YELLOW, FINE);
        g.b();
        g.m(-25, 12);
        g.l(-25, -20);
        g.q(-25, -26, -19, -26);
        g.glint(2.2f, 0xAAFFFFFF);
    }

    private static void brain(G g) {
        int deep = ComicInk.shade(PINK, -0.22f);
        g.b();
        g.m(2, 18);
        g.q(4, 32, 2, 44);
        g.l(12, 44);
        g.q(13, 30, 16, 18);
        g.z();
        g.paint(deep, IN);
        g.oval(21, 20, 13, 9, deep, IN);
        g.union(PINK, OUT,
                () -> g.circSub(-25, -3, 17),
                () -> g.circSub(-10, -17, 19),
                () -> g.circSub(11, -18, 18),
                () -> g.circSub(27, -4, 16),
                () -> g.circSub(17, 9, 14),
                () -> g.circSub(-3, 9, 16),
                () -> g.circSub(-22, 11, 12));
        g.b();
        g.m(-36, -2);
        g.q(-28, -12, -19, -6);
        g.q(-12, -1, -16, 7);
        g.m(-20, -24);
        g.q(-12, -30, -4, -23);
        g.q(2, -17, 9, -25);
        g.q(15, -31, 22, -24);
        g.m(-2, -11);
        g.q(6, -16, 13, -9);
        g.q(20, -2, 31, -9);
        g.m(-11, 3);
        g.q(-4, 10, 4, 5);
        g.q(10, 1, 14, 9);
        g.m(-30, 16);
        g.q(-24, 10, -17, 17);
        g.m(24, 4);
        g.q(28, 10, 34, 6);
        g.line(IN);
        g.b();
        g.arc(-10, -17, 13, 13, 200, 260, true);
        g.glint(2.6f, GLINT);
    }

    private static void battery(G g) {
        g.push(0, 0, -8, 1f);
        g.rr(33, -9, 44, 9, 2.5f, STEEL, OUT);
        g.rr(-43, -23, 36, 23, 7, SILVER, OUT);
        g.rr(-37, -17, 13, 17, 3.5f, GREEN, IN);
        g.b();
        g.m(-20, -17);
        g.l(-20, 17);
        g.m(-3, -17);
        g.l(-3, 17);
        g.line(IN);
        g.b();
        g.m(-34, -12);
        g.l(8, -12);
        g.glint(2.4f, 0x88FFFFFF);
        g.pop();
        g.poly(YELLOW, OUT, -1, -36, 15, -36, 6, -9, 18, -9, -7, 36, -1, 4, -13, 4);
    }

    private static void solar(G g) {
        float sx = -28;
        float sy = -30;
        for (int i = 0; i < 8; i++) {
            float a = i * 45 + 22.5f;
            g.b();
            g.rayTriSub(sx, sy, 13, 21, a, 4.2f);
            g.paint(ORANGE, FINE);
        }
        g.circ(sx, sy, 11, YELLOW, OUT);
        g.rect(-3, 12, 4, 44, STEEL, IN);
        g.rr(-15, 42, 16, 49, 2, DARK, IN);
        float ax = -44, ay = 4, bx = 14, by = -16, cx = 46, cy = 8, dx = -12, dy = 28;
        g.poly(DARK, OUT, ax, ay + 5, bx, by + 5, cx, cy + 5, dx, dy + 5);
        g.poly(0xFF1E4FB0, OUT, ax, ay, bx, by, cx, cy, dx, dy);
        g.b();
        for (int i = 1; i < 4; i++) {
            float t = i / 4f;
            g.m(ax + (bx - ax) * t, ay + (by - ay) * t);
            g.l(dx + (cx - dx) * t, dy + (cy - dy) * t);
        }
        for (int j = 1; j < 3; j++) {
            float t = j / 3f;
            g.m(ax + (dx - ax) * t, ay + (dy - ay) * t);
            g.l(bx + (cx - bx) * t, by + (cy - by) * t);
        }
        g.lineC(FINE, 0xFF8FC8FF);
        g.b();
        g.m(-24, -2);
        g.l(-8, -8);
        g.l(10, 22);
        g.l(-6, 26);
        g.z();
        g.tone(0x26FFFFFF);
    }

    /* ---------------------------------------------------------------- weather and nature */

    private static void wind(G g) {
        turbine(g, 30, 6, 0.5f, 20);
        turbine(g, -6, -17, 1f, -8);
        g.b();
        g.m(-48, 49);
        g.q(-26, 30, -2, 38);
        g.q(24, 46, 48, 34);
        g.l(48, 49);
        g.z();
        g.paint(LEAF, OUT);
    }

    private static void turbine(G g, float hx, float hy, float s, float phase) {
        g.push(hx, hy, 0, s);
        g.b();
        g.polySub(hx - 3.4f, hy + 3, hx + 3.4f, hy + 3, hx + 6.5f, hy + 60, hx - 6.5f, hy + 60);
        g.paint(WHITE, 0);
        g.b();
        g.polySub(hx + 0.8f, hy + 3, hx + 3.4f, hy + 3, hx + 6.5f, hy + 60, hx + 1.6f, hy + 60);
        g.tone(0xFFD3DAE4);
        g.b();
        g.polySub(hx - 3.4f, hy + 3, hx + 3.4f, hy + 3, hx + 6.5f, hy + 60, hx - 6.5f, hy + 60);
        g.line(IN);
        g.rr(hx - 6, hy - 5.5f, hx + 12, hy + 4.5f, 3.5f, GREY, IN);
        for (int i = 0; i < 3; i++) {
            g.push(hx, hy, phase - 90 + i * 120, 1f);
            g.b();
            g.m(hx + 3, hy - 2.5f);
            g.c(hx + 12, hy - 9.5f, hx + 28, hy - 6.5f, hx + 36, hy);
            g.c(hx + 27, hy + 3.5f, hx + 12, hy + 5f, hx + 3, hy + 2.5f);
            g.z();
            g.paint(WHITE, IN);
            g.b();
            g.m(hx + 27.5f, hy - 4.6f);
            g.c(hx + 31, hy - 3.6f, hx + 34, hy - 2, hx + 36, hy);
            g.c(hx + 33, hy + 1.4f, hx + 30, hy + 2.6f, hx + 27.5f, hy + 3.2f);
            g.z();
            g.paint(RED, FINE);
            g.pop();
        }
        g.circ(hx, hy, 5, GREY, IN);
        g.pop();
    }

    private static void leaf(G g) {
        g.push(0, 2, 35, 1f);
        g.b();
        g.m(-1.8f, 26);
        g.q(0, 40, -7, 50);
        g.l(-3, 51);
        g.q(4, 40, 1.8f, 26);
        g.z();
        g.paint(ComicInk.shade(GREEN, -0.15f), IN);
        g.b();
        leafSub(g);
        g.paint(GREEN, 0);
        g.b();
        g.m(0, -48);
        g.c(-30, -30, -30, 10, 0, 30);
        g.z();
        g.tone(LEAF);
        g.b();
        leafSub(g);
        g.line(OUT);
        g.b();
        g.m(0, -42);
        g.l(0, 29);
        float[] ys = {-24, -10, 3, 15};
        for (float y : ys) {
            g.m(0, y);
            g.q(-8, y - 3, -14, y - 8);
            g.m(0, y + 3);
            g.q(8, y, 14, y - 5);
        }
        g.line(IN);
        g.pop();
    }

    private static void leafSub(G g) {
        g.m(0, -48);
        g.c(30, -30, 30, 10, 0, 30);
        g.c(-30, 10, -30, -30, 0, -48);
        g.z();
    }

    private static void storm(G g) {
        g.b();
        float[] rain = {-30, 18, -20, 26, -34, 32, 22, 18, 32, 26, 18, 34};
        for (int i = 0; i < rain.length; i += 2) {
            g.m(rain[i], rain[i + 1]);
            g.l(rain[i] - 5, rain[i + 1] + 11);
        }
        g.lineC(IN, 0xFF2F7DE1);
        g.poly(YELLOW, OUT, -3, 2, 13, 2, 5, 19, 15, 19, -9, 49, -3, 25, -13, 25);
        cloud(g, SLATE);
    }

    private static void cloud(G g, int fill) {
        g.union(fill, OUT,
                () -> g.circSub(-25, -4, 15),
                () -> g.circSub(-7, -17, 19),
                () -> g.circSub(15, -13, 16),
                () -> g.circSub(30, -1, 12),
                () -> g.rrSub(-38, -8, 40, 12, 10));
        g.b();
        g.rrSub(-36, 3, 38, 10.5f, 7);
        g.tone(ComicInk.shade(fill, -0.22f));
        g.b();
        g.arc(-7, -17, 14, 14, 200, 290, true);
        g.glint(2.6f, 0x88FFFFFF);
    }

    private static void sun(G g) {
        for (int i = 0; i < 12; i++) {
            boolean big = i % 2 == 0;
            g.b();
            g.rayTriSub(0, 0, 26, big ? 47 : 39, i * 30 - 90, big ? 7.5f : 6);
            g.paint(big ? ORANGE : YELLOW, IN);
        }
        g.b();
        g.circSub(0, 0, 29);
        g.paint(YELLOW, 0);
        g.b();
        g.crescentSub(0, 0, 29, -9, -9, 29);
        g.tone(0x55FF8A2B);
        g.b();
        g.circSub(0, 0, 29);
        g.line(OUT);
        g.b();
        g.arc(0, 0, 21, 21, 200, 250, true);
        g.glint(3f, GLINT);
    }

    private static void snowflake(G g) {
        final Part[] parts = new Part[6 * 5 + 1];
        int n = 0;
        for (int i = 0; i < 6; i++) {
            final double a = Math.toRadians(i * 60 - 90);
            final float ux = (float) Math.cos(a);
            final float uy = (float) Math.sin(a);
            parts[n++] = () -> g.capsuleSub(0, 0, ux * 45, uy * 45, 3.6f);
            for (int s = -1; s <= 1; s += 2) {
                final double b = a + Math.toRadians(s * 52);
                final float vx = (float) Math.cos(b);
                final float vy = (float) Math.sin(b);
                parts[n++] = () -> g.capsuleSub(ux * 24, uy * 24, ux * 24 + vx * 14, uy * 24 + vy * 14, 2.9f);
                parts[n++] = () -> g.capsuleSub(ux * 35, uy * 35, ux * 35 + vx * 8, uy * 35 + vy * 8, 2.4f);
            }
        }
        parts[n] = () -> g.starSub(0, 0, 11, 8, 6, -90);
        g.union(0xFFE4F5FF, IN, parts);
        g.b();
        g.starSub(0, 0, 6, 4.5f, 6, -60);
        g.paint(SKY, FINE);
    }

    private static void wave(G g) {
        int sea = 0xFF2F86E0;
        g.b();
        g.m(-48, 46);
        g.c(-46, 10, -26, -22, 0, -34);
        g.c(18, -42, 42, -36, 46, -18);
        g.c(49, -6, 40, 2, 31, -2);
        g.c(24, -5, 25, -14, 31, -14);
        g.c(22, -20, 8, -6, 10, 14);
        g.c(11, 28, 18, 40, 24, 46);
        g.z();
        g.paint(sea, 0);
        g.b();
        g.m(31, -14);
        g.c(22, -20, 8, -6, 10, 14);
        g.c(11, 28, 18, 40, 24, 46);
        g.l(12, 46);
        g.c(2, 30, 0, 0, 18, -16);
        g.z();
        g.tone(ComicInk.shade(sea, -0.3f));
        g.b();
        g.m(-48, 46);
        g.c(-46, 10, -26, -22, 0, -34);
        g.c(18, -42, 42, -36, 46, -18);
        g.c(49, -6, 40, 2, 31, -2);
        g.c(24, -5, 25, -14, 31, -14);
        g.c(22, -20, 8, -6, 10, 14);
        g.c(11, 28, 18, 40, 24, 46);
        g.z();
        g.line(OUT);
        // foam along the crest
        g.b();
        g.m(-14, -27);
        g.c(2, -40, 34, -42, 44, -22);
        g.c(46, -12, 42, -6, 36, -4);
        g.q(38, -12, 32, -14);
        g.q(30, -22, 22, -20);
        g.q(20, -28, 12, -26);
        g.q(8, -32, 0, -28);
        g.q(-6, -32, -14, -27);
        g.z();
        g.paint(WHITE, IN);
        g.b();
        g.m(-36, 20);
        g.q(-30, -2, -14, -14);
        g.m(-26, 32);
        g.q(-20, 12, -6, 0);
        g.lineC(IN, 0x77FFFFFF);
        g.b();
        g.m(-50, 38);
        g.q(-38, 32, -26, 38);
        g.q(-14, 44, -2, 38);
        g.q(10, 32, 22, 38);
        g.q(34, 44, 48, 38);
        g.l(48, 49);
        g.l(-50, 49);
        g.z();
        g.paint(ComicInk.shade(sea, 0.25f), OUT);
    }

    private static void volcano(G g) {
        g.union(0xFFB9BEC6, IN,
                () -> g.circSub(-20, -36, 8),
                () -> g.circSub(-10, -42, 9),
                () -> g.circSub(-26, -44, 6));
        g.poly(ORANGE, OUT, -14, -8, -24, -26, -11, -22, -9, -44, 0, -30, 10, -46, 10, -26, 25, -32, 14, -8);
        g.poly(YELLOW, 0, -8, -9, -12, -20, -4, -18, 0, -27, 5, -18, 12, -20, 9, -9);
        g.poly(DARK, FINE, 18, -44, 23, -46, 24, -40, 19, -39);
        g.poly(DARK, FINE, 28, -24, 33, -26, 33, -20);
        g.poly(DARK, FINE, -30, -24, -26, -28, -24, -22);
        int rock = 0xFF7A5C4C;
        g.b();
        g.polySub(-48, 46, -11, -10, 11, -10, 48, 46);
        g.paint(rock, 0);
        g.b();
        g.polySub(4, -10, 11, -10, 48, 46, 16, 46);
        g.tone(ComicInk.shade(rock, -0.25f));
        g.b();
        g.polySub(-48, 46, -11, -10, 11, -10, 48, 46);
        g.line(OUT);
        g.oval(0, -10, 11, 3.2f, 0xFF4A3428, IN);
        int lava = 0xFFFF5A1F;
        g.b();
        g.m(-10, -9);
        g.c(-16, 2, -8, 8, -14, 18);
        g.c(-17, 24, -10, 26, -9, 20);
        g.c(-7, 12, -3, 4, -2, -9);
        g.z();
        g.paint(lava, IN);
        g.b();
        g.m(3, -9);
        g.c(4, 0, 10, 6, 9, 14);
        g.c(8, 22, 15, 30, 17, 24);
        g.c(19, 18, 12, 8, 9, -9);
        g.z();
        g.paint(lava, IN);
    }

    /* ---------------------------------------------------------------- transport */

    private static void ship(G g) {
        int[] cc = {RED, BLUE, GOLD, GREEN, ORANGE, TEAL, PURPLE};
        int[] hs = {2, 3, 3, 2, 1};
        for (int s = 0; s < 5; s++) {
            float x0 = -22 + s * 11.5f;
            for (int r = 0; r < hs[s]; r++) {
                float y1 = 6 - r * 8;
                int col = cc[(s * 3 + r) % cc.length];
                g.rect(x0, y1 - 8, x0 + 11, y1, col, IN);
                g.b();
                g.m(x0 + 3.7f, y1 - 6.5f);
                g.l(x0 + 3.7f, y1 - 1.5f);
                g.m(x0 + 7.4f, y1 - 6.5f);
                g.l(x0 + 7.4f, y1 - 1.5f);
                g.lineC(FINE, ComicInk.shade(col, -0.3f));
            }
        }
        g.rect(-35, -29, -29, -20, RED, IN);
        g.rect(-39, -20, -25, 6, WHITE, IN);
        g.rect(-37, -16, -27, -12, NAVY, FINE);
        g.poly(0xFF2A3346, OUT, -44, 6, 47, 2, 38, 30, -40, 30);
        g.poly(RED, IN, -41.3f, 22, 40.6f, 22, 38, 30, -40, 30);
        g.circ(34, 12, 2, WHITE, FINE);
        g.b();
        g.m(-50, 30);
        g.q(-40, 25, -30, 30);
        g.q(-20, 35, -10, 30);
        g.q(0, 25, 10, 30);
        g.q(20, 35, 30, 30);
        g.q(40, 25, 50, 30);
        g.l(50, 42);
        g.l(-50, 42);
        g.z();
        g.paint(0xFF3D8FE0, OUT);
        g.b();
        g.m(-40, 36);
        g.l(-30, 36);
        g.m(8, 38);
        g.l(20, 38);
        g.lineC(IN, 0x88FFFFFF);
    }

    private static void plane(G g) {
        g.push(0, 0, 45, 1f);
        int wing = 0xFFDDE4EE;
        g.poly(wing, OUT, -4, -6, -47, 12, -47, 19, -4, 10);
        g.poly(wing, OUT, 4, -6, 47, 12, 47, 19, 4, 10);
        g.rr(-25, 2, -18, 15, 3, BLUE, IN);
        g.rr(18, 2, 25, 15, 3, BLUE, IN);
        g.poly(wing, OUT, -3, 32, -18, 43, -18, 48, -3, 43);
        g.poly(wing, OUT, 3, 32, 18, 43, 18, 48, 3, 43);
        g.b();
        g.m(0, -48);
        g.c(6, -44, 6.5f, -34, 6.5f, -24);
        g.l(6, 40);
        g.q(5, 49, 0, 51);
        g.q(-5, 49, -6, 40);
        g.l(-6.5f, -24);
        g.c(-6.5f, -34, -6, -44, 0, -48);
        g.z();
        g.paint(WHITE, OUT);
        g.b();
        g.m(-3.8f, -37);
        g.q(0, -41, 3.8f, -37);
        g.l(3.8f, -34);
        g.q(0, -36, -3.8f, -34);
        g.z();
        g.paint(NAVY, FINE);
        g.seg(0, 34, 0, 49, IN);
        g.b();
        g.m(-2.5f, -26);
        g.l(-2.5f, 28);
        g.lineC(2.2f, BLUE);
        g.pop();
    }

    private static void train(G g) {
        g.b();
        g.m(-13, 32);
        g.l(-42, 50);
        g.m(13, 32);
        g.l(42, 50);
        g.line(OUT);
        g.seg(-22, 40, 22, 40, IN);
        g.seg(-31, 46, 31, 46, IN);
        int body = 0xFFF1F3F6;
        g.b();
        trainBody(g);
        g.paint(body, 0);
        g.b();
        g.m(20, 32);
        g.l(20, -20);
        g.c(20, -34, 14, -42, 6, -45.4f);
        g.c(18, -46, 30, -40, 30, -18);
        g.l(30, 32);
        g.z();
        g.tone(0xFFCDD3DC);
        g.b();
        trainBody(g);
        g.line(OUT);
        g.b();
        g.m(-22, -10);
        g.l(-22, -24);
        g.c(-22, -34, -14, -38, 0, -38);
        g.c(14, -38, 22, -34, 22, -24);
        g.l(22, -10);
        g.z();
        g.paint(0xFF2C4C7A, IN);
        g.b();
        g.m(-16, -12);
        g.l(-4, -35);
        g.l(4, -35);
        g.l(-8, -12);
        g.z();
        g.tone(0x40FFFFFF);
        g.rect(-30, -4, 30, 4, RED, IN);
        g.circ(-19, 15, 5, YELLOW, IN);
        g.circ(19, 15, 5, YELLOW, IN);
        g.rr(-8, 10, 8, 22, 2, STEEL, IN);
        g.b();
        g.m(-4, 13);
        g.l(-4, 19);
        g.m(0, 13);
        g.l(0, 19);
        g.m(4, 13);
        g.l(4, 19);
        g.line(FINE);
        g.poly(DARK, IN, -32, 27, 32, 27, 28, 35, -28, 35);
    }

    private static void trainBody(G g) {
        g.m(-30, 32);
        g.l(-30, -18);
        g.c(-30, -40, -18, -46, 0, -46);
        g.c(18, -46, 30, -40, 30, -18);
        g.l(30, 32);
        g.z();
    }

    private static void car(G g) {
        g.b();
        g.m(-31, -2);
        g.l(-22, -22);
        g.q(-20, -25, -15, -25);
        g.l(10, -25);
        g.q(14, -25, 17, -22);
        g.l(31, -2);
        g.z();
        g.paint(RED, OUT);
        g.poly(SKY, IN, -25, -4, -18, -20, -5, -20, -5, -4);
        g.poly(SKY, IN, 0, -4, 0, -20, 10, -20, 22, -4);
        g.b();
        g.rrSub(-46, -5, 46, 20, 8);
        g.paint(RED, 0);
        g.b();
        g.rrSub(-46, 8, 46, 20, 7);
        g.tone(ComicInk.shade(RED, -0.2f));
        g.b();
        g.rrSub(-46, -5, 46, 20, 8);
        g.line(OUT);
        g.seg(-2, -4, -2, 14, FINE);
        g.seg(4, 2, 10, 2, IN);
        g.rr(39, -1, 46, 5, 2, YELLOW, IN);
        g.rr(-46, -1, -42, 6, 1.5f, ORANGE, IN);
        g.b();
        g.m(-38, -1);
        g.l(30, -1);
        g.glint(2.2f, 0x88FFFFFF);
        for (int s = -1; s <= 1; s += 2) {
            g.circ(s * 26, 20, 11, DARK, OUT);
            g.circ(s * 26, 20, 4.8f, GREY, IN);
        }
    }

    /* ---------------------------------------------------------------- buildings and money */

    private static void building(G g) {
        int beige = 0xFFE7C38B;
        g.b();
        g.rectSub(4, -14, 36, 46);
        g.paint(beige, 0);
        g.b();
        g.rectSub(28, -14, 36, 46);
        g.tone(ComicInk.shade(beige, -0.18f));
        g.b();
        g.rectSub(4, -14, 36, 46);
        g.line(OUT);
        for (int r = 0; r < 6; r++) {
            for (int c = 0; c < 3; c++) {
                float x0 = 8 + c * 6.8f;
                float y0 = -9 + r * 8.6f;
                g.rect(x0, y0, x0 + 4, y0 + 5, ((r * 3 + c) % 5 == 1) ? YELLOW : NAVY, FINE);
            }
        }
        int glass = 0xFF5E9BE0;
        g.rect(-27, -48, -11, -40, STEEL, IN);
        g.b();
        g.rectSub(-34, -40, -4, 46);
        g.paint(glass, 0);
        g.b();
        g.rectSub(-12, -40, -4, 46);
        g.tone(ComicInk.shade(glass, -0.25f));
        g.b();
        g.rectSub(-34, -40, -4, 46);
        g.line(OUT);
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 3; c++) {
                float x0 = -31 + c * 6.6f;
                float y0 = -35 + r * 8.8f;
                g.rect(x0, y0, x0 + 4.2f, y0 + 5.2f, ((r * 3 + c) % 4 == 2) ? YELLOW : 0xFFBFE3FF, FINE);
            }
        }
        g.seg(-19, -48, -19, -52, IN);
        g.seg(-46, 46, 46, 46, OUT);
    }

    private static void factory(G g) {
        int brick = 0xFFA8432C;
        g.union(0xFFE2E6EC, IN,
                () -> g.circSub(23, -36, 6),
                () -> g.circSub(30, -43, 7.5f),
                () -> g.circSub(40, -47, 6));
        g.rect(18, -32, 28, 10, brick, OUT);
        g.rect(18, -28, 28, -24, WHITE, IN);
        g.rect(32, -18, 40, 10, brick, OUT);
        int wall = 0xFFE07A44;
        g.b();
        g.polySub(-44, 46, -44, -4, -31, -17, -31, -4, -18, -17, -18, -4, -5, -17, -5, 0, 44, 0, 44, 46);
        g.paint(wall, OUT);
        g.poly(SKY, FINE, -33.5f, -14, -31, -17, -31, -5, -33.5f, -5);
        g.poly(SKY, FINE, -20.5f, -14, -18, -17, -18, -5, -20.5f, -5);
        g.poly(SKY, FINE, -7.5f, -14, -5, -17, -5, -5, -7.5f, -5);
        for (int i = 0; i < 4; i++) {
            float x0 = -38 + i * 12;
            g.rect(x0, 10, x0 + 8, 20, SKY, IN);
        }
        g.rect(16, 24, 34, 46, DARK, IN);
        g.b();
        g.m(17, 29);
        g.l(33, 29);
        g.m(17, 34);
        g.l(33, 34);
        g.m(17, 39);
        g.l(33, 39);
        g.lineC(FINE, STEEL);
        g.seg(-48, 46, 48, 46, OUT);
    }

    private static void chart(G g, boolean up) {
        float[] hs = up ? new float[]{18, 32, 46, 62} : new float[]{62, 46, 32, 18};
        int strong = up ? GREEN : RED;
        int soft = up ? 0xFFB5EBC6 : 0xFFFFC2BC;
        for (int i = 0; i < 4; i++) {
            float x0 = -32 + i * 18;
            g.b();
            g.rectSub(x0, 40 - hs[i], x0 + 13, 40);
            g.paint(soft, 0);
            g.b();
            g.rectSub(x0 + 9, 40 - hs[i], x0 + 13, 40);
            g.tone(ComicInk.shade(soft, -0.18f));
            g.b();
            g.rectSub(x0, 40 - hs[i], x0 + 13, 40);
            g.line(IN);
        }
        g.b();
        g.m(-40, -44);
        g.l(-40, 40);
        g.l(44, 40);
        g.line(OUT);
        if (up) {
            g.union(strong, IN, () -> g.arrowSub(4.6f, 15, 12, -42, 16, -18, -6, -4, 6, 28, -26));
        } else {
            g.union(strong, IN, () -> g.arrowSub(4.6f, 15, 12, -42, -30, -18, -8, -4, -20, 28, 18));
        }
    }

    private static void coin(G g) {
        for (int i = 0; i < 4; i++) {
            float y = 38 - i * 7;
            g.b();
            g.m(6, y);
            g.l(6, y + 5);
            g.arc(23, y + 5, 17, 5.5f, 180, 0, false);
            g.l(40, y);
            g.arc(23, y, 17, 5.5f, 0, 180, false);
            g.z();
            g.paint(ComicInk.shade(GOLD, -0.18f), IN);
        }
        g.oval(23, 17, 17, 5.5f, GOLD, IN);
        g.push(-8, -4, -10, 1f);
        g.oval(-3, -4, 29, 33, ComicInk.shade(GOLD, -0.3f), OUT);
        g.oval(-8, -4, 29, 33, GOLD, OUT);
        g.oval(-8, -4, 22, 25.5f, ComicInk.shade(GOLD, 0.15f), IN);
        g.b();
        g.starSub(-8, -5, 14, 6, 5, -90);
        g.paint(ComicInk.shade(GOLD, -0.12f), IN);
        g.b();
        g.arc(-8, -4, 25, 29, 200, 245, true);
        g.glint(2.8f, GLINT);
        g.pop();
    }

    private static void bank(G g) {
        int stone = 0xFFF0E6D2;
        g.rect(-36, -10, 36, 31, ComicInk.shade(stone, -0.22f), 0);
        g.rect(-46, 38, 46, 46, stone, OUT);
        g.rect(-40, 31, 40, 38, stone, OUT);
        float[] xs = {-27, -9, 9, 27};
        for (float x : xs) {
            g.rect(x - 4.5f, -8, x + 4.5f, 31, stone, IN);
            g.b();
            g.m(x - 1.5f, -6);
            g.l(x - 1.5f, 28);
            g.m(x + 1.5f, -6);
            g.l(x + 1.5f, 28);
            g.lineC(FINE, ComicInk.shade(stone, -0.25f));
            g.rect(x - 6.5f, -11, x + 6.5f, -7, stone, IN);
            g.rect(x - 6, 27, x + 6, 31, stone, IN);
        }
        g.rect(-42, -19, 42, -11, stone, OUT);
        g.poly(stone, OUT, -46, -19, 0, -45, 46, -19);
        g.poly(ComicInk.shade(stone, -0.1f), 0, -34, -22, 0, -41, 34, -22);
        g.circ(0, -28, 6, GOLD, IN);
    }

    private static void cart(G g) {
        g.rect(-20, -24, -5, -8, ORANGE, IN);
        g.seg(-12.5f, -24, -12.5f, -8, FINE);
        g.circ(4, -14, 9, RED, IN);
        g.rr(9, -30, 24, -8, 3, GREEN, IN);
        g.b();
        g.polySub(-32, -10, 40, -10, 32, 20, -22, 20);
        g.paint(0xFFE9EEF5, 0);
        g.b();
        for (int i = 1; i < 6; i++) {
            float t = i / 6f;
            g.m(-32 + 72 * t, -10);
            g.l(-22 + 54 * t, 20);
        }
        for (int j = 1; j < 3; j++) {
            float t = j / 3f;
            g.m(-32 + 10 * t, -10 + 30 * t);
            g.l(40 - 8 * t, -10 + 30 * t);
        }
        g.line(FINE);
        g.b();
        g.polySub(-32, -10, 40, -10, 32, 20, -22, 20);
        g.line(OUT);
        g.b();
        g.m(-46, -24);
        g.l(-37, -24);
        g.l(-21, 28);
        g.l(34, 28);
        g.line(OUT * 1.3f);
        g.rr(-50, -28, -40, -20, 3, RED, IN);
        g.circ(-14, 36, 6.5f, DARK, IN);
        g.circ(26, 36, 6.5f, DARK, IN);
        g.circ(-14, 36, 2.4f, GREY, FINE);
        g.circ(26, 36, 2.4f, GREY, FINE);
    }

    /* ---------------------------------------------------------------- sport */

    private static void ball(G g) {
        g.push(0, 0, 15, 1f);
        float r = 38;
        g.b();
        g.circSub(0, 0, r);
        g.paint(WHITE, 0);
        g.b();
        for (int i = 0; i < 5; i++) {
            float phi = -90 + i * 72;
            g.m(polX(13, phi), polY(13, phi));
            g.l(polX(23, phi), polY(23, phi));
            g.l(polX(29, phi + 23), polY(29, phi + 23));
            g.m(polX(23, phi), polY(23, phi));
            g.l(polX(29, phi - 23), polY(29, phi - 23));
            g.m(polX(29, phi + 23), polY(29, phi + 23));
            g.l(polX(r, phi + 9), polY(r, phi + 9));
        }
        g.line(IN);
        for (int j = 0; j < 5; j++) {
            float th = -54 + j * 72;
            g.b();
            g.m(polX(r, th - 26), polY(r, th - 26));
            g.l(polX(29, th - 13), polY(29, th - 13));
            g.l(polX(29, th + 13), polY(29, th + 13));
            g.l(polX(r, th + 26), polY(r, th + 26));
            g.arc(0, 0, r, r, th + 26, th - 26, false);
            g.z();
            g.paint(DARK, IN);
        }
        g.b();
        for (int i = 0; i < 5; i++) {
            float phi = -90 + i * 72;
            if (i == 0) {
                g.m(polX(13, phi), polY(13, phi));
            } else {
                g.l(polX(13, phi), polY(13, phi));
            }
        }
        g.z();
        g.paint(DARK, IN);
        g.b();
        g.crescentSub(0, 0, r, -10, -10, r);
        g.tone(0x22000000);
        g.b();
        g.circSub(0, 0, r);
        g.line(OUT);
        g.pop();
    }

    private static void trophy(G g) {
        for (int s = -1; s <= 1; s += 2) {
            float hx = s * 27;
            g.b();
            if (s < 0) {
                g.arc(hx, -20, 13, 13, 270, 90, true);
                g.arc(hx, -20, 7, 7, 90, 270, false);
            } else {
                g.arc(hx, -20, 13, 13, -90, 90, true);
                g.arc(hx, -20, 7, 7, 90, -90, false);
            }
            g.z();
            g.paint(GOLD, IN);
        }
        g.poly(GOLD, IN, -5, 6, 5, 6, 7, 22, -7, 22);
        g.rr(-16, 21, 16, 27, 2, GOLD, IN);
        g.rr(-22, 27, 22, 45, 3, 0xFF5A3A26, OUT);
        g.rr(-12, 31, 12, 40, 1.5f, GOLD, FINE);
        g.b();
        cupSub(g);
        g.paint(GOLD, 0);
        g.b();
        g.m(14, -36);
        g.l(30, -36);
        g.c(30, -10, 18, 4, 6, 8);
        g.l(2, 8);
        g.c(12, 0, 18, -14, 14, -36);
        g.z();
        g.tone(ComicInk.shade(GOLD, -0.2f));
        g.b();
        cupSub(g);
        g.line(OUT);
        g.oval(0, -36, 30, 5, ComicInk.shade(GOLD, -0.4f), IN);
        g.b();
        g.starSub(0, -16, 10, 4.3f, 5, -90);
        g.paint(YELLOW, IN);
        g.b();
        g.m(-22, -28);
        g.q(-22, -10, -12, 0);
        g.glint(3f, GLINT);
    }

    private static void cupSub(G g) {
        g.m(-30, -36);
        g.l(30, -36);
        g.c(30, -6, 16, 6, 6, 8);
        g.l(-6, 8);
        g.c(-16, 6, -30, -6, -30, -36);
        g.z();
    }

    private static void medal(G g) {
        g.poly(BLUE, OUT, -27, -48, -11, -48, 7, -6, -7, 0);
        g.b();
        g.m(-19, -48);
        g.l(0, -3);
        g.glint(3.2f, WHITE);
        g.poly(RED, OUT, 27, -48, 11, -48, -7, -6, 7, 0);
        g.b();
        g.m(19, -48);
        g.l(0, -3);
        g.glint(3.2f, WHITE);
        g.circ(0, -4, 5, GOLD, IN);
        g.circ(0, 19, 27, GOLD, OUT);
        g.circ(0, 19, 20, ComicInk.shade(GOLD, -0.14f), IN);
        g.b();
        g.starSub(0, 19, 13, 5.6f, 5, -90);
        g.paint(YELLOW, IN);
        g.b();
        g.arc(0, 19, 23.5f, 23.5f, 200, 250, true);
        g.glint(2.8f, GLINT);
    }

    private static void oars(G g) {
        oar(g, -40, RED);
        oar(g, 40, BLUE);
    }

    private static void oar(G g, float deg, int blade) {
        g.push(0, 0, deg, 1f);
        g.rr(-3.4f, -18, 3.4f, 40, 3.4f, OFFWHITE, IN);
        g.rect(-5, 12, 5, 18, GREY, IN);
        g.rr(-4.4f, 34, 4.4f, 53, 4.4f, DARK, IN);
        float f = deg < 0 ? -1 : 1;
        g.b();
        g.m(f * -3, -10);
        g.l(f * -4.5f, -53);
        g.q(f * 4, -56, f * 13, -49);
        g.c(f * 15, -38, f * 12, -22, f * 3, -10);
        g.z();
        g.paint(blade, OUT);
        g.b();
        g.m(f * -4, -38);
        g.l(f * 13.6f, -40);
        g.m(f * -3.7f, -32);
        g.l(f * 13.4f, -33.5f);
        g.lineC(3.2f, WHITE);
        g.pop();
    }

    /* ---------------------------------------------------------------- culture */

    private static void music(G g) {
        g.union(DARK, IN,
                () -> {
                    g.push(-20, 28, -22, 1f);
                    g.ovalSub(-20, 28, 11.5f, 8.5f, false);
                    g.pop();
                },
                () -> {
                    g.push(22, 18, -22, 1f);
                    g.ovalSub(22, 18, 11.5f, 8.5f, false);
                    g.pop();
                },
                () -> g.rectSub(-12.5f, -26, -7.5f, 27),
                () -> g.rectSub(29.5f, -36, 34.5f, 17),
                () -> g.polySub(-12.5f, -32, 34.5f, -43, 34.5f, -30, -12.5f, -19));
        g.b();
        g.arc(-22, 26, 6, 4, 200, 280, true);
        g.glint(2.2f, 0xAAFFFFFF);
        g.b();
        g.arc(20, 16, 6, 4, 200, 280, true);
        g.glint(2.2f, 0xAAFFFFFF);
        g.b();
        g.m(-8, -26);
        g.l(30, -35);
        g.glint(1.8f, 0x66FFFFFF);
    }

    private static void film(G g) {
        g.rr(-38, -10, 38, 40, 3, DARK, OUT);
        g.b();
        g.m(-30, 4);
        g.l(30, 4);
        g.m(-30, 16);
        g.l(30, 16);
        g.m(-30, 28);
        g.l(4, 28);
        g.m(0, -10);
        g.l(0, 16);
        g.lineC(IN, 0xCCFFFFFF);
        clapBar(g, -20, -10);
        g.push(-38, -20, -22, 1f);
        clapBar(g, -31, -21);
        g.pop();
        g.circ(-35, -20.5f, 3, GREY, IN);
    }

    private static void clapBar(G g, float t, float b) {
        g.b();
        g.rectSub(-38, t, 38, b);
        g.paint(WHITE, 0);
        for (int i = 0; i < 5; i++) {
            float x = -33 + i * 15;
            g.b();
            g.polySub(x, t, x + 8, t, x + 4, b, x - 4, b);
            g.paint(DARK, 0);
        }
        g.b();
        g.rectSub(-38, t, 38, b);
        g.line(OUT);
    }

    private static void book(G g) {
        g.b();
        g.m(-48, -24);
        g.q(-24, -32, 0, -22);
        g.q(24, -32, 48, -24);
        g.l(48, 38);
        g.q(24, 30, 0, 40);
        g.q(-24, 30, -48, 38);
        g.z();
        g.paint(RED, OUT);
        for (int s = -1; s <= 1; s += 2) {
            g.b();
            g.m(s * 44, -30);
            g.q(s * 22, -38, s * 1, -28);
            g.l(s * 1, 34);
            g.q(s * 22, 24, s * 44, 32);
            g.z();
            g.paint(CREAM, IN);
            g.b();
            for (int k = 0; k < 6; k++) {
                float y = -22 + k * 8.5f;
                float len = (k == 5) ? 22 : (k == 2 ? 30 : 34);
                g.m(s * 6, y + 1);
                g.q(s * (6 + len / 2), y - 4, s * (6 + len), y - 1);
            }
            g.line(FINE);
        }
        g.b();
        g.m(-45, 35);
        g.q(-22, 28, -1, 37);
        g.m(45, 35);
        g.q(22, 28, 1, 37);
        g.line(FINE);
        g.seg(0, -28, 0, 38, IN);
        g.poly(GOLD, FINE, 3, 34, 8, 34, 8, 48, 5.5f, 44, 3, 48);
    }

    private static void microscope(G g) {
        int body = 0xFFEEF2F7;
        g.rr(-30, 38, 30, 47, 4, 0xFF3E4756, OUT);
        g.union(body, OUT, () -> g.thickSub(6.5f, 14, 40, 20, 26, 22, 10, 18, -4, 8, -16));
        g.rect(-28, 10, 18, 16, DARK, IN);
        g.rect(-21, 6.5f, -1, 10, SKY, FINE);
        g.b();
        g.m(-18, 20);
        g.l(-6, 20);
        g.l(-9, 27);
        g.l(-15, 27);
        g.z();
        g.paint(YELLOW, FINE);
        g.push(-6, -16, -30, 1f);
        g.rr(-6, -52, 6, -42, 2, DARK, IN);
        g.b();
        g.rrSub(-7.5f, -44, 7.5f, -2, 3);
        g.paint(body, 0);
        g.b();
        g.rectSub(2.5f, -44, 7.5f, -2);
        g.tone(0xFFCDD4DE);
        g.b();
        g.rrSub(-7.5f, -44, 7.5f, -2, 3);
        g.line(OUT);
        g.rect(-8, -27, 8, -20, BLUE, IN);
        g.poly(STEEL, IN, -5.5f, -2, 5.5f, -2, 3.5f, 8, -3.5f, 8);
        g.pop();
        g.circ(22, 12, 6.5f, BLUE, IN);
        g.circ(22, 12, 2.4f, WHITE, FINE);
    }

    private static void dna(G g) {
        g.push(0, 0, 28, 1f);
        final float amp = 19;
        final double wv = 3 * Math.PI / 92.0;
        int[] rc = {GOLD, GREEN, ORANGE, PURPLE};
        for (int i = 0; i < 11; i++) {
            float y = -42 + i * 8.4f;
            float xa = amp * (float) Math.sin(wv * y);
            if (Math.abs(xa) < 5) {
                continue;
            }
            float l = Math.min(xa, -xa);
            float r = Math.max(xa, -xa);
            g.rr(l, y - 1.8f, r, y + 1.8f, 1.8f, rc[i % rc.length], FINE);
        }
        float[] edges = {-46f, (float) (-Math.PI / 2 / wv), (float) (Math.PI / 2 / wv), 46f};
        for (int pass = 0; pass < 2; pass++) {
            for (int piece = 0; piece < 3; piece++) {
                float y0 = edges[piece];
                float y1 = edges[piece + 1];
                double mid = wv * (y0 + y1) / 2;
                boolean aFront = Math.cos(mid) > 0;
                for (int strand = 0; strand < 2; strand++) {
                    boolean front = (strand == 0) == aFront;
                    if (front != (pass == 1)) {
                        continue;
                    }
                    float sgn = strand == 0 ? 1 : -1;
                    int steps = 12;
                    float[] pts = new float[(steps + 1) * 2];
                    for (int k = 0; k <= steps; k++) {
                        float y = y0 - 0.8f + (y1 - y0 + 1.6f) * k / steps;
                        pts[k * 2] = sgn * amp * (float) Math.sin(wv * y);
                        pts[k * 2 + 1] = y;
                    }
                    g.b();
                    g.thickSub(4.2f, pts);
                    int col = strand == 0 ? BLUE : 0xFFFF5D73;
                    g.paint(front ? col : ComicInk.shade(col, -0.25f), IN);
                }
            }
        }
        g.pop();
    }

    /* ---------------------------------------------------------------- health */

    private static void heart(G g) {
        g.b();
        heartSub(g, 0, 0);
        g.paint(RED, 0);
        g.b();
        g.m(14, 28);
        g.c(30, 14, 46, -2, 44, -16);
        g.c(46, -2, 36, 16, 6, 38);
        g.z();
        g.tone(ComicInk.shade(RED, -0.2f));
        g.b();
        heartSub(g, 0, 0);
        g.line(OUT);
        g.b();
        g.m(-34, -14);
        g.c(-34, -26, -26, -32, -18, -31);
        g.glint(4f, GLINT);
        g.union(WHITE, IN, () -> g.thickSub(2.6f, -48, 2, -22, 2, -15, -14, -6, 18, 2, -6, 8, 2, 48, 2));
    }

    private static void heartSub(G g, float x, float y) {
        g.m(x, y - 22);
        g.c(x - 8, y - 40, x - 46, y - 40, x - 44, y - 12);
        g.c(x - 42, y + 8, x - 14, y + 24, x, y + 42);
        g.c(x + 14, y + 24, x + 42, y + 8, x + 44, y - 12);
        g.c(x + 46, y - 40, x + 8, y - 40, x, y - 22);
        g.z();
    }

    private static void pill(G g) {
        g.oval(27, 28, 16, 15, ComicInk.shade(OFFWHITE, -0.2f), OUT);
        g.oval(27, 24, 16, 15, WHITE, OUT);
        g.seg(16, 24, 38, 24, IN);
        g.push(-6, -6, -40, 1f);
        g.b();
        g.m(-6, -19);
        g.l(-27, -19);
        g.arc(-27, -6, 13, 13, 270, 90, false);
        g.l(-6, 7);
        g.z();
        g.paint(RED, 0);
        g.b();
        g.m(-6, -19);
        g.l(15, -19);
        g.arc(15, -6, 13, 13, 270, 450, false);
        g.l(-6, 7);
        g.z();
        g.paint(WHITE, 0);
        g.b();
        g.m(-6, 1);
        g.l(15, 1);
        g.arc(15, -6, 13, 13, 30, 90, false);
        g.l(-6, 7);
        g.z();
        g.tone(0xFFD9DEE6);
        g.b();
        g.m(-27, -19);
        g.l(15, -19);
        g.arc(15, -6, 13, 13, 270, 450, false);
        g.l(-27, 7);
        g.arc(-27, -6, 13, 13, 90, 270, false);
        g.z();
        g.line(OUT);
        g.seg(-6, -19, -6, 7, IN);
        g.b();
        g.m(-30, -13);
        g.l(10, -13);
        g.glint(3f, GLINT);
        g.pop();
    }

    /* ---------------------------------------------------------------- civic */

    private static void handshake(G g) {
        int gloveA = WHITE;
        int gloveB = 0xFFFFE2B0;
        g.push(0, 2, -8, 1.04f);
        g.push(-39, 6, -12, 1f);
        g.rr(-46, -11, -32, 23, 3, BLUE, OUT);
        g.pop();
        g.push(39, 6, 12, 1f);
        g.rr(32, -11, 46, 23, 3, ORANGE, OUT);
        g.pop();
        // the hand from the right, behind: its palm meets the other hand
        g.b();
        g.m(35, -8);
        g.c(26, -16, 8, -18, -6, -14);
        g.c(-10, -8, -8, 10, 0, 14);
        g.c(14, 20, 28, 18, 35, 16);
        g.z();
        g.paint(gloveB, OUT);
        // the hand from the left, in front: back of the hand
        g.b();
        g.m(-35, -10);
        g.c(-22, -18, -4, -17, 6, -12);
        g.l(6, 16);
        g.c(-8, 20, -24, 18, -34, 16);
        g.z();
        g.paint(gloveA, OUT);
        // its fingers wrap around the other palm: four stacked bands, the little finger shortest
        float[] reach = {24, 25, 23, 18};
        for (int i = 3; i >= 0; i--) {
            float y = -9 + i * 6.6f;
            g.b();
            g.capsuleSub(-2, y, reach[i], y + 1.2f, 3.6f);
            g.paint(gloveA, IN);
        }
        // the other thumb lies across the back of the front hand
        g.b();
        g.capsuleSub(22, -13, -12, -19, 5);
        g.paint(gloveB, IN);
        g.b();
        g.m(-28, -4);
        g.q(-18, -9, -8, -6);
        g.line(FINE);
        g.b();
        g.m(-28, 4);
        g.q(-20, 8, -12, 6);
        g.lineC(FINE, GREY);
        g.pop();
    }

    private static void ballot(G g) {
        g.rect(-10, -46, 16, -14.5f, WHITE, OUT);
        g.b();
        g.m(-4, -32);
        g.l(1, -26);
        g.l(10, -40);
        g.line(OUT * 1.1f);
        g.b();
        g.m(-4, -32);
        g.l(1, -26);
        g.l(10, -40);
        g.glint(2.4f, GREEN);
        int box = 0xFF3A6FD8;
        g.poly(0xFFB9C9E8, OUT, -36, -8, -26, -20, 44, -20, 34, -8);
        g.poly(DARK, IN, -14, -12, -9, -17, 21, -17, 16, -12);
        g.rect(-10, -46, 16, -14.5f, WHITE, OUT);
        g.b();
        g.m(-4, -32);
        g.l(1, -26);
        g.l(10, -40);
        g.lineC(OUT, GREEN);
        g.poly(ComicInk.shade(box, -0.25f), OUT, 34, -8, 44, -20, 44, 30, 34, 42);
        g.rect(-36, -8, 34, 42, box, OUT);
        g.circ(-1, 17, 12, WHITE, IN);
        g.b();
        g.starSub(-1, 17.5f, 8, 3.4f, 5, -90);
        g.paint(box, FINE);
    }

    private static void gavel(G g) {
        int wood = 0xFF8D5631;
        g.b();
        g.m(-34, 30);
        g.l(-34, 38);
        g.arc(-8, 38, 26, 7, 180, 0, false);
        g.l(18, 30);
        g.arc(-8, 30, 26, 7, 0, 180, false);
        g.z();
        g.paint(ComicInk.shade(wood, -0.25f), OUT);
        g.oval(-8, 30, 26, 7, wood, IN);
        g.push(6, -8, -38, 1f);
        g.rr(2.5f, -10, 9.5f, 46, 3.5f, 0xFFC08550, OUT);
        g.rr(-20, -30, 32, -10, 5, wood, OUT);
        g.rect(-20, -31, -12, -9, GOLD, IN);
        g.rect(24, -31, 32, -9, GOLD, IN);
        g.b();
        g.m(-10, -26);
        g.l(22, -26);
        g.glint(2.4f, 0x88FFFFFF);
        g.pop();
    }

    private static void flag(G g) {
        g.b();
        g.m(-29, -38);
        g.c(-8, -46, 14, -22, 47, -16);
        g.c(18, -8, 0, 8, -29, 6);
        g.z();
        g.paint(RED, 0);
        g.b();
        g.m(-29, -6);
        g.c(-10, -14, 10, -10, 47, -16);
        g.c(18, -8, 0, 8, -29, 6);
        g.z();
        g.tone(ComicInk.shade(RED, -0.18f));
        g.b();
        g.m(-29, -38);
        g.c(-8, -46, 14, -22, 47, -16);
        g.c(18, -8, 0, 8, -29, 6);
        g.z();
        g.line(OUT);
        g.b();
        g.starSub(-14, -17, 7.5f, 3.2f, 5, -90);
        g.paint(WHITE, IN);
        g.rr(-34, -42, -28, 48, 3, 0xFF6B4A33, OUT);
        g.circ(-31, -44, 4.5f, GOLD, IN);
    }

    private static void calendar(G g) {
        g.rr(-38, -34, 38, 42, 5, WHITE, OUT);
        g.b();
        g.m(-38, -14);
        g.l(-38, -29);
        g.q(-38, -34, -33, -34);
        g.l(33, -34);
        g.q(38, -34, 38, -29);
        g.l(38, -14);
        g.z();
        g.paint(RED, 0);
        g.seg(-38, -14, 38, -14, IN);
        g.b();
        g.rrSub(-38, -34, 38, 42, 5);
        g.line(OUT);
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 5; c++) {
                float x0 = -31 + c * 13;
                float y0 = -7 + r * 12;
                boolean today = r == 1 && c == 3;
                g.rr(x0, y0, x0 + 9, y0 + 8, 1.5f, today ? RED : 0xFFE4E9F0, FINE);
            }
        }
        g.b();
        g.ovalSub(12.5f, 9, 9, 8, false);
        g.line(IN);
        g.rr(-25, -42, -18, -26, 3.5f, GREY, IN);
        g.rr(18, -42, 25, -26, 3.5f, GREY, IN);
    }

    private static void lightbulb(G g) {
        g.push(0, 0, 0, 0.9f);
        g.move(0, 5);
        g.b();
        for (int i = 0; i < 7; i++) {
            float a = -180 + i * 30;
            g.m(polX(35, a), polY(35, a) - 19);
            g.l(polX(43, a), polY(43, a) - 19);
        }
        g.line(OUT);
        g.b();
        bulbSub(g);
        g.paint(YELLOW, 0);
        g.b();
        g.circSub(-4, -24, 14);
        g.tone(0x66FFFFFF);
        g.b();
        bulbSub(g);
        g.line(OUT);
        g.b();
        g.m(-6, 14);
        g.l(-6, 0);
        g.l(-10, -10);
        g.q(-5, -18, 0, -10);
        g.q(5, -18, 10, -10);
        g.l(6, 0);
        g.l(6, 14);
        g.lineC(IN, 0xFFE07A1F);
        g.rr(-13, 13, 13, 30, 3, GREY, OUT);
        g.b();
        g.m(-13, 19);
        g.l(13, 17);
        g.m(-13, 25);
        g.l(13, 23);
        g.line(IN);
        g.poly(DARK, IN, -8, 30, 8, 30, 4, 37, -4, 37);
        g.b();
        g.arc(0, -20, 21, 21, 195, 245, true);
        g.glint(3f, GLINT);
        g.pop();
    }

    private static void bulbSub(G g) {
        g.m(-12, 14);
        g.c(-12, 4, -28, -4, -28, -20);
        g.c(-28, -36, -15, -46, 0, -46);
        g.c(15, -46, 28, -36, 28, -20);
        g.c(28, -4, 12, 4, 12, 14);
        g.z();
    }

    private static void fire(G g) {
        g.b();
        g.m(0, 46);
        g.c(-26, 46, -40, 26, -32, 2);
        g.c(-28, -10, -18, -16, -18, -30);
        g.c(-8, -22, -4, -14, -4, -8);
        g.c(-2, -24, 6, -38, 2, -50);
        g.c(16, -40, 24, -26, 20, -10);
        g.c(26, -16, 28, -22, 28, -28);
        g.c(38, -14, 42, 6, 34, 22);
        g.c(28, 38, 16, 46, 0, 46);
        g.z();
        g.paint(0xFFF0452E, OUT);
        g.b();
        g.m(0, 46);
        g.c(-18, 46, -26, 30, -20, 14);
        g.c(-16, 4, -8, 0, -8, -10);
        g.c(0, -4, 2, 4, 2, 8);
        g.c(6, -2, 12, -10, 10, -20);
        g.c(22, -8, 26, 10, 22, 24);
        g.c(18, 38, 10, 46, 0, 46);
        g.z();
        g.paint(ORANGE, IN);
        g.b();
        g.m(0, 46);
        g.c(-10, 46, -14, 36, -10, 26);
        g.c(-6, 18, 0, 14, 0, 8);
        g.c(6, 16, 12, 24, 10, 34);
        g.c(9, 42, 5, 46, 0, 46);
        g.z();
        g.paint(0xFFFFE680, FINE);
    }

    private static void water(G g) {
        int drop = 0xFF3A9BF0;
        g.push(36, -30, 0, 0.28f);
        g.b();
        dropSub(g, 36, -30);
        g.paint(drop, OUT);
        g.pop();
        g.push(-38, 30, 0, 0.22f);
        g.b();
        dropSub(g, -38, 30);
        g.paint(drop, OUT);
        g.pop();
        g.b();
        dropSub(g, 0, 0);
        g.paint(drop, 0);
        g.b();
        g.m(22, 4);
        g.c(30, 20, 22, 40, 2, 43);
        g.c(18, 34, 24, 20, 22, 4);
        g.z();
        g.tone(ComicInk.shade(drop, -0.25f));
        g.b();
        dropSub(g, 0, 0);
        g.line(OUT);
        g.b();
        g.m(-18, 16);
        g.c(-20, 4, -14, -8, -8, -16);
        g.glint(4.5f, GLINT);
        g.b();
        g.circSub(-17, 25, 2.4f);
        g.tone(GLINT);
    }

    private static void dropSub(G g, float x, float y) {
        g.m(x, y - 46);
        g.c(x + 8, y - 30, x + 30, y - 8, x + 30, y + 14);
        g.c(x + 30, y + 32, x + 16, y + 44, x, y + 44);
        g.c(x - 16, y + 44, x - 30, y + 32, x - 30, y + 14);
        g.c(x - 30, y - 8, x - 8, y - 30, x, y - 46);
        g.z();
    }

    private static void house(G g) {
        int brick = 0xFFB5462F;
        g.rect(16, -40, 26, -16, brick, OUT);
        g.b();
        g.polySub(-32, 44, -32, -2, 0, -30, 32, -2, 32, 44);
        g.paint(CREAM, 0);
        g.b();
        g.polySub(22, 44, 22, -11, 32, -2, 32, 44);
        g.tone(ComicInk.shade(CREAM, -0.15f));
        g.b();
        g.polySub(-32, 44, -32, -2, 0, -30, 32, -2, 32, 44);
        g.line(OUT);
        g.poly(RED, OUT, -46, 2, 0, -44, 46, 2, 38, 8, 0, -30, -38, 8);
        g.rr(-8, 18, 8, 44, 2, BROWN, IN);
        g.circ(4, 32, 1.6f, GOLD, 0);
        for (int s = -1; s <= 1; s += 2) {
            float x0 = s < 0 ? -27 : 14;
            g.rect(x0, 8, x0 + 13, 20, SKY, IN);
            g.b();
            g.m(x0 + 6.5f, 8);
            g.l(x0 + 6.5f, 20);
            g.m(x0, 14);
            g.l(x0 + 13, 14);
            g.line(FINE);
        }
        g.circ(0, -12, 5, SKY, IN);
        g.seg(-46, 44, 46, 44, OUT);
    }

    private static void paw(G g) {
        int c = 0xFF7A4A2B;
        g.b();
        g.m(0, 4);
        g.c(10, 4, 27, 17, 27, 29);
        g.c(27, 41, 14, 45, 0, 41);
        g.c(-14, 45, -27, 41, -27, 29);
        g.c(-27, 17, -10, 4, 0, 4);
        g.z();
        g.paint(c, OUT);
        float[][] toes = {{-31, -6, -25}, {-11, -25, -8}, {11, -25, 8}, {31, -6, 25}};
        for (float[] t : toes) {
            g.push(t[0], t[1], t[2], 1f);
            g.b();
            g.ovalSub(t[0], t[1], 8.5f, 11.5f, false);
            g.paint(c, OUT);
            g.b();
            g.arc(t[0], t[1], 5, 7.5f, 200, 260, true);
            g.glint(2.2f, 0x77FFFFFF);
            g.pop();
        }
        g.b();
        g.arc(0, 26, 18, 13, 200, 250, true);
        g.glint(2.6f, 0x77FFFFFF);
    }

    private static void game(G g) {
        int body = 0xFF4A5064;
        g.b();
        padSub(g);
        g.paint(body, 0);
        g.b();
        g.m(-48, 12);
        g.c(-50, 24, -48, 34, -38, 36);
        g.c(-30, 38, -24, 30, -18, 22);
        g.l(18, 22);
        g.c(24, 30, 30, 38, 38, 36);
        g.c(48, 34, 50, 24, 48, 12);
        g.c(30, 18, -30, 18, -48, 12);
        g.z();
        g.tone(ComicInk.shade(body, -0.25f));
        g.b();
        padSub(g);
        g.line(OUT);
        g.b();
        g.polySub(-29, -9, -23, -9, -23, -4, -18, -4, -18, 2, -23, 2, -23, 7, -29, 7, -29, 2, -34, 2, -34, -4, -29, -4);
        g.paint(DARK, IN);
        int[] bc = {YELLOW, RED, GREEN, SKY};
        float[][] bp = {{26, -9}, {33, -2}, {26, 5}, {19, -2}};
        for (int i = 0; i < 4; i++) {
            g.circ(bp[i][0], bp[i][1], 3.6f, bc[i], FINE);
        }
        g.rr(-8, -12, -2, -9, 1.2f, GREY, FINE);
        g.rr(2, -12, 8, -9, 1.2f, GREY, FINE);
        g.circ(-10, 10, 6, DARK, IN);
        g.circ(10, 10, 6, DARK, IN);
        g.b();
        g.m(-30, -16);
        g.l(30, -16);
        g.glint(2.2f, 0x66FFFFFF);
    }

    private static void padSub(G g) {
        g.m(-24, -20);
        g.l(24, -20);
        g.c(38, -20, 46, -10, 48, 6);
        g.c(50, 22, 48, 34, 38, 36);
        g.c(30, 38, 24, 30, 18, 22);
        g.l(-18, 22);
        g.c(-24, 30, -30, 38, -38, 36);
        g.c(-48, 34, -50, 22, -48, 6);
        g.c(-46, -10, -38, -20, -24, -20);
        g.z();
    }

    private static void camera(G g) {
        int body = 0xFF3C4250;
        g.poly(body, OUT, -14, -24, -8, -34, 14, -34, 20, -24);
        g.rr(24, -30, 34, -23, 1.5f, RED, IN);
        g.b();
        g.rrSub(-44, -24, 44, 32, 7);
        g.paint(body, 0);
        g.b();
        g.rectSub(-44, -12, 44, 22);
        g.tone(ComicInk.shade(body, -0.3f));
        g.b();
        g.rrSub(-44, -24, 44, 32, 7);
        g.line(OUT);
        g.rr(-38, -20, -26, -14, 1.5f, WHITE, FINE);
        g.circ(2, 4, 23, SILVER, OUT);
        g.circ(2, 4, 16, DARK, IN);
        g.circ(2, 4, 10, 0xFF3A6FD8, IN);
        g.b();
        g.circSub(-2, 0, 3.4f);
        g.tone(0xDDFFFFFF);
        g.b();
        g.arc(2, 4, 19.5f, 19.5f, 200, 250, true);
        g.glint(2.4f, GLINT);
        g.circ(37, -16, 2.4f, RED, 0);
    }

    private static void megaphone(G g) {
        g.push(-4, 4, -16, 1f);
        g.poly(DARK, IN, -16, 4, -8, 4, -12, 24, -20, 24);
        g.rect(-38, -8, -26, 4, DARK, IN);
        g.poly(RED, OUT, -26, -9, 22, -30, 22, 22, -26, 4);
        g.poly(WHITE, IN, 8, -23.9f, 13, -26.1f, 13, 18.6f, 8, 16.75f);
        g.oval(22, -4, 6, 26, ComicInk.shade(RED, -0.15f), OUT);
        g.oval(23, -4, 3.4f, 21, DARK, IN);
        g.pop();
        g.b();
        g.arc(22, -10, 10, 10, -40, 40, true);
        g.arc(22, -10, 18, 18, -42, 42, true);
        g.arc(22, -10, 26, 26, -44, 44, true);
        g.line(IN * 1.3f);
    }

    private static void newspaper(G g) {
        ComicInk ink = g.ink;
        ink.pen.save();
        ink.pen.translate(g.X(0, 0), g.Y(0, 0));
        ink.pen.rotate(-7);
        ink.pen.translate(-g.X(0, 0), -g.Y(0, 0));
        g.rect(-30, -38, 42, 42, 0xFFE9E4D8, OUT);
        g.rect(-40, -44, 32, 38, 0xFFF8F5EE, OUT);
        ink.text("NEWS", g.X(-34, 0), g.Y(0, -27), 15 * g.k(), ComicPen.FONT_SFX);
        g.b();
        g.m(-34, -23);
        g.l(26, -23);
        g.m(-34, -20.5f);
        g.l(26, -20.5f);
        g.line(FINE);
        g.rr(-34, -16, 24, -11, 1.2f, DARK, 0);
        g.rect(-34, -6, -6, 18, SKY, IN);
        g.poly(LEAF, FINE, -32, 16, -22, 4, -14, 12, -10, 8, -7.5f, 16);
        g.circ(-13, 0, 2.6f, YELLOW, FINE);
        g.b();
        float[] lens = {24, 22, 24, 18, 24, 20};
        for (int i = 0; i < 6; i++) {
            float y = -4 + i * 4.2f;
            g.m(-2, y);
            g.l(-2 + lens[i], y);
        }
        for (int i = 0; i < 3; i++) {
            float y = 23 + i * 4.4f;
            g.m(-34, y);
            g.l(i == 2 ? 6 : 26, y);
        }
        g.line(FINE * 1.1f);
        ink.pen.restore();
    }

    private static void gear(G g) {
        int small = ORANGE;
        g.b();
        g.gearSub(27, 25, 13, 19, 8, 8);
        g.paint(small, OUT);
        g.circ(27, 25, 5, DARK, IN);
        int steel = 0xFFAEB8C6;
        g.b();
        g.gearSub(-6, -6, 27, 38, 10, 0);
        g.paint(steel, 0);
        g.b();
        g.crescentSub(-6, -6, 30, -9, -9, 30);
        g.tone(ComicInk.shade(steel, -0.2f));
        g.b();
        g.gearSub(-6, -6, 27, 38, 10, 0);
        g.line(OUT);
        g.circ(-6, -6, 14, ComicInk.shade(steel, 0.25f), IN);
        g.circ(-6, -6, 7.5f, DARK, IN);
        g.b();
        g.arc(-6, -6, 22, 22, 200, 245, true);
        g.glint(2.6f, GLINT);
    }

    /* ---------------------------------------------------------------- geometry */

    private static float polX(float r, float deg) {
        return r * (float) Math.cos(Math.toRadians(deg));
    }

    private static float polY(float r, float deg) {
        return r * (float) Math.sin(Math.toRadians(deg));
    }

    /** A sub-path builder, for {@link G#union}. */
    private interface Part {
        void add();
    }

    /**
     * The icon grid: maps the -50..50 square around (cx, cy) to pixels, with a stack of rotations
     * and scales applied while the path is built (no canvas transforms, so clips and gradients
     * stay simple). Line weights are in ComicInk units, scaled with the icon size.
     */
    private static final class G {
        final ComicInk ink;
        private final float k0;
        private final float wk;
        private float ox;
        private float oy;
        private float ca = 1;
        private float sa = 0;
        private float sc = 1;
        private final float[] st = new float[60];
        private int sp;

        G(ComicInk ink, float cx, float cy, float size) {
            this.ink = ink;
            this.k0 = size / 100f;
            this.ox = cx;
            this.oy = cy;
            this.wk = Math.max(0.3f, Math.min(1.6f, size / (0.56f * ink.h)));
        }

        float k() {
            return k0 * sc;
        }

        float X(float a, float b) {
            return ox + (a * ca - b * sa) * k0 * sc;
        }

        float Y(float a, float b) {
            return oy + (a * sa + b * ca) * k0 * sc;
        }

        /** Rotate (degrees, clockwise) and scale about the grid point (px, py). Undo with pop. */
        void push(float px, float py, float deg, float s) {
            st[sp++] = ox;
            st[sp++] = oy;
            st[sp++] = ca;
            st[sp++] = sa;
            st[sp++] = sc;
            float wx = X(px, py);
            float wy = Y(px, py);
            double ang = Math.atan2(sa, ca) + Math.toRadians(deg);
            ca = (float) Math.cos(ang);
            sa = (float) Math.sin(ang);
            sc *= s;
            ox = wx - (px * ca - py * sa) * k0 * sc;
            oy = wy - (px * sa + py * ca) * k0 * sc;
        }

        /** Shift the grid by (dx, dy) of its own units; use inside a push/pop pair. */
        void move(float dx, float dy) {
            ox += (dx * ca - dy * sa) * k0 * sc;
            oy += (dx * sa + dy * ca) * k0 * sc;
        }

        void pop() {
            sc = st[--sp];
            sa = st[--sp];
            ca = st[--sp];
            oy = st[--sp];
            ox = st[--sp];
        }

        /* path verbs on the grid */

        void b() {
            ink.begin();
        }

        void m(float a, float b) {
            ink.moveTo(X(a, b), Y(a, b));
        }

        void l(float a, float b) {
            ink.lineTo(X(a, b), Y(a, b));
        }

        void q(float a, float b, float c, float d) {
            ink.quadTo(X(a, b), Y(a, b), X(c, d), Y(c, d));
        }

        void c(float a, float b, float c, float d, float e, float f) {
            ink.cubicTo(X(a, b), Y(a, b), X(c, d), Y(c, d), X(e, f), Y(e, f));
        }

        void z() {
            ink.close();
        }

        /** Elliptical arc from a0 to a1 degrees (0 = +x, 90 = down), as cubics. */
        void arc(float cx, float cy, float rx, float ry, float a0, float a1, boolean move) {
            int n = (int) Math.ceil(Math.abs(a1 - a0) / 90f - 1e-3f);
            if (n < 1) {
                n = 1;
            }
            double d = Math.toRadians((a1 - a0) / n);
            double kap = 4.0 / 3.0 * Math.tan(d / 4);
            double a = Math.toRadians(a0);
            float sx = cx + rx * (float) Math.cos(a);
            float sy = cy + ry * (float) Math.sin(a);
            if (move) {
                m(sx, sy);
            } else {
                l(sx, sy);
            }
            for (int i = 0; i < n; i++) {
                double e = a + d;
                float c1x = (float) (cx + rx * (Math.cos(a) - kap * Math.sin(a)));
                float c1y = (float) (cy + ry * (Math.sin(a) + kap * Math.cos(a)));
                float c2x = (float) (cx + rx * (Math.cos(e) + kap * Math.sin(e)));
                float c2y = (float) (cy + ry * (Math.sin(e) - kap * Math.cos(e)));
                c(c1x, c1y, c2x, c2y, cx + rx * (float) Math.cos(e), cy + ry * (float) Math.sin(e));
                a = e;
            }
        }

        /** A circular arc from {@code from} to {@code to} that passes through angle {@code via}. */
        void arcVia(float cx, float cy, float r, float from, float to, float via, boolean move) {
            float sweep = norm360(to - from);
            float off = norm360(via - from);
            if (off > sweep) {
                sweep -= 360;
            }
            arc(cx, cy, r, r, from, from + sweep, move);
        }

        private static float norm360(float a) {
            a %= 360;
            return a < 0 ? a + 360 : a;
        }

        /* sub-paths: add to the current path without beginning a new one */

        void ovalSub(float cx, float cy, float rx, float ry, boolean ccw) {
            if (ccw) {
                arc(cx, cy, rx, ry, 270, -90, true);
            } else {
                arc(cx, cy, rx, ry, -90, 270, true);
            }
            z();
        }

        void circSub(float cx, float cy, float r) {
            ovalSub(cx, cy, r, r, false);
        }

        void rectSub(float l, float t, float r, float b) {
            m(l, t);
            l(r, t);
            l(r, b);
            l(l, b);
            z();
        }

        void rrSub(float l, float t, float r, float b, float rad) {
            rad = Math.min(rad, Math.min((r - l) / 2f, (b - t) / 2f));
            m(l + rad, t);
            l(r - rad, t);
            q(r, t, r, t + rad);
            l(r, b - rad);
            q(r, b, r - rad, b);
            l(l + rad, b);
            q(l, b, l, b - rad);
            l(l, t + rad);
            q(l, t, l + rad, t);
            z();
        }

        void polySub(float... xy) {
            m(xy[0], xy[1]);
            for (int i = 2; i + 1 < xy.length; i += 2) {
                l(xy[i], xy[i + 1]);
            }
            z();
        }

        void starSub(float cx, float cy, float ro, float ri, int n, float rot) {
            for (int i = 0; i < n * 2; i++) {
                double a = Math.toRadians(rot + i * 180.0 / n);
                float r = (i % 2 == 0) ? ro : ri;
                float x = cx + (float) Math.cos(a) * r;
                float y = cy + (float) Math.sin(a) * r;
                if (i == 0) {
                    m(x, y);
                } else {
                    l(x, y);
                }
            }
            z();
        }

        /** A pointed ray from radius r0 to r1 at angle deg, half as wide as hw at its base. */
        void rayTriSub(float cx, float cy, float r0, float r1, float deg, float hw) {
            double a = Math.toRadians(deg);
            float ux = (float) Math.cos(a);
            float uy = (float) Math.sin(a);
            m(cx + ux * r0 - uy * hw, cy + uy * r0 + ux * hw);
            l(cx + ux * r1, cy + uy * r1);
            l(cx + ux * r0 + uy * hw, cy + uy * r0 - ux * hw);
            z();
        }

        void capsuleSub(float x1, float y1, float x2, float y2, float r) {
            float a = (float) Math.toDegrees(Math.atan2(y2 - y1, x2 - x1));
            arc(x2, y2, r, r, a - 90, a + 90, true);
            arc(x1, y1, r, r, a + 90, a + 270, false);
            z();
        }

        /** The part of circle 1 that circle 2 does not cover (a crescent). */
        void crescentSub(float cx, float cy, float r1, float dx, float dy, float r2) {
            float d = (float) Math.hypot(dx, dy);
            float ux = dx / d;
            float uy = dy / d;
            float a = (r1 * r1 - r2 * r2 + d * d) / (2 * d);
            float hh = (float) Math.sqrt(Math.max(0, r1 * r1 - a * a));
            float p1x = a * ux - hh * uy;
            float p1y = a * uy + hh * ux;
            float p2x = a * ux + hh * uy;
            float p2y = a * uy - hh * ux;
            float far = deg(-uy, -ux);
            arcVia(cx, cy, r1, deg(p1y, p1x), deg(p2y, p2x), far, true);
            arcVia(cx + dx, cy + dy, r2, deg(p2y - dy, p2x - dx), deg(p1y - dy, p1x - dx), far, false);
            z();
        }

        private static float deg(float y, float x) {
            return (float) Math.toDegrees(Math.atan2(y, x));
        }

        /** A polyline as a closed outline of half-width hw, mitred at the joins. */
        void thickSub(float hw, float... p) {
            int n = p.length / 2;
            float[] lx = new float[n];
            float[] ly = new float[n];
            float[] rx = new float[n];
            float[] ry = new float[n];
            for (int i = 0; i < n; i++) {
                float nx;
                float ny;
                if (i == 0 || i == n - 1) {
                    int s = i == 0 ? 0 : n - 2;
                    float dx = p[s * 2 + 2] - p[s * 2];
                    float dy = p[s * 2 + 3] - p[s * 2 + 1];
                    float len = (float) Math.hypot(dx, dy);
                    nx = dy / len;
                    ny = -dx / len;
                } else {
                    float dx1 = p[i * 2] - p[i * 2 - 2];
                    float dy1 = p[i * 2 + 1] - p[i * 2 - 1];
                    float l1 = (float) Math.hypot(dx1, dy1);
                    float dx2 = p[i * 2 + 2] - p[i * 2];
                    float dy2 = p[i * 2 + 3] - p[i * 2 + 1];
                    float l2 = (float) Math.hypot(dx2, dy2);
                    float n1x = dy1 / l1;
                    float n1y = -dx1 / l1;
                    float mx = n1x + dy2 / l2;
                    float my = n1y - dx2 / l2;
                    float ml = (float) Math.hypot(mx, my);
                    mx /= ml;
                    my /= ml;
                    float dot = Math.max(0.35f, mx * n1x + my * n1y);
                    nx = mx / dot;
                    ny = my / dot;
                }
                lx[i] = p[i * 2] + nx * hw;
                ly[i] = p[i * 2 + 1] + ny * hw;
                rx[i] = p[i * 2] - nx * hw;
                ry[i] = p[i * 2 + 1] - ny * hw;
            }
            m(lx[0], ly[0]);
            for (int i = 1; i < n; i++) {
                l(lx[i], ly[i]);
            }
            for (int i = n - 1; i >= 0; i--) {
                l(rx[i], ry[i]);
            }
            z();
        }

        /** A thick polyline ending in an arrowhead. */
        void arrowSub(float hw, float headLen, float headHalf, float... p) {
            thickSub(hw, p);
            int n = p.length / 2;
            float ex = p[n * 2 - 2];
            float ey = p[n * 2 - 1];
            float dx = ex - p[n * 2 - 4];
            float dy = ey - p[n * 2 - 3];
            float len = (float) Math.hypot(dx, dy);
            dx /= len;
            dy /= len;
            m(ex + dy * headHalf, ey - dx * headHalf);
            l(ex + dx * headLen, ey + dy * headLen);
            l(ex - dy * headHalf, ey + dx * headHalf);
            z();
        }

        /** A cog: n teeth between radii rIn and rOut, the first at angle phase. */
        void gearSub(float cx, float cy, float rIn, float rOut, int n, float phase) {
            float step = 360f / n;
            float hr = step * 0.26f;
            float ht = step * 0.16f;
            for (int i = 0; i < n; i++) {
                float a = phase + i * step;
                if (i == 0) {
                    m(cx + polX(rIn, a - hr), cy + polY(rIn, a - hr));
                }
                l(cx + polX(rOut, a - ht), cy + polY(rOut, a - ht));
                l(cx + polX(rOut, a + ht), cy + polY(rOut, a + ht));
                l(cx + polX(rIn, a + hr), cy + polY(rIn, a + hr));
                arc(cx, cy, rIn, rIn, a + hr, a + step - hr, false);
            }
            z();
        }

        /* painting */

        void paint(int fill, float w) {
            if (w > 0) {
                ink.shape(fill, w * wk);
            } else {
                ink.fillOnly(fill);
            }
        }

        void line(float w) {
            ink.lineOnly(w * wk);
        }

        void lineC(float w, int colour) {
            ink.lineOnly(w * wk, colour);
        }

        void tone(int colour) {
            ink.colourFill(colour);
        }

        void glint(float w, int colour) {
            ink.colourLine(w * wk, colour);
        }

        void grad(int top, int bottom, float y0, float y1) {
            ink.gradient(top, bottom, Y(0, y0), Y(0, y1));
        }

        /**
         * Several parts filled as one shape with one outline: every part is stroked double-width,
         * then every part is filled, which covers the strokes inside the union.
         */
        void union(int fill, float w, Part... parts) {
            b();
            for (Part p : parts) {
                p.add();
            }
            ink.lineOnly(2 * w * wk);
            for (Part p : parts) {
                b();
                p.add();
                ink.fillOnly(fill);
            }
        }

        /* shapes */

        void rect(float l, float t, float r, float b, int fill, float w) {
            b();
            rectSub(l, t, r, b);
            paint(fill, w);
        }

        void rr(float l, float t, float r, float b, float rad, int fill, float w) {
            b();
            rrSub(l, t, r, b, rad);
            paint(fill, w);
        }

        void oval(float cx, float cy, float rx, float ry, int fill, float w) {
            b();
            ovalSub(cx, cy, rx, ry, false);
            paint(fill, w);
        }

        void circ(float cx, float cy, float r, int fill, float w) {
            oval(cx, cy, r, r, fill, w);
        }

        void poly(int fill, float w, float... xy) {
            b();
            polySub(xy);
            paint(fill, w);
        }

        void seg(float x1, float y1, float x2, float y2, float w) {
            b();
            m(x1, y1);
            l(x2, y2);
            line(w);
        }
    }
}
