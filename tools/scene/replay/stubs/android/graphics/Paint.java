package android.graphics;
import java.awt.BasicStroke;
import java.awt.Font;
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1, FILTER_BITMAP_FLAG = 2, DITHER_FLAG = 4, SUBPIXEL_TEXT_FLAG = 128;
    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Align { LEFT, CENTER, RIGHT }
    public enum Cap { BUTT, ROUND, SQUARE }
    public enum Join { MITER, ROUND, BEVEL }
    public static class FontMetrics { public float top, ascent, descent, bottom, leading; }
    static final java.awt.font.FontRenderContext FRC = new java.awt.font.FontRenderContext(null, true, true);
    int color = 0xFF000000; Style style = Style.FILL; Align align = Align.LEFT; Cap cap = Cap.BUTT; Join join = Join.MITER;
    PathEffect effect; float width, size = 12; boolean bold; Shader shader; ColorFilter filter; Font font;
    public Paint() { }
    public Paint(int flags) { }
    public Paint(Paint o) { set(o); }
    public void set(Paint o) { color = o.color; style = o.style; align = o.align; cap = o.cap; join = o.join; width = o.width; size = o.size; bold = o.bold; shader = o.shader; filter = o.filter; font = o.font; effect = o.effect; }
    public void reset() { set(new Paint()); }
    public void setColor(int c) { color = c; }
    public int getColor() { return color; }
    public void setAlpha(int a) { color = color & 0xFFFFFF | a << 24; }
    public int getAlpha() { return color >>> 24; }
    public void setStyle(Style s) { style = s; }
    public Style getStyle() { return style; }
    public void setStrokeWidth(float w) { width = w; }
    public float getStrokeWidth() { return width; }
    public void setStrokeCap(Cap c) { cap = c; }
    public Cap getStrokeCap() { return cap; }
    public Join getStrokeJoin() { return join; }
    public PathEffect setPathEffect(PathEffect e) { effect = e; return e; }
    public PathEffect getPathEffect() { return effect; }
    public void setStrokeJoin(Join j) { join = j; }
    public void setStrokeMiter(float m) { }
    public Shader setShader(Shader s) { shader = s; return s; }
    public Shader getShader() { return shader; }
    public ColorFilter setColorFilter(ColorFilter f) { filter = f; return f; }
    public Xfermode setXfermode(Xfermode x) { return x; }
    public void setTextSize(float s) { size = s; font = null; }
    public float getTextSize() { return size; }
    public void setTextAlign(Align a) { align = a; }
    public Align getTextAlign() { return align; }
    public void setFakeBoldText(boolean b) { bold = b; font = null; }
    public Typeface setTypeface(Typeface t) { return t; }
    public void setAntiAlias(boolean b) { }
    public void setFilterBitmap(boolean b) { }
    public void setDither(boolean b) { }
    public void setLetterSpacing(float f) { }
    public void setSubpixelText(boolean b) { }
    Font font() { if (font == null) font = new Font("Helvetica Neue", bold ? Font.BOLD : Font.PLAIN, 12).deriveFont(size); return font; }
    public float measureText(String s) { return (float) font().getStringBounds(s, FRC).getWidth(); }
    public float measureText(String s, int a, int b) { return measureText(s.substring(a, b)); }
    public float ascent() { return -size * 0.93f; }
    public float descent() { return size * 0.24f; }
    public FontMetrics getFontMetrics() { FontMetrics f = new FontMetrics(); f.ascent = f.top = ascent(); f.descent = f.bottom = descent(); return f; }
    public void getTextBounds(String s, int a, int b, Rect r) { r.set(0, (int) (-size * 0.75f), (int) measureText(s, a, b), 0); }
    BasicStroke stroke() { return new BasicStroke(Math.max(0.6f, width), cap == Cap.ROUND ? BasicStroke.CAP_ROUND : cap == Cap.SQUARE ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT,
            join == Join.ROUND ? BasicStroke.JOIN_ROUND : join == Join.BEVEL ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER, 4f, effect instanceof DashPathEffect ? ((DashPathEffect) effect).on : null, 0f); }
}
