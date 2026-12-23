package android.graphics;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
public class Path {
    public enum FillType { WINDING, EVEN_ODD, INVERSE_WINDING, INVERSE_EVEN_ODD }
    public enum Direction { CW, CCW }
    Path2D.Float p = new Path2D.Float(Path2D.WIND_NON_ZERO);
    public Path() { }
    public Path(Path o) { p = new Path2D.Float(o.p); }
    void need() { if (p.getCurrentPoint() == null) p.moveTo(0, 0); }
    public void set(Path o) { p = new Path2D.Float(o.p); }
    public void reset() { p.reset(); }
    public void rewind() { p.reset(); }
    public boolean isEmpty() { return p.getCurrentPoint() == null; }
    public void setFillType(FillType f) { p.setWindingRule(f == FillType.EVEN_ODD ? Path2D.WIND_EVEN_ODD : Path2D.WIND_NON_ZERO); }
    public void moveTo(float x, float y) { p.moveTo(x, y); }
    public void lineTo(float x, float y) { need(); p.lineTo(x, y); }
    public void quadTo(float a, float b, float x, float y) { need(); p.quadTo(a, b, x, y); }
    public void cubicTo(float a, float b, float c, float d, float x, float y) { need(); p.curveTo(a, b, c, d, x, y); }
    public void rLineTo(float x, float y) { need(); p.lineTo(p.getCurrentPoint().getX() + x, p.getCurrentPoint().getY() + y); }
    public void close() { if (p.getCurrentPoint() != null) p.closePath(); }
    public void addRect(RectF r, Direction d) { addRect(r.left, r.top, r.right, r.bottom, d); }
    public void addRect(float l, float t, float r, float b, Direction d) { p.append(new Rectangle2D.Float(l, t, r - l, b - t), false); }
    public void addCircle(float x, float y, float r, Direction d) { p.append(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), false); }
    public void addOval(RectF r, Direction d) { p.append(new Ellipse2D.Float(r.left, r.top, r.width(), r.height()), false); }
    public void addArc(RectF r, float s, float w) { p.append(new Arc2D.Float(r.left, r.top, r.width(), r.height(), -s, -w, Arc2D.OPEN), false); }
    public void arcTo(RectF r, float s, float w) { arcTo(r, s, w, false); }
    public void arcTo(RectF r, float s, float w, boolean force) { p.append(new Arc2D.Float(r.left, r.top, r.width(), r.height(), -s, -w, Arc2D.OPEN), !force && !isEmpty()); }
    public void addRoundRect(RectF r, float rx, float ry, Direction d) { p.append(new RoundRectangle2D.Float(r.left, r.top, r.width(), r.height(), 2 * rx, 2 * ry), false); }
    public void addPath(Path o) { p.append(o.p, false); }
    public void computeBounds(RectF r, boolean exact) { Rectangle2D b = p.getBounds2D(); r.set((float) b.getMinX(), (float) b.getMinY(), (float) b.getMaxX(), (float) b.getMaxY()); }
    public void offset(float x, float y) { p.transform(java.awt.geom.AffineTransform.getTranslateInstance(x, y)); }
    public void transform(Matrix m) { p.transform(m.a); }
}
