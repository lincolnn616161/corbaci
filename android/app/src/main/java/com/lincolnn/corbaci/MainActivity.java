package com.lincolnn.corbaci;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.window.OnBackInvokedDispatcher;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Çorbacı Simülatörü — Android kabuğu.
 * Oyun her açılışta sitesinden (GitHub Pages) taze olarak yüklenir; site güncellenince uygulama da güncellenmiş olur.
 * İnternet yoksa son indirilen kopya, o da yoksa uygulamanın içindeki kopya açılır. Kopyalar aynı adresten
 * sunulduğu için kayıt (localStorage) her durumda aynı yerde kalır.
 */
public class MainActivity extends Activity {
    static final String SITE = "https://lincolnn616161.github.io/corbaci/";
    static final String CACHE_FILE = "site.html";

    private WebView web;
    private String shim = "";
    private volatile int insL, insT, insR, insB;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        WindowCompat.setDecorFitsSystemWindows(w, false);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }

        shim = readAsset("shim.js");
        web = new WebView(this);
        web.setBackgroundColor(0xFF0D0E10);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        web.addJavascriptInterface(new Host(), "CorbaciHost");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new Client());

        // Çentik payı: doğrudan çentikten (DisplayCutout) ve görünen sistem çubuklarından okunur.
        // MIUI gibi arayüzlerde genel kenar payı sıfır gelebildiği için eski APK'daki bu yöntem kullanılır.
        w.getDecorView().setOnApplyWindowInsetsListener((v, in) -> {
            updInsets(in);
            return v.onApplyWindowInsets(in);
        });

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }

        hideBars();
        web.loadUrl(SITE);
    }

    @SuppressWarnings("deprecation")
    private void updInsets(WindowInsets in) {
        if (in == null) in = getWindow().getDecorView().getRootWindowInsets();
        if (in == null) return;
        int l = 0, t = 0, r = 0, b = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout c = in.getDisplayCutout();
            if (c != null) {
                l = c.getSafeInsetLeft(); t = c.getSafeInsetTop(); r = c.getSafeInsetRight(); b = c.getSafeInsetBottom();
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets c = in.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout());
            android.graphics.Insets s = in.getInsets(WindowInsets.Type.systemBars());
            l = Math.max(l, Math.max(c.left, s.left)); t = Math.max(t, Math.max(c.top, s.top));
            r = Math.max(r, Math.max(c.right, s.right)); b = Math.max(b, Math.max(c.bottom, s.bottom));
        } else {
            l = Math.max(l, in.getSystemWindowInsetLeft()); t = Math.max(t, in.getSystemWindowInsetTop());
            r = Math.max(r, in.getSystemWindowInsetRight()); b = Math.max(b, in.getSystemWindowInsetBottom());
        }
        if (l != insL || t != insT || r != insR || b != insB) {
            insL = l; insT = t; insR = r; insB = b;
            js("window.__cbIns&&window.__cbIns()");
        }
    }

    private void refreshInsets() {
        View d = getWindow().getDecorView();
        d.post(() -> {
            updInsets(null);
            d.requestApplyInsets();
        });
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        refreshInsets();
    }

    private void hideBars() {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), web);
        c.hide(WindowInsetsCompat.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    private void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    private void back() {
        js("window.__cbBack?window.__cbBack():0");
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        back();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideBars();
            refreshInsets();
        }
    }

    @Override
    protected void onPause() {
        js("window.__cbState&&window.__cbState(false)");
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
            js("window.__cbState&&window.__cbState(true)");
        }
        hideBars();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    /* ---------- oyun sayfasının yüklenmesi ---------- */

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static boolean looksLikeGame(byte[] b) {
        if (b == null || b.length < 50000) return false;
        String head = new String(b, 0, Math.min(b.length, 4000), StandardCharsets.UTF_8);
        return head.contains("Çorbacı");
    }

    /** Siteden taze sayfa; olmazsa null. CDN önbelleğini atlamak için dakikalık bir sorgu eklenir. */
    private byte[] fetchFresh() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(SITE + "?t=" + (System.currentTimeMillis() / 60000)).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(15000);
            c.setUseCaches(false);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) return null;
            byte[] b;
            try (InputStream in = c.getInputStream()) {
                b = readAll(in);
            }
            if (!looksLikeGame(b)) return null;
            File tmp = new File(getFilesDir(), CACHE_FILE + ".tmp");
            try (FileOutputStream f = new FileOutputStream(tmp)) {
                f.write(b);
            }
            if (tmp.renameTo(new File(getFilesDir(), CACHE_FILE))) {
                prefs().edit().putInt("cacheVer", BuildConfig.VERSION_CODE).apply();
            }
            return b;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("corbaci", MODE_PRIVATE);
    }

    private byte[] readCache() {
        try {
            if (prefs().getInt("cacheVer", -1) != BuildConfig.VERSION_CODE) return null;
            File f = new File(getFilesDir(), CACHE_FILE);
            if (!f.exists()) return null;
            try (InputStream in = new java.io.FileInputStream(f)) {
                byte[] b = readAll(in);
                return looksLikeGame(b) ? b : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Yerel köprüyü (shim) oyunun betiklerinden önce çalışacak şekilde sayfaya ekler. */
    private String inject(String html) {
        String tag = "<script>" + shim + "</script>";
        int i = html.toLowerCase().indexOf("<head>");
        if (i >= 0) return html.substring(0, i + 6) + tag + html.substring(i + 6);
        return tag + html;
    }

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            if (!req.isForMainFrame() || !"GET".equalsIgnoreCase(req.getMethod())) return null;
            Uri u = req.getUrl();
            String base = u.getScheme() + "://" + u.getHost() + u.getPath();
            if (!base.equals(SITE) && !base.equals(SITE + "index.html")) return null;
            byte[] b = fetchFresh();
            if (b == null) b = readCache();
            if (b == null) b = readAsset("index.html").getBytes(StandardCharsets.UTF_8);
            String html = inject(new String(b, StandardCharsets.UTF_8));
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", "no-store");
            return new WebResourceResponse("text/html", "utf-8", 200, "OK", h,
                    new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            refreshInsets();
            js("window.__cbIns&&window.__cbIns()");
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            String url = req.getUrl().toString();
            if (url.startsWith(SITE)) return false;
            openExternal(url);
            return true;
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (web == view) {
                web = null;
                recreate();
            }
            return true;
        }
    }

    private void openExternal(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    /* ---------- oyundan çağrılan yerel işlevler (window.CorbaciHost) ---------- */

    private class Host {
        @JavascriptInterface
        public void exit() {
            runOnUiThread(MainActivity.this::finish);
        }

        @JavascriptInterface
        public void awake(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void vib(int ms) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) return;
                int d = Math.max(5, Math.min(ms, 200));
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(d, VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(d);
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public void share(String text, String title) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, title == null || title.isEmpty() ? null : title));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public String ins() {
            runOnUiThread(() -> updInsets(null));
            return insL + "," + insT + "," + insR + "," + insB;
        }

        @JavascriptInterface
        public int ver() {
            return BuildConfig.VERSION_CODE;
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public String src() {
            try {
                PackageManager pm = getPackageManager();
                String p;
                if (Build.VERSION.SDK_INT >= 30) p = pm.getInstallSourceInfo(getPackageName()).getInstallingPackageName();
                else p = pm.getInstallerPackageName(getPackageName());
                return p == null ? "" : p;
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void open(String url) {
            if (url != null && url.startsWith("https://")) runOnUiThread(() -> openExternal(url));
        }
    }
}
