package android.graphics;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.*;
import java.util.ArrayDeque;
/** Android's Canvas on Java2D: near enough to judge a panel's layout. {@code new Canvas(true)} takes every call and draws nothing. */
public class Canvas {
    Graphics2D g; final boolean quiet; int depth = 1;
    private final ArrayDeque<Object[]> stack = new ArrayDeque<>();
    public Canvas() { quiet = false; }
    public Canvas(boolean quiet) { this.quiet = quiet; }
    public Canvas(Bitmap b) { quiet = false; setBitmap(b); }
    public void setBitmap(Bitmap b) {
        if (b == null) { g = null; return; }
        g = b.im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }
    private boolean off() { return quiet || g == null; }
    public boolean isHardwareAccelerated() { return true; }
    public int save() { stack.push(g == null ? new Object[2] : new Object[] {g.getTransform(), g.getClip()}); return depth++; }
    public void restore() { if (stack.isEmpty()) throw new IllegalStateException("Underflow in restore"); depth--; Object[] o = stack.pop(); if (g != null && o[0] != null) { g.setTransform((AffineTransform) o[0]); g.setClip((Shape) o[1]); } }
    public int getSaveCount() { return depth; }
    public void restoreToCount(int n) { while (depth > n) restore(); }
    public void translate(float x, float y) { if (g != null) g.translate(x, y); }
    public void scale(float x, float y) { if (g != null) g.scale(x, y); }
    public void scale(float x, float y, float px, float py) { translate(px, py); scale(x, y); translate(-px, -py); }
    public void rotate(float d) { if (g != null) g.rotate(Math.toRadians(d)); }
    public void rotate(float d, float px, float py) { if (g != null) g.rotate(Math.toRadians(d), px, py); }
    public void skew(float x, float y) { if (g != null) g.shear(x, y); }
    public void concat(Matrix m) { if (g != null) g.transform(m.a); }
    public boolean clipRect(float l, float t, float r, float b) { if (g != null) g.clip(new Rectangle2D.Float(l, t, Math.max(0, r - l), Math.max(0, b - t))); return true; }
    public boolean clipRect(int l, int t, int r, int b) { return clipRect((float) l, (float) t, (float) r, (float) b); }
    public boolean clipRect(RectF r) { return clipRect(r.left, r.top, r.right, r.bottom); }
    public boolean clipRect(Rect r) { return clipRect((float) r.left, r.top, r.right, r.bottom); }
    public boolean clipPath(Path p) { if (g != null) g.clip(p.p); return true; }
    public boolean clipPath(Path p, Region.Op op) {
        if (g == null) return true;
        if (op != Region.Op.DIFFERENCE) return clipPath(p);
        Area a = new Area(g.getClip() == null ? new Rectangle2D.Float(-9999, -9999, 19998, 19998) : g.getClip()); a.subtract(new Area(p.p)); g.setClip(a); return true;
    }
    private void draw(Shape s, Paint p) {
        if (off()) return;
        int c = p.color;
        java.awt.Paint a = p.shader == null ? null : p.shader.awt(c >>> 24);
        g.setPaint(a != null ? a : new java.awt.Color(c, true));
        if (p.style != Paint.Style.STROKE) g.fill(s);
        if (p.style != Paint.Style.FILL) { g.setStroke(p.stroke()); g.draw(s); }
    }
    public void drawColor(int c) { if (!off()) { Shape cl = g.getClip(); AffineTransform t = g.getTransform(); g.setTransform(new AffineTransform()); g.setPaint(new java.awt.Color(c, true)); g.fillRect(0, 0, 9999, 9999); g.setTransform(t); } }
    public void drawColor(int c, PorterDuff.Mode m) { if (!off()) { if (m == PorterDuff.Mode.SRC || m == PorterDuff.Mode.CLEAR) g.setComposite(AlphaComposite.Src); drawColor(m == PorterDuff.Mode.CLEAR ? 0 : c); g.setComposite(AlphaComposite.SrcOver); } }
    public void drawPaint(Paint p) { draw(new Rectangle2D.Float(-9999, -9999, 19998, 19998), p); }
    public void drawRect(float l, float t, float r, float b, Paint p) { if (!off()) draw(new Rectangle2D.Float(Math.min(l, r), Math.min(t, b), Math.abs(r - l), Math.abs(b - t)), p); }
    public void drawRect(RectF r, Paint p) { drawRect(r.left, r.top, r.right, r.bottom, p); }
    public void drawRect(Rect r, Paint p) { drawRect((float) r.left, r.top, r.right, r.bottom, p); }
    public void drawRoundRect(RectF r, float rx, float ry, Paint p) { drawRoundRect(r.left, r.top, r.right, r.bottom, rx, ry, p); }
    public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) { if (!off()) draw(new RoundRectangle2D.Float(l, t, r - l, b - t, 2 * rx, 2 * ry), p); }
    public void drawCircle(float x, float y, float r, Paint p) { if (!off()) draw(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), p); }
    public void drawOval(RectF r, Paint p) { drawOval(r.left, r.top, r.right, r.bottom, p); }
    public void drawOval(float l, float t, float r, float b, Paint p) { if (!off()) draw(new Ellipse2D.Float(l, t, r - l, b - t), p); }
    public void drawArc(RectF r, float s, float w, boolean c, Paint p) { drawArc(r.left, r.top, r.right, r.bottom, s, w, c, p); }
    public void drawArc(float l, float t, float r, float b, float s, float w, boolean c, Paint p) { if (!off()) draw(new Arc2D.Float(l, t, r - l, b - t, -s, -w, c ? Arc2D.PIE : Arc2D.OPEN), p); }
    public void drawPath(Path q, Paint p) { if (!off()) draw(q.p, p); }
    public void drawLine(float a, float b, float x, float y, Paint p) { if (off()) return; Paint.Style s = p.style; p.style = Paint.Style.STROKE; draw(new Line2D.Float(a, b, x, y), p); p.style = s; }
    public void drawLines(float[] v, Paint p) { drawLines(v, 0, v.length, p); }
    public void drawLines(float[] v, int o, int n, Paint p) { for (int i = o; i + 3 < o + n; i += 4) drawLine(v[i], v[i + 1], v[i + 2], v[i + 3], p); }
    public void drawPoint(float x, float y, Paint p) { drawCircle(x, y, p.width / 2, p); }
    public void drawPoints(float[] v, int o, int n, Paint p) { if (off()) return; Paint.Style s = p.style; p.style = Paint.Style.FILL; for (int i = o; i + 1 < o + n; i += 2) drawPoint(v[i], v[i + 1], p); p.style = s; }
    public void drawPoints(float[] v, Paint p) { drawPoints(v, 0, v.length, p); }
    public void drawText(char[] s, int o, int n, float x, float y, Paint p) { if (n > 0) drawText(new String(s, o, n), x, y, p); }
    public void drawText(String s, float x, float y, Paint p) {
        if (off() || s == null) return;
        if (p.align != Paint.Align.LEFT) { float w = p.measureText(s); x -= p.align == Paint.Align.CENTER ? w / 2 : w; }
        g.setPaint(new java.awt.Color(p.color, true)); g.setFont(p.font()); g.drawString(s, x, y);
    }
    private void image(Bitmap b, AffineTransform t, Paint p) {
        if (off() || b == null) return;
        if (p != null && p.color >>> 24 != 255) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (p.color >>> 24) / 255f));
        g.drawImage(b.im, t, null); g.setComposite(AlphaComposite.SrcOver);
    }
    public void drawBitmap(Bitmap b, float x, float y, Paint p) { image(b, AffineTransform.getTranslateInstance(x, y), p); }
    public void drawBitmap(Bitmap b, Matrix m, Paint p) { image(b, m.a, p); }
    public void drawBitmap(Bitmap b, Rect s, RectF d, Paint p) {
        if (off() || b == null) return;
        if (p != null && p.color >>> 24 != 255) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (p.color >>> 24) / 255f));
        int l = s == null ? 0 : s.left, t = s == null ? 0 : s.top, r = s == null ? b.getWidth() : s.right, u = s == null ? b.getHeight() : s.bottom;
        g.drawImage(b.im, Math.round(d.left), Math.round(d.top), Math.round(d.right), Math.round(d.bottom), l, t, r, u, null); g.setComposite(AlphaComposite.SrcOver);
    }
    public void drawBitmap(Bitmap b, Rect s, Rect d, Paint p) { drawBitmap(b, s, new RectF(d.left, d.top, d.right, d.bottom), p); }
    public void drawBitmapMesh(Bitmap b, int w, int h, float[] v, int vo, int[] c, int co, Paint p) { /* scenery only: left out */ }
}
