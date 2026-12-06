package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * ComicPen on an Android Canvas. COMICS uses it on a background thread with a software Canvas over
 * a Bitmap - panels are baked once, never drawn per frame - so the path-heavy art costs CPU on
 * the bake thread and nothing on the GPU, which is what this tablet is short of.
 *
 * <p>One pen per thread: it owns its Paints and Path.
 */
final class AndroidComicPen implements ComicPen {

    private static final Typeface LETTER = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface SFX = Typeface.create("sans-serif-black", Typeface.NORMAL);

    private Canvas canvas;
    private final Path path = new Path();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    AndroidComicPen() {
        fill.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    AndroidComicPen on(Canvas c) {
        canvas = c;
        path.reset();
        return this;
    }

    private static Typeface face(int font) {
        return font == FONT_SFX ? SFX : font == FONT_BOLD ? BOLD : LETTER;
    }

    @Override public void begin() {
        path.reset();
    }

    @Override public void moveTo(float x, float y) {
        path.moveTo(x, y);
    }

    @Override public void lineTo(float x, float y) {
        path.lineTo(x, y);
    }

    @Override public void quadTo(float cx, float cy, float x, float y) {
        path.quadTo(cx, cy, x, y);
    }

    @Override public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
        path.cubicTo(x1, y1, x2, y2, x, y);
    }

    @Override public void close() {
        path.close();
    }

    @Override public void fill(int argb) {
        fill.setShader(null);
        fill.setColor(argb);
        canvas.drawPath(path, fill);
    }

    @Override public void stroke(int argb, float width) {
        line.setColor(argb);
        line.setStrokeWidth(Math.max(0.5f, width));
        canvas.drawPath(path, line);
    }

    @Override public void fillGradient(int top, int bottom, float y0, float y1) {
        // A shader draws at the paint's alpha: opaque white first (the 3.19.5 lesson).
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new LinearGradient(0, y0, 0, y1 <= y0 ? y0 + 1 : y1, top, bottom, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        fill.setShader(null);
    }

    @Override public void fillRect(float l, float t, float r, float b, int argb) {
        fill.setShader(null);
        fill.setColor(argb);
        canvas.drawRect(l, t, r, b, fill);
    }

    @Override public void save() {
        canvas.save();
    }

    @Override public void restore() {
        if (canvas.getSaveCount() > 1) {
            canvas.restore();
        }
    }

    @Override public void translate(float dx, float dy) {
        canvas.translate(dx, dy);
    }

    @Override public void scale(float sx, float sy) {
        canvas.scale(sx, sy);
    }

    @Override public void rotate(float degrees) {
        canvas.rotate(degrees);
    }

    @Override public void clipRect(float l, float t, float r, float b) {
        canvas.clipRect(l, t, r, b);
    }

    @Override public float textWidth(String s, float size, int font) {
        text.setTypeface(face(font));
        text.setTextSize(size);
        return text.measureText(s);
    }

    @Override public void text(String s, float x, float y, float size, int font, int argb) {
        text.setStyle(Paint.Style.FILL);
        text.setTypeface(face(font));
        text.setTextSize(size);
        text.setColor(argb);
        canvas.drawText(s, x, y, text);
    }

    @Override public void textStroke(String s, float x, float y, float size, int font, int argb, float width) {
        text.setStyle(Paint.Style.STROKE);
        text.setStrokeJoin(Paint.Join.ROUND);
        text.setStrokeWidth(width);
        text.setTypeface(face(font));
        text.setTextSize(size);
        text.setColor(argb);
        canvas.drawText(s, x, y, text);
        text.setStyle(Paint.Style.FILL);
    }
}
