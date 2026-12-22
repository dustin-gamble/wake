package android.webkit;
public class WebViewClient { public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) { } public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; } }
