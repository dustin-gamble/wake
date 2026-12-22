package android.graphics;
public class Shader {
    public enum TileMode { CLAMP, REPEAT, MIRROR }
    public Matrix local;
    public void setLocalMatrix(Matrix m) { local = m; }
    public java.awt.Paint awt(int alpha) { return null; }
    static java.awt.Color col(int c, int alpha) { return new java.awt.Color(c >> 16 & 255, c >> 8 & 255, c & 255, (c >>> 24) * alpha / 255); }
    static float[] stops(int[] c, float[] p) {
        float[] f = new float[c.length]; float last = -1;
        for (int i = 0; i < f.length; i++) { f[i] = p == null ? i / (float) (f.length - 1) : p[i]; if (f[i] <= last) f[i] = last + 1e-5f; f[i] = Math.min(1f, Math.max(0f, f[i])); last = f[i]; }
        for (int i = f.length - 2; i >= 0; i--) if (f[i] >= f[i + 1]) f[i] = f[i + 1] - 1e-5f;
        return f;
    }
    static java.awt.Color[] cols(int[] c, int alpha) { java.awt.Color[] o = new java.awt.Color[c.length]; for (int i = 0; i < o.length; i++) o[i] = col(c[i], alpha); return o; }
}
