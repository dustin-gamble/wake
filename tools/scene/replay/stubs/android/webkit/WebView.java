package android.webkit;
/** Stands in for the page: says boot and ready when told to, and hands every script it is given to the harness. */
public class WebView extends android.view.View {
    public interface Ear { void script(String js); }
    public static Ear ear; public static long bootMs = 400, readyMs = 2500; public static WebView last; public static int made, live;
    public Object bridge; boolean dead;
    public WebView(android.content.Context c) { super(c); last = this; made++; live++; }
    public WebSettings getSettings() { return new WebSettings(); }
    public void addJavascriptInterface(Object o, String n) { bridge = o; }
    public void setWebChromeClient(WebChromeClient c) { }
    public void setWebViewClient(WebViewClient c) { }
    public void setHorizontalScrollBarEnabled(boolean b) { }
    public void setVerticalScrollBarEnabled(boolean b) { }
    public void loadUrl(String u) { if (bootMs >= 0) postDelayed(() -> say("boot"), bootMs); if (readyMs >= 0) postDelayed(() -> say("ready"), readyMs); }
    public void say(String m, String... a) {
        if (dead) return;
        try { if (a.length == 0) bridge.getClass().getMethod(m).invoke(bridge); else bridge.getClass().getMethod(m, String.class).invoke(bridge, a[0]); }
        catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
    public void evaluateJavascript(String js, ValueCallback<String> cb) { if (dead) throw new IllegalStateException("script to a destroyed page"); if (ear != null) ear.script(js); }
    public void stopLoading() { }
    public void onPause() { }
    public void onResume() { }
    public void destroy() { dead = true; live--; }
}
