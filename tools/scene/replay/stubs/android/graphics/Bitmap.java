package android.graphics;
import java.awt.image.BufferedImage;
public class Bitmap {
    public enum Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888 }
    public final BufferedImage im;
    Bitmap(int w, int h) { im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE); }
    public static Bitmap createBitmap(int w, int h, Config c) { return new Bitmap(w, h); }
    public static Bitmap createBitmap(int[] px, int w, int h, Config c) { Bitmap b = new Bitmap(w, h); b.im.setRGB(0, 0, w, h, px, 0, w); return b; }
    public static Bitmap createBitmap(Bitmap s, int x, int y, int w, int h) { Bitmap b = new Bitmap(w, h); b.im.createGraphics().drawImage(s.im, -x, -y, null); return b; }
    public static Bitmap createScaledBitmap(Bitmap s, int w, int h, boolean f) { Bitmap b = new Bitmap(w, h); b.im.createGraphics().drawImage(s.im, 0, 0, w, h, null); return b; }
    public int getWidth() { return im.getWidth(); }
    public int getHeight() { return im.getHeight(); }
    public void eraseColor(int c) { int[] px = new int[getWidth() * getHeight()]; java.util.Arrays.fill(px, c); im.setRGB(0, 0, getWidth(), getHeight(), px, 0, getWidth()); }
    public void setPixels(int[] px, int off, int stride, int x, int y, int w, int h) { im.setRGB(x, y, w, h, px, off, stride); }
    public void getPixels(int[] px, int off, int stride, int x, int y, int w, int h) { im.getRGB(x, y, w, h, px, off, stride); }
    public void setPixel(int x, int y, int c) { im.setRGB(x, y, c); }
    public int getPixel(int x, int y) { return im.getRGB(x, y); }
    public Bitmap extractAlpha() { return this; }
    public void setHasAlpha(boolean b) { }
    public void setHasMipMap(boolean b) { }
    public void prepareToDraw() { }
    public void recycle() { }
    public boolean isRecycled() { return false; }
}
