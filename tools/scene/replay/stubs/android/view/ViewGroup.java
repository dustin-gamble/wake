package android.view;
public class ViewGroup extends View {
    public static class LayoutParams { public static final int MATCH_PARENT = -1, WRAP_CONTENT = -2; public LayoutParams(int w, int h) { } }
    public final java.util.ArrayList<View> kids = new java.util.ArrayList<>();
    public ViewGroup(android.content.Context c) { super(c); }
    public void addView(View v) { addView(v, kids.size(), null); }
    public void addView(View v, LayoutParams p) { addView(v, kids.size(), p); }
    public void addView(View v, int i, LayoutParams p) { if (v.parent != null) throw new IllegalStateException("The specified child already has a parent"); v.parent = this; kids.add(i, v); }
    public void removeView(View v) { if (kids.remove(v)) v.parent = null; }
    public int getChildCount() { return kids.size(); }
    public View getChildAt(int i) { return kids.get(i); }
}
