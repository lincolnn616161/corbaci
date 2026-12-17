package com.lincolnn.corbaci;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Oyun kapalıyken bildirimler (15 dakikada bir, Android'in iş zamanlayıcısıyla):
 *  - 5 saattir oyuna girilmediyse "personeller seni merak ediyor" hatırlatması (bir boşlukta en fazla 3 kez, 24 saat arayla)
 *  - arkadaş kutusunda yeni arkadaşlık isteği, hediye ya da yönetici hediyesi varsa haber verir.
 * Oyun açıkken hiçbir şey göndermez; oyun kendi içinde gösterir.
 */
public class NotifJob extends JobService {
    static final int JOB_ID = 4242;
    static final String CH = "corbaci";
    static final long HOUR = 3600_000L;

    static void schedule(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (js.getPendingJob(JOB_ID) != null) return;
            JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, NotifJob.class))
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .setPersisted(true)
                    .build();
            js.schedule(ji);
        } catch (Exception ignored) {
        }
    }

    static void cancel(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                work(getApplicationContext());
            } catch (Exception ignored) {
            }
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    static boolean canPost(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return false;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && (Build.VERSION.SDK_INT < 24 || nm.areNotificationsEnabled());
    }

    static void work(Context ctx) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences("ntf", MODE_PRIVATE);
        if (!p.getBoolean("on", true) || p.getBoolean("fg", false) || !canPost(ctx)) return;
        boolean en = "en".equals(p.getString("lang", "tr"));
        long now = System.currentTimeMillis(), last = p.getLong("last", 0);

        // 1) uzun süre girilmediyse hatırlatma
        if (last > 0 && now - last > 5 * HOUR) {
            long rem = p.getLong("rem", 0);
            int n = rem > last ? p.getInt("remN", 0) : 0;
            if (n < 3 && (rem <= last || now - rem > 24 * HOUR)) {
                String[] tr = {"Patron, personeller seni merak ediyor! Dükkana bir uğra.",
                        "Kazanlar kaynıyor, müşteriler kapıda. Patron neredesin?",
                        "Usta soruyor: Patron bugün dükkana gelecek mi?"};
                String[] enM = {"Boss, your staff are wondering where you are! Drop by the shop.",
                        "The pots are boiling and customers are at the door. Where are you, boss?",
                        "The chef is asking: is the boss coming in today?"};
                post(ctx, 100, en ? "Çorbacı Simülatörü" : "Çorbacı Simülatörü", (en ? enM : tr)[n % 3]);
                p.edit().putLong("rem", now).putInt("remN", n + 1).apply();
            }
        }

        // 2) arkadaş kutusu
        String uid = p.getString("uid", ""), rt = p.getString("rt", ""), key = p.getString("key", ""), proj = p.getString("proj", "");
        if (uid.isEmpty() || rt.isEmpty() || key.isEmpty() || proj.isEmpty()) return;
        String tok = idToken(key, rt);
        if (tok == null) return;
        String url = "https://firestore.googleapis.com/v1/projects/" + proj + "/databases/(default)/documents/inbox/" + uid + "/items?pageSize=50";
        JSONObject o = new JSONObject(http("GET", url, tok, null, null));
        JSONArray docs = o.optJSONArray("documents");
        if (docs == null) return;
        JSONArray seenA = new JSONArray(p.getString("seen", "[]"));
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < seenA.length(); i++) seen.add(seenA.optString(i));
        List<String> msgs = new ArrayList<>();
        for (int i = 0; i < docs.length(); i++) {
            JSONObject d = docs.optJSONObject(i);
            if (d == null) continue;
            String nm = d.optString("name", "");
            String id = nm.substring(nm.lastIndexOf('/') + 1);
            if (id.isEmpty() || seen.contains(id)) continue;
            seen.add(id);
            JSONObject f = d.optJSONObject("fields");
            String who = clean(f == null ? "" : f.optJSONObject("name") != null ? f.optJSONObject("name").optString("stringValue", "") : "");
            if (who.isEmpty()) who = en ? "A player" : "Bir oyuncu";
            char t = id.charAt(0);
            if (t == 'r') msgs.add(en ? "Boss, you have a new friend request: " + who : "Patron, yeni arkadaşlık isteğin var: " + who);
            else if (t == 'g') msgs.add(en ? "Boss, " + who + " sent you a gift!" : "Patron, " + who + " sana hediye gönderdi!");
            else if (t == 'a') msgs.add(en ? who + " accepted your friend request!" : who + " arkadaşlık isteğini kabul etti!");
            else if (t == 'm') msgs.add(en ? "Boss, a gift from the game team is waiting for you!" : "Patron, oyun yönetiminden sana hediye var!");
        }
        while (seen.size() > 200) seen.remove(0);
        p.edit().putString("seen", new JSONArray(seen).toString()).apply();
        if (msgs.size() == 1) post(ctx, 101, "Çorbacı Simülatörü", msgs.get(0));
        else if (msgs.size() > 1)
            post(ctx, 101, "Çorbacı Simülatörü", (en ? msgs.size() + " new notifications. " : msgs.size() + " yeni bildirim. ") + msgs.get(0));
    }

    static String clean(String s) {
        s = s.replaceAll("[\\p{Cntrl}<>]", "").trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    static String idToken(String key, String rt) {
        try {
            String body = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(rt, "UTF-8");
            JSONObject o = new JSONObject(http("POST", "https://securetoken.googleapis.com/v1/token?key=" + key, null, body, "application/x-www-form-urlencoded"));
            String t = o.optString("id_token", "");
            return t.isEmpty() ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    static String http(String method, String url, String bearer, String body, String type) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                return bo.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    static void channel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CH) != null) return;
        NotificationChannel ch = new NotificationChannel(CH, "Oyun bildirimleri", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Arkadaşlık istekleri, hediyeler ve hatırlatmalar");
        nm.createNotificationChannel(ch);
    }

    @SuppressWarnings("deprecation")
    static void post(Context ctx, int id, String title, String text) {
        try {
            if (!canPost(ctx)) return;
            channel(ctx);
            Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, CH) : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.ic_stat_corbaci).setContentTitle(title).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setColor(0xFFE9D96F).setAutoCancel(true).setContentIntent(pi).setShowWhen(true);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(id, b.build());
        } catch (Exception ignored) {
        }
    }
}
