package android.graphics;
public class Typeface { public static final Typeface DEFAULT = new Typeface(), DEFAULT_BOLD = new Typeface(), MONOSPACE = new Typeface(), SANS_SERIF = new Typeface(); public static final int NORMAL = 0, BOLD = 1; public static Typeface create(Typeface t, int s) { return t; } public static Typeface create(String t, int s) { return DEFAULT; } }
