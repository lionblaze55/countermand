package io.github.lionblaze55.countermand;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Shows the game full screen. The game itself is assets/index.html; LanBridge gives it local network play and file export. */
public class MainActivity extends Activity {
    // Served from the app's own files by shouldInterceptRequest, nothing goes over the network. It has a real address
    // because Chromium can lose saved data of file:// pages, and "localhost" counts as secure without forbidding the
    // plain connections that local games use.
    private static final String PAGE = "http://localhost/index.html";
    private WebView web;
    private LanBridge lan;
    private static final int PICK_FILE = 1, SAVE_FILE = 2;
    private ValueCallback<Uri[]> picking;   // the page is waiting for a file (importing a save)
    private String saving;                  // text waiting for the player to choose where it goes (exporting a save)

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        makeWeb();
        fullScreen();
    }

    private void makeWeb() {
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(10, 16, 22));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        lan = new LanBridge(this, web);
        web.addJavascriptInterface(lan, "CMNative");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("https".equals(u.getScheme())) try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true; // the game is one page and never navigates
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!"http".equals(u.getScheme()) || !"localhost".equals(u.getHost())) return null;
                try {
                    if ("/index.html".equals(u.getPath())) return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
                } catch (IOException ignored) { }
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                // the system took the page's memory: start it again, the battle is saved every turn
                lan.stopAll();
                v.destroy();
                makeWeb();
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picking != null) picking.onReceiveValue(null);
                picking = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(i, PICK_FILE); } catch (Exception e) { picking = null; cb.onReceiveValue(null); }
                return true;
            }
        });
        setContentView(web);
        web.loadUrl(PAGE);
        web.requestFocus();
    }

    void saveText(String name, String text) {
        saving = text;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, name);
        try { startActivityForResult(i, SAVE_FILE); } catch (Exception e) { saving = null; }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri u = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == PICK_FILE && picking != null) { picking.onReceiveValue(u == null ? null : new Uri[] { u }); picking = null; }
        if (request == SAVE_FILE) {
            String text = saving;
            saving = null;
            if (u != null && text != null) try (OutputStream o = getContentResolver().openOutputStream(u)) { if (o != null) o.write(text.getBytes(StandardCharsets.UTF_8)); } catch (IOException ignored) { }
        }
    }

    private void fullScreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) fullScreen();
    }

    @Override
    public void onBackPressed() {
        // closes whatever is open in the game first; on the main menu it leaves the app
        web.evaluateJavascript("window.__back ? window.__back() : false", v -> { if (!"true".equals(v)) moveTaskToBack(true); });
    }

    @Override
    protected void onDestroy() {
        lan.stopAll();
        web.destroy();
        super.onDestroy();
    }
}
