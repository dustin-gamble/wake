package android.view;
import android.content.Context;
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
    public static int W = 1896, H = 811;       // the game area of the tablet's screen at density 1
    public interface OnClickListener { void onClick(View v); }
    public interface OnLongClickListener { boolean onLongClick(View v); }
    private final Context context; public boolean dirty; int vis; ViewGroup parent;
    public View(Context c) { context = c; }
    public final Context getContext() { return context; }
    public android.content.res.Resources getResources() { return android.content.res.Resources.ONE; }
    public final int getWidth() { return W; }
    public final int getHeight() { return H; }
    public void invalidate() { dirty = true; }
    public void postInvalidate() { dirty = true; }
    public void postInvalidateOnAnimation() { dirty = true; }
    public void requestLayout() { }
    public void setBackgroundColor(int c) { }
    public void setBackground(Object d) { }
    public boolean isHardwareAccelerated() { return true; }
    public void setVisibility(int v) { vis = v; }
    public int getVisibility() { return vis; }
    public void setClickable(boolean b) { }
    public void setFocusable(boolean b) { }
    public void setAlpha(float a) { }
    public void setLayerType(int t, android.graphics.Paint p) { }
    public void setWillNotDraw(boolean b) { }
    public final Object getParent() { return parent; }
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public boolean postDelayed(Runnable r, long ms) { new android.os.Handler().postDelayed(r, ms); return true; }
    public boolean removeCallbacks(Runnable r) { new android.os.Handler().removeCallbacks(r); return true; }
    public boolean isShown() { return true; }
    public boolean onTouchEvent(MotionEvent e) { return false; }
    protected void onDraw(android.graphics.Canvas c) { }
    /** For the harness. */
    public final void paintNow(android.graphics.Canvas c) { dirty = false; onDraw(c); }
}
