package com.codex.waterrowerdiagnostic;

/**
 * Everything COMICS draws goes through this, so the same art code runs on the tablet
 * ({@code AndroidComicPen}, a software Canvas on a background thread) and on the Mac
 * ({@code tools/comicart/Java2DPen}, for reviewing panels as PNGs without an emulator).
 *
 * <p>Pure Java, no Android imports - keep it that way, or the Mac harness cannot compile the art.
 *
 * <p>One current path at a time: {@link #begin()} clears it, the path verbs add to it, and
 * {@link #fill}, {@link #stroke} and {@link #fillGradient} paint it WITHOUT clearing it, so a
 * shape can be filled and then outlined. Strokes use round caps and joins. Colours are ARGB ints.
 */
interface ComicPen {

    /** Comic lettering: condensed bold, used for bubbles and captions. */
    int FONT_LETTER = 0;
    /** Plain bold, for labels, credits and small print. */
    int FONT_BOLD = 1;
    /** Heavy display face for sound effects, titles and headlines. */
    int FONT_SFX = 2;

    void begin();

    void moveTo(float x, float y);

    void lineTo(float x, float y);

    void quadTo(float cx, float cy, float x, float y);

    void cubicTo(float x1, float y1, float x2, float y2, float x, float y);

    void close();

    void fill(int argb);

    void stroke(int argb, float width);

    /** Fills the current path with a vertical gradient: {@code top} at y0, {@code bottom} at y1. */
    void fillGradient(int top, int bottom, float y0, float y1);

    /** A filled rectangle. Does not touch the current path. */
    void fillRect(float l, float t, float r, float b, int argb);

    void save();

    void restore();

    void translate(float dx, float dy);

    void scale(float sx, float sy);

    void rotate(float degrees);

    void clipRect(float l, float t, float r, float b);

    /** Advance width of {@code s} at {@code size} pixels. */
    float textWidth(String s, float size, int font);

    /** Text with its baseline at y, left edge at x. */
    void text(String s, float x, float y, float size, int font, int argb);

    /** The outline of text, for SFX and titles: draw this first, then {@link #text} on top. */
    void textStroke(String s, float x, float y, float size, int font, int argb, float width);
}
