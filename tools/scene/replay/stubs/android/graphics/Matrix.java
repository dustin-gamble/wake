package android.graphics;
import java.awt.geom.AffineTransform;
public class Matrix {
    public AffineTransform a = new AffineTransform();
    public void reset() { a.setToIdentity(); }
    public void set(Matrix m) { a.setTransform(m.a); }
    public void setTranslate(float x, float y) { a.setToTranslation(x, y); }
    public void setScale(float x, float y) { a.setToScale(x, y); }
    public void setRotate(float d) { a.setToRotation(Math.toRadians(d)); }
    public boolean postTranslate(float x, float y) { a.preConcatenate(AffineTransform.getTranslateInstance(x, y)); return true; }
    public boolean postScale(float x, float y) { a.preConcatenate(AffineTransform.getScaleInstance(x, y)); return true; }
    public boolean postRotate(float d) { a.preConcatenate(AffineTransform.getRotateInstance(Math.toRadians(d))); return true; }
    public boolean postSkew(float x, float y) { a.preConcatenate(AffineTransform.getShearInstance(x, y)); return true; }
    public boolean preTranslate(float x, float y) { a.translate(x, y); return true; }
    public boolean preScale(float x, float y) { a.scale(x, y); return true; }
    public boolean preRotate(float d) { a.rotate(Math.toRadians(d)); return true; }
    public void setValues(float[] v) { a.setTransform(v[0], v[3], v[1], v[4], v[2], v[5]); }
}
