package android.graphics;
public class RectF {
    public float left, top, right, bottom;
    public RectF() { }
    public RectF(float l, float t, float r, float b) { set(l, t, r, b); }
    public void set(float l, float t, float r, float b) { left = l; top = t; right = r; bottom = b; }
    public void set(RectF o) { set(o.left, o.top, o.right, o.bottom); }
    public final float width() { return right - left; }
    public final float height() { return bottom - top; }
    public final float centerX() { return (left + right) / 2; }
    public final float centerY() { return (top + bottom) / 2; }
    public boolean contains(float x, float y) { return x >= left && x < right && y >= top && y < bottom; }
    public void offset(float dx, float dy) { left += dx; right += dx; top += dy; bottom += dy; }
    public void inset(float dx, float dy) { left += dx; right -= dx; top += dy; bottom -= dy; }
    public void union(RectF o) { if (o.isEmpty()) return; if (isEmpty()) { set(o); return; } left = Math.min(left, o.left); top = Math.min(top, o.top); right = Math.max(right, o.right); bottom = Math.max(bottom, o.bottom); }
    public boolean isEmpty() { return left >= right || top >= bottom; }
}
