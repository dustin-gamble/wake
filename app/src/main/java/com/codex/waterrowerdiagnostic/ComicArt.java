package com.codex.waterrowerdiagnostic;

import java.util.Map;

/**
 * Draws a panel's picture (never its words - those are {@link ComicLetters}) in one pass. Pure
 * Java: the tablet bakes panels with it on a background thread, the Mac harness renders review
 * sheets with it.
 *
 * <p>Draw order: background, props behind, cast in the order listed (later is nearer), props in
 * front, panel effects, weather. Each art module draws only its part.
 */
final class ComicArt {

    private ComicArt() {
    }

    /**
     * One pass of one panel into (0,0)-(w,h). Returns the speakers' head anchors, which are the same
     * in every pass. A broken module must not take the panel down: any exception in the art is
     * caught, and the panel is left with whatever drew before it.
     */
    static Map<String, float[]> drawPanel(ComicPen pen, ComicInk.Mode mode, float w, float h,
                                          ComicIssue issue, ComicIssue.Panel p) {
        ComicInk ink = new ComicInk(pen, mode, w, h, issue.palette, p.seed, p.time, p.weather, p.shot);
        ink.place = ComicIssue.seedOf(issue.id + "@" + p.scene);
        pen.save();
        pen.clipRect(0, 0, w, h);
        pen.fillRect(0, 0, w, h, issue.palette.paper);
        try {
            int category = ComicVocab.categoryColour(p.kicker);
            if (p.scene.equals("icon")) {
                // A category panel with no tint of its own takes its category's colour.
                ComicIcons.panel(ink, p.icon, p.tint != 0 ? p.tint : category);
            } else {
                ComicScenes.background(ink, p.scene);
            }
            float ground = ink.groundY();
            float fh = ink.figureH();
            for (ComicIssue.PropRef r : p.props) {
                if (!r.front) {
                    prop(ink, r, ground, fh);
                }
            }
            for (ComicIssue.CastRef r : p.cast) {
                ComicIssue.CastDef d = issue.cast.get(r.id);
                if (d != null) {
                    pen.save();
                    ComicCast.draw(ink, d, r);
                    pen.restore();
                }
            }
            for (ComicIssue.PropRef r : p.props) {
                if (r.front) {
                    prop(ink, r, ground, fh);
                }
            }
            for (String f : p.fx) {
                pen.save();
                ComicProps.fx(ink, f);
                pen.restore();
            }
            if (!p.scene.equals("icon")) {
                pen.save();
                ComicScenes.weather(ink, p.scene);
                pen.restore();
                if (category != 0) {
                    // A scene panel in a daily carries its category as a stripe along the top, in
                    // every pass, so the colour shows from the moment the box lights. (An icon
                    // panel's whole background is already the colour.)
                    pen.fillRect(0, 0, w, h * 0.03f, category);
                    pen.fillRect(0, h * 0.03f, w, h * 0.03f + 2.5f, issue.palette.ink);
                }
            }
        } catch (RuntimeException e) {
            ink.anchors.put("__error", new float[]{0, 0, 0});
        }
        pen.restore();
        return ink.anchors;
    }

    private static void prop(ComicInk ink, ComicIssue.PropRef r, float ground, float fh) {
        ink.pen.save();
        ComicProps.draw(ink, r.id, r.x * ink.w, ground - r.lift * ink.h, fh * r.scale, r.flip, r.colour, r.label);
        ink.pen.restore();
    }

    /** A whole cover: the cover panel's art in COLOUR, then the masthead and title lettering. */
    static void drawCover(ComicPen pen, float w, float h, ComicIssue issue) {
        ComicIssue.Panel p = issue.cover != null ? issue.cover : new ComicIssue.Panel();
        drawPanel(pen, ComicInk.Mode.COLOUR, w, h, issue, p);
        ComicLetters.cover(pen, w, h, issue);
    }
}
