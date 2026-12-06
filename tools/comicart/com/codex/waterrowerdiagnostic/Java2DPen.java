package com.codex.waterrowerdiagnostic;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.util.ArrayDeque;

/**
 * ComicPen on Java2D, so COMICS panels can be rendered to PNG on the Mac for review. Fonts are
 * the nearest Mac match to the tablet's: Arial Narrow Bold for Roboto Condensed Bold (lettering),
 * Arial Bold for Roboto Bold, Arial Black for Roboto Black (SFX and titles). Widths differ by a
 * few percent, so lettering wraps here within a word or so of the tablet.
 */
final class Java2DPen implements ComicPen {

    private final Graphics2D g;
    private Path2D.Float path = new Path2D.Float();
    private final ArrayDeque<Object[]> stack = new ArrayDeque<>();
    private static final Font LETTER = pick("Arial Narrow", Font.BOLD);
    private static final Font BOLD = pick("Arial", Font.BOLD);
    private static final Font SFX = pick("Arial Black", Font.PLAIN);

    Java2DPen(Graphics2D g) {
        this.g = g;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    private static Font pick(String name, int style) {
        Font f = new Font(name, style, 12);
        if (!f.getFamily().equalsIgnoreCase(name)) {
            f = new Font("SansSerif", Font.BOLD, 12);
        }
        return f;
    }

    private static Color c(int argb) {
        return new Color(argb, true);
    }

    private static Font font(int which, float size) {
        Font base = which == FONT_SFX ? SFX : which == FONT_BOLD ? BOLD : LETTER;
        return base.deriveFont(size);
    }

    @Override public void begin() {
        path = new Path2D.Float();
    }

    @Override public void moveTo(float x, float y) {
        path.moveTo(x, y);
    }

    @Override public void lineTo(float x, float y) {
        if (path.getCurrentPoint() == null) {
            path.moveTo(x, y);
        } else {
            path.lineTo(x, y);
        }
    }

    @Override public void quadTo(float cx, float cy, float x, float y) {
        if (path.getCurrentPoint() == null) {
            path.moveTo(cx, cy);
        }
        path.quadTo(cx, cy, x, y);
    }

    @Override public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
        if (path.getCurrentPoint() == null) {
            path.moveTo(x1, y1);
        }
        path.curveTo(x1, y1, x2, y2, x, y);
    }

    @Override public void close() {
        if (path.getCurrentPoint() != null) {
            path.closePath();
        }
    }

    @Override public void fill(int argb) {
        g.setColor(c(argb));
        g.fill(path);
    }

    @Override public void stroke(int argb, float width) {
        g.setColor(c(argb));
        g.setStroke(new BasicStroke(Math.max(0.5f, width), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);
    }

    @Override public void fillGradient(int top, int bottom, float y0, float y1) {
        g.setPaint(new GradientPaint(0, y0, c(top), 0, y1 <= y0 ? y0 + 1 : y1, c(bottom)));
        g.fill(path);
    }

    @Override public void fillRect(float l, float t, float r, float b, int argb) {
        g.setColor(c(argb));
        g.fill(new java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t));
    }

    @Override public void save() {
        stack.push(new Object[]{g.getTransform(), g.getClip()});
    }

    @Override public void restore() {
        Object[] s = stack.poll();
        if (s != null) {
            g.setTransform((AffineTransform) s[0]);
            g.setClip((Shape) s[1]);
        }
    }

    @Override public void translate(float dx, float dy) {
        g.translate(dx, dy);
    }

    @Override public void scale(float sx, float sy) {
        g.scale(sx, sy);
    }

    @Override public void rotate(float degrees) {
        g.rotate(Math.toRadians(degrees));
    }

    @Override public void clipRect(float l, float t, float r, float b) {
        g.clip(new java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t));
    }

    @Override public float textWidth(String s, float size, int font) {
        if (s.isEmpty()) {
            return 0;
        }
        return (float) font(font, size).getStringBounds(s, g.getFontRenderContext()).getWidth();
    }

    @Override public void text(String s, float x, float y, float size, int font, int argb) {
        if (s.isEmpty()) {
            return;
        }
        g.setFont(font(font, size));
        g.setColor(c(argb));
        g.drawString(s, x, y);
    }

    @Override public void textStroke(String s, float x, float y, float size, int font, int argb, float width) {
        if (s.isEmpty()) {
            return;
        }
        FontRenderContext frc = g.getFontRenderContext();
        TextLayout tl = new TextLayout(s, font(font, size), frc);
        Shape outline = tl.getOutline(AffineTransform.getTranslateInstance(x, y));
        g.setColor(c(argb));
        g.setStroke(new BasicStroke(Math.max(0.5f, width), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(outline);
    }
}
