package com.lincolnn.corbaci;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.Window;
import android.view.WindowManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.window.OnBackInvokedDispatcher;

import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.json.JSONObject;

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

    /* Uygulama içi güncelleme (yalnız GitHub APK'sı; Play sürümünde Play günceller). */
    static final String REL = "https://github.com/lincolnn616161/corbaci/releases/latest/download/";
    static final String ACT_INSTALL = "com.lincolnn.corbaci.INSTALL_RESULT";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile String updSt = "none";   // none, avail, perm, dl, inst, confirm, done, cancel, err
    private volatile int updCode, updPct;
    private volatile String updName = "", updErr = "";
    private volatile boolean updBusy, updWantPerm;
    private long updLast;
    private BroadcastReceiver instRcv;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        // Tam ekran: eski (iyi çalışan) APK ile aynı ayarlar. Çentik modu tüm sürümlerde SHORT_EDGES;
        // MIUI gibi arayüzler ALWAYS modunda çentik tarafını boş bırakabiliyor.
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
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

        if (BuildConfig.SELF_UPDATE) {
            instRcv = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent it) {
                    onInstallResult(it);
                }
            };
            ContextCompat.registerReceiver(this, instRcv, new IntentFilter(ACT_INSTALL), ContextCompat.RECEIVER_NOT_EXPORTED);
        }

        hideBars();
        web.loadUrl(SITE);
        updCheck(true);
    }

    /* ---------- uygulama içi güncelleme ---------- */

    private void updNotify() {
        ui.post(() -> js("window.__cbUpd&&window.__cbUpd()"));
    }

    private String updJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("on", BuildConfig.SELF_UPDATE);
            o.put("st", updSt);
            o.put("cur", BuildConfig.VERSION_CODE);
            o.put("curName", BuildConfig.VERSION_NAME);
            o.put("code", updCode);
            o.put("name", updName);
            o.put("pct", updPct);
            o.put("err", updErr);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private static HttpURLConnection openUrl(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("Cache-Control", "no-cache");
        return c;
    }

    /** GitHub'daki son sürümün numarasını okur (corbaci.json). */
    private void updCheck(boolean force) {
        if (!BuildConfig.SELF_UPDATE || updBusy) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && updLast != 0 && now - updLast < 20 * 60 * 1000) return;
        updLast = now;
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = openUrl(REL + "corbaci.json");
                if (c.getResponseCode() != 200) return;
                byte[] b;
                try (InputStream in = c.getInputStream()) {
                    b = readAll(in);
                }
                JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8));
                int code = o.optInt("code", 0);
                if (code > BuildConfig.VERSION_CODE && !updBusy) {
                    updCode = code;
                    updName = o.optString("name", "");
                    if (!"perm".equals(updSt)) updSt = "avail";
                    updNotify();
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    /** Yeni APK'yı indirir ve Android'in kurulum onayını açar. Kayıt silinmez (aynı paket, aynı imza). */
    private void updStart() {
        if (!BuildConfig.SELF_UPDATE || updBusy) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            updSt = "perm";
            updWantPerm = true;
            updNotify();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                updWantPerm = false;
                updSt = "err";
                updErr = "izin ekranı açılamadı";
                updNotify();
            }
            return;
        }
        updBusy = true;
        updSt = "dl";
        updPct = 0;
        updErr = "";
        updNotify();
        new Thread(() -> {
            File f = new File(getCacheDir(), "guncelleme.apk");
            HttpURLConnection c = null;
            try {
                c = openUrl(REL + "corbaci.apk");
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                long len = c.getContentLengthLong(), got = 0;
                int last = -1;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (len > 0) {
                            int p = (int) (got * 100 / len);
                            if (p != last && p % 2 == 0) {
                                last = p;
                                updPct = p;
                                updNotify();
                            }
                        }
                    }
                }
                if (len > 0 && got != len) throw new IOException("eksik indirildi");
                PackageInfo pi = getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                if (pi == null || !getPackageName().equals(pi.packageName)) throw new IOException("dosya doğrulanamadı");
                long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                if (vc <= BuildConfig.VERSION_CODE) {
                    updBusy = false;
                    updSt = "none";
                    updNotify();
                    return;
                }
                updSt = "inst";
                updPct = 100;
                updNotify();
                install(f);
            } catch (Exception e) {
                updBusy = false;
                updSt = "err";
                updErr = String.valueOf(e.getMessage());
                updNotify();
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    private void install(File f) throws IOException {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(getPackageName());
        // Uygulamayı bir kez kendisi güncelledikten sonra Android sonraki güncellemeleri onaysız kurabilir.
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("base.apk", 0, f.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(ACT_INSTALL).setPackage(getPackageName());
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pend = PendingIntent.getBroadcast(this, 7, i, fl);
            s.commit(pend.getIntentSender());
        } catch (IOException | RuntimeException e) {
            try {
                pi.abandonSession(id);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    @SuppressWarnings("deprecation")
    private void onInstallResult(Intent it) {
        int st = it.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent conf = Build.VERSION.SDK_INT >= 33
                    ? it.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : it.getParcelableExtra(Intent.EXTRA_INTENT);
            if (conf != null) {
                conf.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(conf);
                    updSt = "confirm";
                } catch (Exception e) {
                    updBusy = false;
                    updSt = "err";
                    updErr = "kurulum ekranı açılamadı";
                }
            }
        } else if (st == PackageInstaller.STATUS_SUCCESS) {
            updSt = "done";
            updBusy = false;
        } else {
            updBusy = false;
            updSt = st == PackageInstaller.STATUS_FAILURE_ABORTED ? "cancel" : "err";
            String m = it.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            updErr = m == null ? ("durum " + st) : m;
        }
        updNotify();
    }

    @SuppressWarnings("deprecation")
    private void updInsets(WindowInsets in) {
        if (in == null) in = getWindow().getDecorView().getRootWindowInsets();
        updDiag(in);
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
        }
        // Android 10 ve öncesinde LAYOUT_STABLE yüzünden gizli çubuklar da pay olarak gelir; orada yalnız çentik kullanılır.
        if (l != insL || t != insT || r != insR || b != insB) {
            insL = l; insT = t; insR = r; insB = b;
            js("window.__cbIns&&window.__cbIns()");
        }
    }

    /** Ham ölçüler (oyun kendi kararını verir; bu sayede ileride kabuk değişmeden ayar yapılabilir). */
    private volatile String diagJson = "{}";

    @SuppressWarnings("deprecation")
    private void updDiag(WindowInsets in) {
        try {
            StringBuilder b = new StringBuilder("{");
            b.append("\"sdk\":").append(Build.VERSION.SDK_INT);
            b.append(",\"ver\":").append(BuildConfig.VERSION_CODE);
            b.append(",\"brand\":\"").append(Build.MANUFACTURER.replace("\"", "")).append("\"");
            View d = getWindow().getDecorView();
            b.append(",\"win\":[").append(d.getWidth()).append(",").append(d.getHeight()).append("]");
            android.graphics.Point real = new android.graphics.Point();
            getWindowManager().getDefaultDisplay().getRealSize(real);
            b.append(",\"real\":[").append(real.x).append(",").append(real.y).append("]");
            int[] loc = new int[2];
            d.getLocationOnScreen(loc);
            b.append(",\"pos\":[").append(loc[0]).append(",").append(loc[1]).append("]");
            if (in != null && Build.VERSION.SDK_INT >= 28) {
                DisplayCutout c = in.getDisplayCutout();
                if (c != null) {
                    b.append(",\"safe\":[").append(c.getSafeInsetLeft()).append(",").append(c.getSafeInsetTop()).append(",")
                            .append(c.getSafeInsetRight()).append(",").append(c.getSafeInsetBottom()).append("]");
                    int dl = 0, dt = 0, dr = 0, db = 0, W = d.getWidth(), H = d.getHeight();
                    for (android.graphics.Rect r : c.getBoundingRects()) {
                        if (r.left <= 0) dl = Math.max(dl, r.right);
                        if (r.top <= 0) dt = Math.max(dt, r.bottom);
                        if (W > 0 && r.right >= W) dr = Math.max(dr, W - r.left);
                        if (H > 0 && r.bottom >= H) db = Math.max(db, H - r.top);
                    }
                    b.append(",\"notch\":[").append(dl).append(",").append(dt).append(",").append(dr).append(",").append(db).append("]");
                }
            }
            if (in != null) {
                b.append(",\"sys\":[").append(in.getSystemWindowInsetLeft()).append(",").append(in.getSystemWindowInsetTop()).append(",")
                        .append(in.getSystemWindowInsetRight()).append(",").append(in.getSystemWindowInsetBottom()).append("]");
            }
            b.append("}");
            diagJson = b.toString();
        } catch (Exception e) {
            diagJson = "{\"err\":\"" + e.getClass().getSimpleName() + "\"}";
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

    @SuppressWarnings("deprecation")
    private void hideBars() {
        // Eski APK'daki bayraklar: LAYOUT_STABLE|LAYOUT_HIDE_NAV|LAYOUT_FULLSCREEN|HIDE_NAV|FULLSCREEN|IMMERSIVE_STICKY
        getWindow().getDecorView().setSystemUiVisibility(0x1706);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            c.hide(WindowInsetsCompat.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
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
        getSharedPreferences("ntf", MODE_PRIVATE).edit().putBoolean("fg", false).putLong("last", System.currentTimeMillis()).apply();
        js("window.__cbState&&window.__cbState(false)");
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // oyun açıkken uygulama dışı bildirim gönderilmez; açılınca eski bildirimler kalkar
        getSharedPreferences("ntf", MODE_PRIVATE).edit().putBoolean("fg", true).putLong("last", System.currentTimeMillis()).putInt("remN", 0).apply();
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancelAll();
        } catch (Exception ignored) {
        }
        if (web != null) {
            web.onResume();
            js("window.__cbState&&window.__cbState(true)");
        }
        hideBars();
        if (BuildConfig.SELF_UPDATE) {
            if (updWantPerm && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
                updWantPerm = false;
                updSt = "none";
                updStart();
            } else if (updWantPerm) {
                updWantPerm = false;
                updSt = "avail";
                updNotify();
            } else if ("confirm".equals(updSt)) {
                // Onay ekranı kapatıldı ama sonuç gelmedi: düğme yeniden kullanılabilsin.
                ui.postDelayed(() -> {
                    if ("confirm".equals(updSt)) {
                        updBusy = false;
                        updSt = "avail";
                        updNotify();
                    }
                }, 4000);
            }
            updCheck(false);
        }
    }

    @Override
    protected void onDestroy() {
        if (instRcv != null) {
            try {
                unregisterReceiver(instRcv);
            } catch (Exception ignored) {
            }
            instRcv = null;
        }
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
        /** Bildirim ayarları: açık mı, arkadaş kutusunu okumak için kimlik, son oynanma zamanı, oyunun zaten gösterdikleri. */
        @JavascriptInterface
        public void nset(String json) {
            try {
                JSONObject o = new JSONObject(json);
                android.content.SharedPreferences sp = getSharedPreferences("ntf", MODE_PRIVATE);
                android.content.SharedPreferences.Editor e = sp.edit();
                boolean on = o.optBoolean("on", true);
                e.putBoolean("on", on).putString("uid", o.optString("uid", "")).putString("rt", o.optString("rt", ""))
                        .putString("key", o.optString("key", "")).putString("proj", o.optString("proj", "")).putString("lang", o.optString("lang", "tr"));
                long last = o.optLong("last", 0);
                if (last > 0) e.putLong("last", last);
                org.json.JSONArray seen = o.optJSONArray("seen");
                if (seen != null) {
                    org.json.JSONArray old = new org.json.JSONArray(sp.getString("seen", "[]"));
                    java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
                    for (int i = 0; i < old.length(); i++) all.add(old.optString(i));
                    for (int i = 0; i < seen.length(); i++) all.add(seen.optString(i));
                    java.util.List<String> l = new java.util.ArrayList<>(all);
                    while (l.size() > 200) l.remove(0);
                    e.putString("seen", new org.json.JSONArray(l).toString());
                }
                e.apply();
                if (on) NotifJob.schedule(MainActivity.this);
                else NotifJob.cancel(MainActivity.this);
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public String nstate() {
            if (Build.VERSION.SDK_INT >= 33) {
                if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return "granted";
                return getSharedPreferences("ntf", MODE_PRIVATE).getBoolean("asked", false) && !shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS) ? "denied" : "default";
            }
            return NotifJob.canPost(MainActivity.this) ? "granted" : "denied";
        }

        @JavascriptInterface
        public void nperm() {
            runOnUiThread(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        android.content.SharedPreferences sp = getSharedPreferences("ntf", MODE_PRIVATE);
                        if (sp.getBoolean("asked", false) && !shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) {
                            // daha önce reddedildi: Android tekrar sormaz, uygulamanın bildirim ayarlarını aç
                            Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                            startActivity(i);
                        } else {
                            sp.edit().putBoolean("asked", true).apply();
                            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 77);
                        }
                    }
                    NotifJob.channel(MainActivity.this);
                } catch (Exception ignored) {
                }
            });
        }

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
        public String diag() {
            return diagJson;
        }

        @JavascriptInterface
        public String upd() {
            return updJson();
        }

        @JavascriptInterface
        public void updGo() {
            runOnUiThread(MainActivity.this::updStart);
        }

        @JavascriptInterface
        public void updCheck() {
            runOnUiThread(() -> MainActivity.this.updCheck(true));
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
