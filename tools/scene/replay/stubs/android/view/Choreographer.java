package android.view;
public class Choreographer {
    public interface FrameCallback { void doFrame(long nanos); }
    static final Choreographer ONE = new Choreographer();
    public final java.util.ArrayList<FrameCallback> due = new java.util.ArrayList<>();
    public static Choreographer getInstance() { return ONE; }
    public void postFrameCallback(FrameCallback f) { due.add(f); }
    public void removeFrameCallback(FrameCallback f) { due.remove(f); }
}
