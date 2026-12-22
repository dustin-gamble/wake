package android.graphics;
public class RadialGradient extends Shader {
    final float x, y, r; final int[] c; final float[] p;
    public RadialGradient(float x, float y, float r, int a, int b, TileMode t) { this(x, y, r, new int[] {a, b}, null, t); }
    public RadialGradient(float x, float y, float r, int[] c, float[] p, TileMode t) { this.x = x; this.y = y; this.r = r; this.c = c.clone(); this.p = p == null ? null : p.clone(); }
    @Override public java.awt.Paint awt(int alpha) { return new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(x, y), Math.max(0.01f, r), stops(c, p), cols(c, alpha)); }
}
