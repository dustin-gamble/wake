package android.os;
public class Looper { static final Looper M = new Looper(); public static Looper getMainLooper() { return M; } public static Looper myLooper() { return M; } }
