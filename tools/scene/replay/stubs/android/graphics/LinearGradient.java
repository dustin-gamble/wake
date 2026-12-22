package android.graphics;
public class LinearGradient extends Shader {
    final float x0, y0, x1, y1; final int[] c; final float[] p;
    public LinearGradient(float x0, float y0, float x1, float y1, int a, int b, TileMode t) { this(x0, y0, x1, y1, new int[] {a, b}, null, t); }
    public LinearGradient(float x0, float y0, float x1, float y1, int[] c, float[] p, TileMode t) { this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.c = c.clone(); this.p = p == null ? null : p.clone(); }
    @Override public java.awt.Paint awt(int alpha) {
        if (x0 == x1 && y0 == y1) return col(c[c.length - 1], alpha);
        return new java.awt.LinearGradientPaint(new java.awt.geom.Point2D.Float(x0, y0), new java.awt.geom.Point2D.Float(x1, y1), stops(c, p), cols(c, alpha));
    }
}
