package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The words on a panel: caption box, speech bubbles, the sound effect, and a news headline. Laid
 * out from the speakers' head anchors so tails point at the right mouth and bubbles stay off
 * faces, then drawn one element at a time - the game pops each element in on its own stroke.
 *
 * <p>Sizes are fractions of the panel height and were set for reading from the seat: on the
 * tablet a panel is about 420 px tall, so bubble lettering is about 28 px, a little bigger than
 * ZONE ROW's figures, which the rower has never complained about.
 */
final class ComicLetters {

    static final int CAPTION = 0;
    static final int BUBBLE = 1;
    static final int SFX = 2;
    static final int HEADLINE = 3;
    static final int KICKER = 4;

    private ComicLetters() {
    }

    /** One laid-out piece of lettering. Bounds cover everything it draws, tail and outline included. */
    static final class Element {
        int kind;
        float l;
        float t;
        float r;
        float b;
        /** The box (bubble, caption, banner) without its tail. */
        float bl;
        float bt;
        float br;
        float bb;
        String[] lines = new String[0];
        float size;
        int font = ComicPen.FONT_LETTER;
        String style = "say";
        boolean tail;
        float tailX;
        float tailY;
        float angle;
        float cx;
        float cy;
        /** A daily category's colour (kicker tag, headline bar), or 0. */
        int fill;

        float area() {
            return (r - l) * (b - t);
        }
    }

    static float letterSize(float h) {
        return Math.max(13f, h * 0.066f);
    }

    /* ---------------------------------------------------------------- layout */

    /**
     * Places everything for one panel. {@code sfxScale} (about 0.7-1.3) sizes the sound effect from
     * how hard the stroke that pops it was pulled; the layout leaves room for the largest.
     */
    static List<Element> layout(ComicPen pen, float w, float h, ComicIssue.Panel p,
                                Map<String, float[]> anchors, float sfxScale) {
        List<Element> out = new ArrayList<>();
        float pad = h * 0.035f;
        float size = letterSize(h);

        Element headline = null;
        if (!p.headline.isEmpty()) {
            headline = new Element();
            headline.kind = HEADLINE;
            headline.font = ComicPen.FONT_SFX;
            headline.size = h * 0.085f;
            headline.lines = wrap(pen, upper(p.headline), w * 0.86f, headline.size, headline.font, 2);
            if (headline.lines.length > 1 && widest(pen, headline.lines, headline.size, headline.font) > w * 0.86f) {
                headline.size *= 0.85f;
            }
            float lh = headline.size * 1.08f;
            float bh = headline.lines.length * lh + headline.size * 0.5f;
            headline.bl = pad;
            headline.br = w - pad;
            headline.bb = h - pad;
            headline.bt = headline.bb - bh;
            headline.fill = ComicVocab.categoryColour(p.kicker);
            box(headline, 4f);
        }

        Element caption = null;
        if (!p.caption.isEmpty()) {
            caption = new Element();
            caption.kind = CAPTION;
            caption.size = size * 0.88f;
            boolean news = "icon".equals(p.scene);
            // News panels: the picture is on the left, so the words take the right-hand column.
            float maxW = w * (news ? 0.5f : headline != null ? 0.62f : 0.52f);
            caption.lines = balance(pen, upper(p.caption), maxW, caption.size, caption.font, news ? 5 : 4);
            float tw = widest(pen, caption.lines, caption.size, caption.font);
            float bw = tw + caption.size * 1.1f;
            float bh = caption.lines.length * caption.size * 1.12f + caption.size * 0.7f;
            caption.bl = news ? w * 0.46f : pad * 0.6f;
            caption.br = caption.bl + bw;
            if (p.captionBottom && headline == null) {
                caption.bb = h - pad * 0.6f;
                caption.bt = caption.bb - bh;
            } else {
                caption.bt = pad * 0.6f;
                caption.bb = caption.bt + bh;
            }
            box(caption, 4f);
            out.add(caption);
        }

        Element kicker = null;
        if (!p.kicker.isEmpty()) {
            kicker = new Element();
            kicker.kind = KICKER;
            kicker.font = ComicPen.FONT_SFX;
            kicker.fill = ComicVocab.categoryColour(p.kicker);
            // A category is the first thing read on a daily panel: a bigger tag in its own colour.
            kicker.size = h * (kicker.fill != 0 ? 0.068f : 0.055f);
            kicker.lines = new String[]{upper(p.kicker.trim())};
            float kw = pen.textWidth(kicker.lines[0], kicker.size, kicker.font) + kicker.size * 1.2f;
            if ("icon".equals(p.scene)) {
                kicker.bl = pad * 0.6f;
                kicker.br = kicker.bl + kw;
            } else {
                kicker.br = w - pad * 0.6f;
                kicker.bl = kicker.br - kw;
            }
            kicker.bt = pad * 0.6f;
            kicker.bb = kicker.bt + kicker.size * 1.6f;
            box(kicker, 3f);
            out.add(kicker);
        }

        List<Element> placed = new ArrayList<>();
        if (caption != null) {
            placed.add(caption);
        }
        if (kicker != null) {
            placed.add(kicker);
        }
        if (headline != null) {
            placed.add(headline);
        }
        for (int i = 0; i < p.say.size() && i < ComicIssue.MAX_SAYS; i++) {
            ComicIssue.Say s = p.say.get(i);
            Element e = bubble(pen, w, h, s, anchors, placed, i, size, pad);
            placed.add(e);
            out.add(e);
        }
        if (!p.sfx.isEmpty()) {
            Element e = sfx(pen, w, h, p, placed, anchors, sfxScale);
            placed.add(e);
            out.add(e);
        }
        if (headline != null) {
            out.add(headline);
        }
        // A news panel pops in reading order - what kind of story, the headline, then the detail -
        // one per stroke. A story panel keeps caption, bubbles, sound effect.
        if ("icon".equals(p.scene)) {
            List<Element> ordered = new ArrayList<>();
            if (kicker != null) {
                ordered.add(kicker);
            }
            if (headline != null) {
                ordered.add(headline);
            }
            for (Element e : out) {
                if (e != kicker && e != headline) {
                    ordered.add(e);
                }
            }
            return ordered;
        }
        return out;
    }

    private static Element bubble(ComicPen pen, float w, float h, ComicIssue.Say s,
                                  Map<String, float[]> anchors, List<Element> placed, int index,
                                  float size, float pad) {
        Element e = new Element();
        e.kind = BUBBLE;
        e.style = s.style;
        e.size = "whisper".equals(s.style) ? size * 0.9f : size;
        e.font = ComicPen.FONT_LETTER;
        String text = upper(s.text);
        float maxW = w * 0.36f;
        e.lines = balance(pen, text, maxW, e.size, e.font, 5);
        float tw = widest(pen, e.lines, e.size, e.font);
        float lh = e.size * 1.1f;
        float th = e.lines.length * lh;
        boolean cloud = "think".equals(s.style);
        boolean spiky = "shout".equals(s.style);
        float padX = e.size * (cloud ? 1.3f : spiky ? 1.25f : 0.95f);
        float padY = e.size * (cloud ? 0.95f : spiky ? 0.95f : 0.6f);
        float bw = tw + padX * 2;
        float bh = th + padY * 2;

        // Where the tail should point.
        float[] head = anchors.get(s.who);
        boolean off = "off".equals(s.who);
        float targetX;
        if (head != null) {
            targetX = head[0];
        } else if (off) {
            targetX = w * 0.96f;
        } else {
            targetX = w * (index == 0 ? 0.3f : 0.7f);
        }

        // Search a grid of spots. Score: covering words (worst), covering faces (bad), sitting
        // lower than the speaker's head (a bubble on the body), a tail that crosses other words or
        // another tail, distance from the speaker, and height (bubbles read best high up).
        float best = Float.MAX_VALUE;
        float bestX = pad;
        float bestY = pad;
        float hx = head != null ? head[0] : targetX;
        float hy = head != null ? head[1] : h * 0.5f;
        for (int gx = 0; gx <= 24; gx++) {
            float x0 = pad * 0.6f + Math.max(0f, w - pad * 1.2f - bw) * gx / 24f;
            for (int gy = 0; gy <= 9; gy++) {
                float y0 = pad * 0.6f + Math.max(0f, h - pad * 1.2f - bh) * gy / 9f * 0.8f;
                float cxb = x0 + bw / 2f;
                float cyb = y0 + bh / 2f;
                float score = 0;
                for (Element o : placed) {
                    score += 40f * overlap(x0, y0, x0 + bw, y0 + bh, o.l, o.t, o.r, o.b);
                }
                for (Map.Entry<String, float[]> an : anchors.entrySet()) {
                    float[] hd = an.getValue();
                    if (hd.length < 3 || hd[2] <= 0) {
                        continue;
                    }
                    // A covered face costs as much as covered words: a head is small next to a
                    // bubble, so at x14 a bubble would rather sit on the speaker's face than move
                    // 40% of the panel away (seen on the 3.31 letters sheet).
                    float hr = hd[2] * 1.15f;
                    // The anchor is the head's centre; the face runs on down to the chin.
                    float face = overlap(x0, y0, x0 + bw, y0 + bh, hd[0] - hr, hd[1] - hr, hd[0] + hr, hd[1] + hr * 1.45f);
                    score += (an.getKey().equals(s.who) ? 40f : 24f) * face;
                }
                if (head != null && cyb > hy) {
                    score += (cyb - hy) * bw * 1.5f;
                }
                if (head != null || off) {
                    float tx = off ? w : hx;
                    float ty = off ? cyb : hy;
                    for (Element o : placed) {
                        if (crosses(cxb, cyb, tx, ty, o.bl, o.bt, o.br, o.bb)) {
                            score += bw * bh * 0.8f;
                        }
                        if (o.kind == BUBBLE && o.tail && segmentsCross(cxb, cyb, tx, ty,
                                (o.bl + o.br) / 2f, (o.bt + o.bb) / 2f, o.tailX, o.tailY)) {
                            score += bw * bh * 1.2f;
                        }
                    }
                }
                score += Math.abs(cxb - targetX) / w * bw * bh * 1.2f;
                score += (y0 / h) * bw * bh * 0.25f;
                // Reading order: a second bubble should sit lower than the first, or to its right.
                if (index > 0) {
                    for (Element first : placed) {
                        if (first.kind == BUBBLE && y0 < first.bt - 4 && x0 < first.bl) {
                            score += bw * bh * 0.5f;
                        }
                    }
                }
                if (score < best) {
                    best = score;
                    bestX = x0;
                    bestY = y0;
                }
            }
        }
        e.bl = bestX;
        e.bt = bestY;
        e.br = bestX + bw;
        e.bb = bestY + bh;

        if (head != null || off) {
            e.tail = true;
            if (head != null) {
                hx = head[0];
                hy = head[1];
                float bx = (e.bl + e.br) / 2f;
                float by = (e.bt + e.bb) / 2f;
                float dx = hx - bx;
                float dy = hy - by;
                float d = (float) Math.hypot(dx, dy);
                float stop = head[2] * 1.15f;
                if (d > stop + e.size) {
                    e.tailX = hx - dx / d * stop;
                    e.tailY = hy - dy / d * stop;
                } else {
                    e.tailX = hx;
                    e.tailY = hy;
                }
                // A tail never needs to be longer than a third of the panel: point toward the head.
                float tx = e.tailX - bx;
                float ty = e.tailY - by;
                float tl = (float) Math.hypot(tx, ty);
                float maxT = h * 0.34f + Math.max(bw, bh) / 2f;
                if (tl > maxT) {
                    e.tailX = bx + tx / tl * maxT;
                    e.tailY = by + ty / tl * maxT;
                }
            } else {
                e.tailX = w + 4;
                e.tailY = (e.bt + e.bb) / 2f + bh * 0.2f;
            }
        }
        e.l = Math.min(e.bl, e.tail ? e.tailX : e.bl) - e.size * 0.5f;
        e.t = Math.min(e.bt, e.tail ? e.tailY : e.bt) - e.size * 0.5f;
        e.r = Math.max(e.br, e.tail ? e.tailX : e.br) + e.size * 0.5f;
        e.b = Math.max(e.bb, e.tail ? e.tailY : e.bb) + e.size * 0.5f;
        if (spiky || cloud) {
            e.l -= e.size * 0.4f;
            e.t -= e.size * 0.4f;
            e.r += e.size * 0.4f;
            e.b += e.size * 0.4f;
        }
        return e;
    }

    private static Element sfx(ComicPen pen, float w, float h, ComicIssue.Panel p, List<Element> placed,
                               Map<String, float[]> anchors, float sfxScale) {
        Element e = new Element();
        e.kind = SFX;
        e.font = ComicPen.FONT_SFX;
        String text = upper(p.sfx);
        e.lines = new String[]{text};
        float scale = Math.max(0.6f, Math.min(1.35f, sfxScale));
        e.size = h * 0.2f * scale;
        float tw = pen.textWidth(text, e.size, e.font);
        if (tw > w * 0.6f) {
            e.size *= w * 0.6f / tw;
            tw = w * 0.6f;
        }
        long r = p.seed;
        e.angle = -12f + ((r >>> 8) & 0xFF) / 255f * 16f;
        float bw = tw + e.size * 0.5f;
        float bh = e.size * 1.25f;
        float best = Float.MAX_VALUE;
        // Search a grid; words must never be covered, faces preferably not, and the lower middle
        // of the panel - where the action usually is - is the natural home for a sound.
        for (int gx = 0; gx <= 8; gx++) {
            for (int gy = 0; gy <= 6; gy++) {
                float cx = Math.max(bw / 2f + 6, Math.min(w - bw / 2f - 6, w * (0.1f + gx * 0.1f)));
                float cy = Math.max(bh / 2f + 6, Math.min(h - bh / 2f - 6, h * (0.2f + gy * 0.1f)));
                float l = cx - bw / 2f, t = cy - bh / 2f, r2 = cx + bw / 2f, b = cy + bh / 2f;
                float score = 0;
                for (Element o : placed) {
                    score += 6f * overlap(l, t, r2, b, o.l, o.t, o.r, o.b);
                }
                for (float[] hd : anchors.values()) {
                    if (hd.length >= 3 && hd[2] > 0) {
                        float hr = hd[2] * 1.1f;
                        score += 6f * overlap(l, t, r2, b, hd[0] - hr, hd[1] - hr, hd[0] + hr, hd[1] + hr);
                    }
                }
                score += (Math.abs(cx - w * 0.55f) / w + Math.abs(cy - h * 0.62f) / h) * bw * bh * 0.15f;
                if (score < best) {
                    best = score;
                    e.cx = cx;
                    e.cy = cy;
                }
            }
        }
        // Bounds of the rotated block, with room for the white outer outline.
        double a = Math.toRadians(e.angle);
        float hw = bw / 2f;
        float hh = bh / 2f;
        float ex = (float) (Math.abs(hw * Math.cos(a)) + Math.abs(hh * Math.sin(a)));
        float ey = (float) (Math.abs(hw * Math.sin(a)) + Math.abs(hh * Math.cos(a)));
        e.l = e.cx - ex - e.size * 0.2f;
        e.r = e.cx + ex + e.size * 0.2f;
        e.t = e.cy - ey - e.size * 0.2f;
        e.b = e.cy + ey + e.size * 0.2f;
        e.bl = e.l;
        e.bt = e.t;
        e.br = e.r;
        e.bb = e.b;
        return e;
    }

    private static void box(Element e, float outline) {
        e.l = e.bl - outline;
        e.t = e.bt - outline;
        e.r = e.br + outline + 4;
        e.b = e.bb + outline + 4;
    }

    /** Whether the segment (x1,y1)-(x2,y2) passes through the rectangle (sampled; good enough here). */
    private static boolean crosses(float x1, float y1, float x2, float y2, float l, float t, float r, float b) {
        for (int k = 2; k <= 18; k++) {
            float f = k / 20f;
            float x = x1 + (x2 - x1) * f;
            float y = y1 + (y2 - y1) * f;
            if (x > l && x < r && y > t && y < b) {
                return true;
            }
        }
        return false;
    }

    private static boolean segmentsCross(float ax, float ay, float bx, float by,
                                         float cx, float cy, float dx, float dy) {
        float d1 = (dx - cx) * (ay - cy) - (dy - cy) * (ax - cx);
        float d2 = (dx - cx) * (by - cy) - (dy - cy) * (bx - cx);
        float d3 = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        float d4 = (bx - ax) * (dy - ay) - (by - ay) * (dx - ax);
        return ((d1 > 0) != (d2 > 0)) && ((d3 > 0) != (d4 > 0));
    }

    private static float overlap(float l, float t, float r, float b, float l2, float t2, float r2, float b2) {
        float ow = Math.min(r, r2) - Math.max(l, l2);
        float oh = Math.min(b, b2) - Math.max(t, t2);
        return ow > 0 && oh > 0 ? ow * oh : 0;
    }

    /* ---------------------------------------------------------------- text fitting */

    static String upper(String s) {
        return s == null ? "" : s.toUpperCase(Locale.US);
    }

    static float widest(ComicPen pen, String[] lines, float size, int font) {
        float m = 0;
        for (String l : lines) {
            m = Math.max(m, pen.textWidth(l, size, font));
        }
        return m;
    }

    /** Greedy word wrap to {@code maxW}; a single word wider than maxW gets a line of its own. */
    static String[] wrap(ComicPen pen, String text, float maxW, float size, int font, int maxLines) {
        String[] words = text.trim().split("\\s+");
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            String tryLine = cur.length() == 0 ? word : cur + " " + word;
            if (cur.length() > 0 && pen.textWidth(tryLine, size, font) > maxW) {
                lines.add(cur.toString());
                cur.setLength(0);
                cur.append(word);
            } else {
                cur.setLength(0);
                cur.append(tryLine);
            }
        }
        if (cur.length() > 0) {
            lines.add(cur.toString());
        }
        if (lines.size() > maxLines && maxLines > 0) {
            // Too long for the space: merge the overflow into the last line rather than lose words.
            List<String> merged = new ArrayList<>(lines.subList(0, maxLines - 1));
            StringBuilder rest = new StringBuilder();
            for (int k = maxLines - 1; k < lines.size(); k++) {
                if (rest.length() > 0) {
                    rest.append(' ');
                }
                rest.append(lines.get(k));
            }
            merged.add(rest.toString());
            lines = merged;
        }
        return lines.toArray(new String[0]);
    }

    /**
     * Wrap, then narrow the width while the line count holds, so a bubble comes out as a pleasing
     * block instead of one long line and a dangling word.
     */
    static String[] balance(ComicPen pen, String text, float maxW, float size, int font, int maxLines) {
        String[] best = wrap(pen, text, maxW, size, font, maxLines);
        int n = best.length;
        float width = maxW;
        for (int k = 0; k < 8; k++) {
            width *= 0.92f;
            String[] tryLines = wrap(pen, text, width, size, font, maxLines);
            if (tryLines.length > n || widest(pen, tryLines, size, font) > width + 1) {
                break;
            }
            best = tryLines;
        }
        // One short line of many words reads better as two.
        if (best.length == 1 && pen.textWidth(best[0], size, font) > size * 9) {
            String[] two = wrap(pen, text, pen.textWidth(best[0], size, font) * 0.6f, size, font, maxLines);
            if (two.length == 2) {
                best = two;
            }
        }
        return best;
    }

    /* ---------------------------------------------------------------- drawing */

    static void draw(ComicPen pen, Element e, ComicIssue.Palette pal) {
        switch (e.kind) {
            case CAPTION:
                drawBox(pen, e, pal.caption, pal.ink, 3.2f);
                drawLines(pen, e, pal.ink, (e.bl + e.br) / 2f, true);
                break;
            case KICKER:
                if (e.fill != 0) {
                    categoryTag(pen, e.bl, e.bt, e.br, e.bb, e.lines[0], e.size, e.fill, pal.ink, 3f);
                } else {
                    drawBox(pen, e, pal.ink, pal.ink, 0f);
                    drawLines(pen, e, 0xFFFFFFFF, (e.bl + e.br) / 2f, true);
                }
                break;
            case HEADLINE:
                drawBox(pen, e, 0xFFFFFFFF, pal.ink, 4f);
                pen.fillRect(e.bl, e.bt, e.bl + e.size * 0.35f, e.bb, e.fill != 0 ? e.fill : pal.accent);
                drawLines(pen, e, pal.ink, (e.bl + e.br) / 2f + e.size * 0.17f, true);
                break;
            case SFX:
                drawSfx(pen, e, pal);
                break;
            default:
                drawBubble(pen, e, pal);
        }
    }

    /**
     * A daily category's tag: its colour, an ink outline and a hard shadow (so it still stands off an
     * icon background of the same colour), and white lettering outlined in ink, which reads on every
     * one of the ten colours - gold and orange included.
     */
    static void categoryTag(ComicPen pen, float l, float t, float r, float b, String name, float size,
                            int colour, int ink, float weight) {
        if (weight > 0) {
            pen.fillRect(l + 4, t + 4, r + 4, b + 4, 0x66000000);
        }
        pen.fillRect(l, t, r, b, colour);
        if (weight > 0) {
            pen.begin();
            pen.moveTo(l, t);
            pen.lineTo(r, t);
            pen.lineTo(r, b);
            pen.lineTo(l, b);
            pen.close();
            pen.stroke(ink, weight);
        }
        float tw = pen.textWidth(name, size, ComicPen.FONT_SFX);
        float x = (l + r) / 2f - tw / 2f;
        float base = (t + b) / 2f + size * 0.36f;
        pen.textStroke(name, x, base, size, ComicPen.FONT_SFX, ink, size * 0.2f);
        pen.text(name, x, base, size, ComicPen.FONT_SFX, 0xFFFFFFFF);
    }

    /** "2026-12-06" as "SUN DEC 6"; anything that is not a date comes back upper-cased. */
    static String dateLine(String date) {
        if (!ComicIssue.isDate(date)) {
            return upper(date);
        }
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
            in.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            java.text.SimpleDateFormat out = new java.text.SimpleDateFormat("EEE MMM d", Locale.US);
            out.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return out.format(in.parse(date)).toUpperCase(Locale.US);
        } catch (java.text.ParseException e) {
            return upper(date);
        }
    }

    private static void drawBox(ComicPen pen, Element e, int fill, int line, float weight) {
        // A hard drop shadow, like a printed caption sitting on the art.
        pen.fillRect(e.bl + 4, e.bt + 4, e.br + 4, e.bb + 4, 0x66000000);
        pen.fillRect(e.bl, e.bt, e.br, e.bb, fill);
        if (weight > 0) {
            pen.begin();
            pen.moveTo(e.bl, e.bt);
            pen.lineTo(e.br, e.bt);
            pen.lineTo(e.br, e.bb);
            pen.lineTo(e.bl, e.bb);
            pen.close();
            pen.stroke(line, weight);
        }
    }

    private static void drawLines(ComicPen pen, Element e, int colour, float cx, boolean centre) {
        float lh = e.kind == HEADLINE ? e.size * 1.08f : e.size * (e.kind == CAPTION ? 1.12f : 1.1f);
        float total = e.lines.length * lh;
        float top = (e.bt + e.bb) / 2f - total / 2f;
        for (int k = 0; k < e.lines.length; k++) {
            String line = e.lines[k];
            float tw = pen.textWidth(line, e.size, e.font);
            float x = centre ? cx - tw / 2f : e.bl + e.size * 0.5f;
            float base = top + lh * k + e.size * 0.86f;
            pen.text(line, x, base, e.size, e.font, colour);
        }
    }

    private static void drawBubble(ComicPen pen, Element e, ComicIssue.Palette pal) {
        float weight = Math.max(2.2f, e.size * 0.11f);
        float cx = (e.bl + e.br) / 2f;
        float cy = (e.bt + e.bb) / 2f;
        float rx = (e.br - e.bl) / 2f;
        float ry = (e.bb - e.bt) / 2f;
        int fill = 0xFFFFFFFF;
        boolean think = "think".equals(e.style);
        boolean shout = "shout".equals(e.style);
        boolean radio = "radio".equals(e.style);
        boolean whisper = "whisper".equals(e.style);

        if (think) {
            // Scalloped cloud and a trail of puffs toward the thinker.
            cloudPath(pen, cx, cy, rx, ry, e.size);
            pen.fill(fill);
            pen.stroke(pal.ink, weight);
            if (e.tail) {
                // The puffs start OUTSIDE the cloud, where the line to the thinker leaves its edge
                // (scallops included), so they never sit on the lettering. Before 3.31 they were
                // spaced from the centre and landed on the last line when the head was beside it.
                float dx = e.tailX - cx;
                float dy = e.tailY - cy;
                float q = (float) Math.sqrt((dx / rx) * (dx / rx) + (dy / ry) * (dy / ry));
                float len = (float) Math.hypot(dx, dy);
                if (q > 1.0001f && len > 1f) {
                    float ux = dx / len;
                    float uy = dy / len;
                    float edge = len / q + e.size * 0.45f;
                    float room = len - edge;
                    for (int k = 0; k < 3; k++) {
                        float pr = e.size * (0.38f - k * 0.1f);
                        float along = edge + pr + room * (k / 3f);
                        if (along + pr > len + e.size * 0.2f) {
                            break;
                        }
                        circlePath(pen, cx + ux * along, cy + uy * along, pr);
                        pen.fill(fill);
                        pen.stroke(pal.ink, weight * 0.8f);
                    }
                }
            }
        } else {
            // Tail outline first at double weight; the body covers its root; then the tail's fill
            // opens the body's outline where the tail leaves it. No seam, no line across the mouth.
            if (e.tail) {
                tailPath(pen, e, cx, cy, rx, ry, radio);
                pen.stroke(pal.ink, weight * 2f);
            }
            if (shout) {
                spikyPath(pen, cx, cy, rx, ry, e.size);
            } else {
                pillowPath(pen, e.bl, e.bt, e.br, e.bb);
            }
            pen.fill(fill);
            if (whisper) {
                dashedPillow(pen, e, pal.ink, weight);
            } else {
                pen.stroke(pal.ink, weight);
            }
            if (e.tail) {
                tailPath(pen, e, cx, cy, rx, ry, radio);
                pen.fill(fill);
            }
        }
        drawLines(pen, e, pal.ink, cx, true);
    }

    private static void pillowPath(ComicPen pen, float l, float t, float r, float b) {
        float w = r - l;
        float h = b - t;
        float rad = Math.min(h * 0.5f, w * 0.25f);
        float bulge = Math.min(w, h) * 0.06f;
        pen.begin();
        pen.moveTo(l + rad, t);
        pen.quadTo((l + r) / 2f, t - bulge, r - rad, t);
        pen.cubicTo(r - rad * 0.3f, t, r, t + rad * 0.3f, r, t + rad);
        pen.quadTo(r + bulge, (t + b) / 2f, r, b - rad);
        pen.cubicTo(r, b - rad * 0.3f, r - rad * 0.3f, b, r - rad, b);
        pen.quadTo((l + r) / 2f, b + bulge, l + rad, b);
        pen.cubicTo(l + rad * 0.3f, b, l, b - rad * 0.3f, l, b - rad);
        pen.quadTo(l - bulge, (t + b) / 2f, l, t + rad);
        pen.cubicTo(l, t + rad * 0.3f, l + rad * 0.3f, t, l + rad, t);
        pen.close();
    }

    private static void dashedPillow(ComicPen pen, Element e, int ink, float weight) {
        float cx = (e.bl + e.br) / 2f;
        float cy = (e.bt + e.bb) / 2f;
        float rx = (e.br - e.bl) / 2f;
        float ry = (e.bb - e.bt) / 2f;
        int n = 28;
        pen.begin();
        for (int k = 0; k < n; k++) {
            double a0 = k * Math.PI * 2 / n;
            double a1 = a0 + Math.PI * 2 / n * 0.55;
            pen.moveTo(cx + (float) Math.cos(a0) * rx, cy + (float) Math.sin(a0) * ry);
            pen.lineTo(cx + (float) Math.cos(a1) * rx, cy + (float) Math.sin(a1) * ry);
        }
        pen.stroke(ink, weight * 0.8f);
    }

    private static void spikyPath(ComicPen pen, float cx, float cy, float rx, float ry, float size) {
        int n = 22;
        pen.begin();
        for (int k = 0; k <= n * 2; k++) {
            double a = k * Math.PI / n;
            float out = (k & 1) == 0 ? 1.18f : 0.98f;
            float x = cx + (float) Math.cos(a) * rx * out;
            float y = cy + (float) Math.sin(a) * ry * out;
            if (k == 0) {
                pen.moveTo(x, y);
            } else {
                pen.lineTo(x, y);
            }
        }
        pen.close();
    }

    private static void cloudPath(ComicPen pen, float cx, float cy, float rx, float ry, float size) {
        int n = Math.max(9, Math.round((rx + ry) / (size * 0.75f)));
        pen.begin();
        float px = cx + rx;
        float py = cy;
        pen.moveTo(px, py);
        for (int k = 1; k <= n; k++) {
            double a = k * Math.PI * 2 / n;
            double am = (k - 0.5) * Math.PI * 2 / n;
            float x = cx + (float) Math.cos(a) * rx;
            float y = cy + (float) Math.sin(a) * ry;
            float qx = cx + (float) Math.cos(am) * rx * 1.28f;
            float qy = cy + (float) Math.sin(am) * ry * 1.28f;
            pen.quadTo(qx, qy, x, y);
        }
        pen.close();
    }

    private static void circlePath(ComicPen pen, float cx, float cy, float r) {
        float k = r * 0.5523f;
        pen.begin();
        pen.moveTo(cx, cy - r);
        pen.cubicTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy);
        pen.cubicTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r);
        pen.cubicTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy);
        pen.cubicTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r);
        pen.close();
    }

    /** The point on the bubble's ellipse facing the tail tip, and the tail's two base corners. */
    private static float[] tailBase(Element e, float cx, float cy, float rx, float ry) {
        double a = Math.atan2((e.tailY - cy) / Math.max(1f, ry), (e.tailX - cx) / Math.max(1f, rx));
        float bx = cx + (float) Math.cos(a) * rx * 0.8f;
        float by = cy + (float) Math.sin(a) * ry * 0.8f;
        float half = Math.min(e.size * 0.42f, Math.min(rx, ry) * 0.5f);
        float nx = -(float) Math.sin(a);
        float ny = (float) Math.cos(a);
        return new float[]{bx + nx * half, by + ny * half, bx - nx * half, by - ny * half, bx, by};
    }

    private static void tailPath(ComicPen pen, Element e, float cx, float cy, float rx, float ry, boolean zig) {
        float[] b = tailBase(e, cx, cy, rx, ry);
        pen.begin();
        pen.moveTo(b[0], b[1]);
        if (zig) {
            float mx = (b[4] + e.tailX) / 2f;
            float my = (b[5] + e.tailY) / 2f;
            float dx = e.tailX - b[4];
            float dy = e.tailY - b[5];
            float d = (float) Math.max(1, Math.hypot(dx, dy));
            float nx = -dy / d * e.size * 0.45f;
            float ny = dx / d * e.size * 0.45f;
            pen.lineTo(mx + nx, my + ny);
            pen.lineTo(mx - nx * 0.2f, my - ny * 0.2f);
            pen.lineTo(e.tailX, e.tailY);
            pen.lineTo(mx - nx * 0.8f, my - ny * 0.8f);
            pen.lineTo(mx + nx * 0.4f, my + ny * 0.4f);
        } else {
            // A gently curved wedge: the classic comic tail.
            float mx = (b[4] + e.tailX) / 2f + (e.tailX > b[4] ? -1 : 1) * e.size * 0.25f;
            float my = (b[5] + e.tailY) / 2f;
            pen.quadTo(mx, my, e.tailX, e.tailY);
            pen.quadTo(mx, my, b[2], b[3]);
        }
        pen.lineTo(b[2], b[3]);
        pen.close();
    }

    private static void drawSfx(ComicPen pen, Element e, ComicIssue.Palette pal) {
        String s = e.lines[0];
        float tw = pen.textWidth(s, e.size, e.font);
        pen.save();
        pen.translate(e.cx, e.cy);
        pen.rotate(e.angle);
        float x = -tw / 2f;
        float y = e.size * 0.36f;
        pen.textStroke(s, x + e.size * 0.05f, y + e.size * 0.07f, e.size, e.font, pal.ink, e.size * 0.24f);
        pen.textStroke(s, x, y, e.size, e.font, 0xFFFFFFFF, e.size * 0.22f);
        pen.textStroke(s, x, y, e.size, e.font, pal.ink, e.size * 0.1f);
        pen.text(s, x, y, e.size, e.font, ComicInk.mix(pal.accent, 0xFFFFE14D, 0.35f));
        pen.restore();
    }

    /* ---------------------------------------------------------------- covers */

    /** Masthead, issue number, title and subtitle over a cover's art. */
    static void cover(ComicPen pen, float w, float h, ComicIssue issue) {
        ComicIssue.Palette pal = issue.palette;
        boolean news = "news".equals(issue.kind);
        boolean daily = issue.isDaily();
        float band = h * 0.2f;
        // Masthead band.
        pen.fillRect(0, 0, w, band * 0.32f, pal.ink);
        String mast = daily ? "THE WAKE DAILY" : news ? "THE WAKE WIRE" : "WAKE COMICS";
        float ms = band * 0.2f;
        pen.text(mast, w * 0.04f, band * 0.24f, ms, ComicPen.FONT_SFX, 0xFFFFFFFF);
        String num = daily ? dateLine(issue.date) : news ? upper(issue.date) : "#" + issue.number;
        float nw = pen.textWidth(num, ms, ComicPen.FONT_SFX);
        pen.text(num, w * 0.96f - nw, band * 0.24f, ms, ComicPen.FONT_SFX, ComicInk.mix(pal.accent, 0xFFFFFFFF, 0.35f));
        float titleTop = band * 0.32f;
        if (daily) {
            // The paper's sections as a bar of their colours under the masthead: what is inside, and
            // the same colours the panels, the shelf and the collection use.
            List<String> cats = issue.categories();
            if (!cats.isEmpty()) {
                float bh = h * 0.052f;
                float cw = w / (float) cats.size();
                float cs = bh * 0.56f;
                for (String c : cats) {
                    cs = Math.min(cs, (cw - bh * 0.4f) / Math.max(1f, pen.textWidth(c, 1f, ComicPen.FONT_SFX)));
                }
                for (int k = 0; k < cats.size(); k++) {
                    categoryTag(pen, k * cw, titleTop, (k + 1) * cw, titleTop + bh, cats.get(k), cs,
                            ComicVocab.categoryColour(cats.get(k)), pal.ink, 0f);
                }
                pen.fillRect(0, titleTop + bh, w, titleTop + bh + 3, pal.ink);
                titleTop += bh + 3;
            }
        }

        // Title, fitted to the width in up to two lines.
        String title = upper(issue.title);
        float size = h * 0.11f;
        String[] lines = wrap(pen, title, w * 0.9f, size, ComicPen.FONT_SFX, 2);
        while (size > h * 0.04f && widest(pen, lines, size, ComicPen.FONT_SFX) > w * 0.9f) {
            size *= 0.92f;
            lines = wrap(pen, title, w * 0.9f, size, ComicPen.FONT_SFX, 2);
        }
        float y = titleTop + size * 1.02f;
        for (String line : lines) {
            float lw = pen.textWidth(line, size, ComicPen.FONT_SFX);
            float x = (w - lw) / 2f;
            pen.textStroke(line, x + size * 0.06f, y + size * 0.06f, size, ComicPen.FONT_SFX, pal.ink, size * 0.2f);
            pen.textStroke(line, x, y, size, ComicPen.FONT_SFX, pal.ink, size * 0.16f);
            pen.text(line, x, y, size, ComicPen.FONT_SFX, ComicInk.mix(pal.accent, 0xFFFFE14D, 0.25f));
            y += size * 1.0f;
        }

        if (!issue.subtitle.isEmpty()) {
            float ss = h * 0.042f;
            String[] sub = wrap(pen, upper(issue.subtitle), w * 0.84f, ss, ComicPen.FONT_LETTER, 2);
            float bh = sub.length * ss * 1.12f + ss * 0.7f;
            float bw = widest(pen, sub, ss, ComicPen.FONT_LETTER) + ss * 1.2f;
            float bl = (w - bw) / 2f;
            float bt = h - bh - h * 0.035f;
            pen.fillRect(bl + 4, bt + 4, bl + bw + 4, bt + bh + 4, 0x66000000);
            pen.fillRect(bl, bt, bl + bw, bt + bh, pal.caption);
            pen.begin();
            pen.moveTo(bl, bt);
            pen.lineTo(bl + bw, bt);
            pen.lineTo(bl + bw, bt + bh);
            pen.lineTo(bl, bt + bh);
            pen.close();
            pen.stroke(pal.ink, 3f);
            float ty = bt + ss * 0.35f + ss * 0.86f;
            for (String line : sub) {
                float lw = pen.textWidth(line, ss, ComicPen.FONT_LETTER);
                pen.text(line, (w - lw) / 2f, ty, ss, ComicPen.FONT_LETTER, pal.ink);
                ty += ss * 1.12f;
            }
        }
        // Frame.
        pen.begin();
        pen.moveTo(2, 2);
        pen.lineTo(w - 2, 2);
        pen.lineTo(w - 2, h - 2);
        pen.lineTo(2, h - 2);
        pen.close();
        pen.stroke(pal.ink, 4f);
    }
}
