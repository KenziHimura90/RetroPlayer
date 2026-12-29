package com.example.cassetteplayer;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.webkit.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> chooser;
    private static final int PICK = 42;
    private static final int REQ_AUDIO = 2;
    static final int REQ_EXPORT = 77, REQ_IMPORT = 78;
    private boolean started = false;
    private YaWave ya;
    private boolean keepOn = false;
    private int dimSec = 15;
    private boolean dimmed = false;
    private final Handler dimH = new Handler(Looper.getMainLooper());
    private final Runnable dimR = () -> { dimmed = true; setBright(0.01f); };

    private void setBright(float v) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = v;
        getWindow().setAttributes(lp);
    }

    private void applyScreen() {
        dimH.removeCallbacks(dimR);
        dimmed = false;
        setBright(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        if (keepOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (dimSec > 0) dimH.postDelayed(dimR, dimSec * 1000L);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (keepOn && (dimmed || ev.getAction() == MotionEvent.ACTION_UP)) applyScreen();
        return super.dispatchTouchEvent(ev);
    }

    @Override protected void onResume() {
        super.onResume();
        if (started && PlayerService.inst == null) {
            try {
                Intent si = new Intent(this, PlayerService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(si); else startService(si);
            } catch (Exception e) { }
        } else if (PlayerService.inst != null) {
            PlayerService.inst.refresh(true);
        }
        applyScreen();
    }

    @Override protected void onPause() {
        dimH.removeCallbacks(dimR);
        dimmed = false;
        setBright(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        super.onPause();
    }

    private String audioPerm() {
        return Build.VERSION.SDK_INT >= 33
            ? Manifest.permission.READ_MEDIA_AUDIO
            : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private void js(final String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    public class Bridge {
        @JavascriptInterface public void state(String title, boolean playing, long pos, long dur) {
            runOnUiThread(() -> {
                if (!started || PlayerService.inst == null) {
                    started = true;
                    try {
                        Intent si = new Intent(MainActivity.this, PlayerService.class);
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(si); else startService(si);
                    } catch (Exception e) { started = false; }
                }
                PlayerService.push(title, playing, pos, dur);
            });
        }

        @JavascriptInterface public void pick() {
            runOnUiThread(() -> {
                if (checkSelfPermission(audioPerm()) == PackageManager.PERMISSION_GRANTED) loadLibrary();
                else requestPermissions(new String[]{audioPerm()}, REQ_AUDIO);
            });
        }

        @JavascriptInterface public void saveState(String s) {
            getSharedPreferences("kh", 0).edit().putString("albums", s).apply();
        }

        @JavascriptInterface public String loadState() {
            return getSharedPreferences("kh", 0).getString("albums", "");
        }

        @JavascriptInterface public void remove(String id) { }

        @JavascriptInterface public void openWave() {
            runOnUiThread(() -> {
                try {
                    Intent in = getPackageManager().getLaunchIntentForPackage("ru.yandex.music");
                    if (in == null) {
                        in = new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=ru.yandex.music"));
                    }
                    in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(in);
                } catch (Exception e) { }
            });
        }

        @JavascriptInterface public void setYa(String token, String key) {
            SharedPreferences.Editor e = getSharedPreferences("kh_secret", 0).edit();
            if (token != null) e.putString("yw_token", token.trim());
            if (key != null) e.putString("yw_key", key.trim());
            e.apply();
        }

        @JavascriptInterface public String getYa() {
            SharedPreferences p = getSharedPreferences("kh_secret", 0);
            int tl = p.getString("yw_token", "").length(), kl = p.getString("yw_key", "").length();
            return (tl == 0 ? "0" : "1") + "," + (kl == 0 ? "0" : "1") + "," + tl + "," + kl;
        }

        @JavascriptInterface public void nsrc(String u) { NativePlayer.get(MainActivity.this).src(u); }
        @JavascriptInterface public void nplay() { NativePlayer.get(MainActivity.this).play(); }
        @JavascriptInterface public void npause() { NativePlayer.get(MainActivity.this).pause(); }
        @JavascriptInterface public void nstop() { NativePlayer.get(MainActivity.this).stop(); }
        @JavascriptInterface public void nseek(int ms) { NativePlayer.get(MainActivity.this).seek(ms); }
        @JavascriptInterface public void nvol(double v) { NativePlayer.get(MainActivity.this).vol(v); }
        @JavascriptInterface public void neq(String s) { NativePlayer.get(MainActivity.this).eq(s); }
        @JavascriptInterface public int npos() { return NativePlayer.get(MainActivity.this).pos(); }
        @JavascriptInterface public int ndur() { return NativePlayer.get(MainActivity.this).dur(); }

        @JavascriptInterface public void waveStart() { if (ya != null) ya.start(); }
        @JavascriptInterface public void waveMore(String id, String alb) { if (ya != null) ya.more(id, alb); }
        @JavascriptInterface public void waveFetch(String id) { if (ya != null) ya.fetch(id); }
        @JavascriptInterface public void waveFeedback(String type, String id, double sec) { if (ya != null) ya.feedback(type, id, sec); }

        @JavascriptInterface public void exportSettings() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/json");
                    i.putExtra(Intent.EXTRA_TITLE, "RetroPlayers_backup.json");
                    startActivityForResult(i, REQ_EXPORT);
                } catch (Exception e) { android.widget.Toast.makeText(MainActivity.this, "Не удалось открыть выбор файла", android.widget.Toast.LENGTH_LONG).show(); }
            });
        }

        @JavascriptInterface public void importSettings() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    startActivityForResult(i, REQ_IMPORT);
                } catch (Exception e) { android.widget.Toast.makeText(MainActivity.this, "Не удалось открыть выбор файла", android.widget.Toast.LENGTH_LONG).show(); }
            });
        }

        @JavascriptInterface public void savePrefs(String s) {
            getSharedPreferences("kh", 0).edit().putString("prefs", s).apply();
        }

        @JavascriptInterface public String loadPrefs() {
            return getSharedPreferences("kh", 0).getString("prefs", "");
        }

        @JavascriptInterface public void setScreen(boolean keep, int dim) {
            getSharedPreferences("kh", 0).edit().putBoolean("keep", keep).putInt("dim", dim).apply();
            runOnUiThread(() -> { keepOn = keep; dimSec = dim; applyScreen(); });
        }

        @JavascriptInterface public String getScreen() {
            return getSharedPreferences("kh", 0).getBoolean("keep", false) + "," + getSharedPreferences("kh", 0).getInt("dim", 15);
        }

        @JavascriptInterface public void savePos(String s) {
            getSharedPreferences("kh", 0).edit().putString("pos", s).apply();
        }

        @JavascriptInterface public String loadPos() {
            return getSharedPreferences("kh", 0).getString("pos", "");
        }
    }

    private void loadLibrary() {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            Cursor c = null;
            try {
                String[] pr = {
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.DURATION
                };
                c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, pr,
                    MediaStore.Audio.Media.IS_MUSIC + " != 0", null, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        JSONArray r = new JSONArray();
                        r.put(c.getLong(0));
                        r.put(c.getString(1) == null ? "" : c.getString(1));
                        r.put(c.getString(2) == null ? "" : c.getString(2));
                        r.put(c.getString(3) == null ? "" : c.getString(3));
                        r.put(c.getLong(4));
                        out.put(r);
                    }
                }
            } catch (Exception e) {
            } finally {
                if (c != null) c.close();
            }
            String s = out.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
            js("window.onLibrary&&window.onLibrary(" + s + ")");
        }).start();
    }

    static class Lim extends FilterInputStream {
        long left;
        ParcelFileDescriptor pfd;
        Lim(InputStream in, long n, ParcelFileDescriptor p) { super(in); left = n; pfd = p; }
        @Override public void close() throws IOException {
            try { super.close(); } finally {
                if (pfd != null) { try { pfd.close(); } catch (Exception e) { } }
            }
        }
        @Override public int read() throws IOException {
            if (left <= 0) return -1;
            int r = super.read();
            if (r >= 0) left--;
            return r;
        }
        @Override public int read(byte[] b, int o, int l) throws IOException {
            if (left <= 0) return -1;
            int r = super.read(b, o, (int) Math.min((long) l, left));
            if (r > 0) left -= r;
            return r;
        }
    }

    private WebResourceResponse serveYw(WebResourceRequest req, String id) {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Accept-Ranges", "bytes");
        try {
            java.io.File f = ya == null ? null : ya.fileFor(id);
            if (f == null) throw new IOException("no file");
            String nm = f.getName();
            String mime = nm.endsWith(".flac") ? "audio/flac" : (nm.endsWith(".m4a") ? "audio/mp4" : "audio/mpeg");
            long len = f.length();
            long start = 0, end = len - 1;
            boolean part = false;
            String rg = req.getRequestHeaders().get("Range");
            if (rg != null && rg.startsWith("bytes=")) {
                try {
                    String[] p = rg.substring(6).split("-", 2);
                    if (p[0].isEmpty() && p.length > 1 && !p[1].isEmpty()) {
                        start = Math.max(0, len - Long.parseLong(p[1]));
                    } else {
                        if (!p[0].isEmpty()) start = Long.parseLong(p[0]);
                        if (p.length > 1 && !p[1].isEmpty()) end = Long.parseLong(p[1]);
                    }
                    if (end >= len) end = len - 1;
                    if (start <= end) part = true; else { start = 0; end = len - 1; }
                } catch (Exception e) { start = 0; end = len - 1; }
            }
            FileInputStream fis = new FileInputStream(f);
            fis.getChannel().position(start);
            long n = end - start + 1;
            h.put("Content-Length", String.valueOf(n));
            if (part) {
                h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
                return new WebResourceResponse(mime, null, 206, "Partial Content", h, new Lim(fis, n, null));
            }
            return new WebResourceResponse(mime, null, 200, "OK", h, new Lim(fis, n, null));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", h, new ByteArrayInputStream(new byte[0]));
        }
    }

    private WebResourceResponse serve(WebResourceRequest req) {
        Uri u = req.getUrl();
        String path = u.getPath();
        if ("appassets.local".equals(u.getHost()) && path != null && path.startsWith("/yw/")) return serveYw(req, path.substring(4));
        if (!"appassets.local".equals(u.getHost()) || path == null || !path.startsWith("/ms/")) return null;
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Accept-Ranges", "bytes");
        try {
            long id = Long.parseLong(path.substring(4));
            Uri doc = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
            ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(doc, "r");
            if (pfd == null) throw new IOException("no fd");
            String mime = getContentResolver().getType(doc);
            if (mime == null || !mime.startsWith("audio/")) mime = "audio/mpeg";
            long len = pfd.getStatSize();
            long start = 0, end = len - 1;
            boolean part = false;
            String rg = req.getRequestHeaders().get("Range");
            if (rg != null && rg.startsWith("bytes=")) {
                try {
                    String[] p = rg.substring(6).split("-", 2);
                    if (p[0].isEmpty() && p.length > 1 && !p[1].isEmpty()) {
                        start = Math.max(0, len - Long.parseLong(p[1]));
                    } else {
                        if (!p[0].isEmpty()) start = Long.parseLong(p[0]);
                        if (p.length > 1 && !p[1].isEmpty()) end = Long.parseLong(p[1]);
                    }
                    if (end >= len) end = len - 1;
                    if (start <= end) part = true; else { start = 0; end = len - 1; }
                } catch (Exception e) { start = 0; end = len - 1; }
            }
            FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
            fis.getChannel().position(start);
            long n = end - start + 1;
            h.put("Content-Length", String.valueOf(n));
            if (part) {
                h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
                return new WebResourceResponse(mime, null, 206, "Partial Content", h, new Lim(fis, n, pfd));
            }
            return new WebResourceResponse(mime, null, 200, "OK", h, new Lim(fis, n, pfd));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", h, new ByteArrayInputStream(new byte[0]));
        }
    }

    private boolean pageReady = false;
    private String queuedCmd = null;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences oldP = getSharedPreferences("kh", 0);
        if (oldP.contains("yw_token") || oldP.contains("yw_key")) {
            SharedPreferences.Editor se = getSharedPreferences("kh_secret", 0).edit();
            se.putString("yw_token", oldP.getString("yw_token", ""));
            se.putString("yw_key", oldP.getString("yw_key", ""));
            se.apply();
            oldP.edit().remove("yw_token").remove("yw_key").apply();
        }
        keepOn = getSharedPreferences("kh", 0).getBoolean("keep", false);
        dimSec = getSharedPreferences("kh", 0).getInt("dim", 15);
        getWindow().setStatusBarColor(Color.parseColor("#8a0a1f"));
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        ya = new YaWave(getCacheDir(), getSharedPreferences("kh_secret", 0), code -> runOnUiThread(() -> web.evaluateJavascript(code, null)));
        web.addJavascriptInterface(new Bridge(), "Android");
        NativePlayer.get(this).setEv(name -> runOnUiThread(() -> { web.resumeTimers(); web.evaluateJavascript("window.__np&&window.__np('" + name + "')", null); }));
        PlayerService.setCb(cmd -> runOnUiThread(() -> {
            if (!pageReady) { queuedCmd = cmd; return; }
            web.resumeTimers();
            web.evaluateJavascript("window.hwCmd&&window.hwCmd('" + cmd + "')", null);
        }));
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("audio/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try { startActivityForResult(Intent.createChooser(i, "Выберите музыку"), PICK); }
                catch (Exception e) { chooser = null; return false; }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                pageReady = true;
                final String q = queuedCmd; queuedCmd = null;
                if (q != null) v.postDelayed(() -> v.evaluateJavascript("window.hwCmd&&window.hwCmd('" + q + "')", null), 900);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                WebResourceResponse x = serve(r);
                return x != null ? x : super.shouldInterceptRequest(v, r);
            }
        });
        try {
            InputStream in = getAssets().open("index.html");
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            web.loadDataWithBaseURL("https://appassets.local/", o.toString("UTF-8"), "text/html", "UTF-8", null);
        } catch (Exception e) { web.loadData("Ошибка загрузки", "text/plain", "UTF-8"); }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_AUDIO) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) loadLibrary();
            else js("window.onLibDenied&&window.onLibDenied()");
        }
    }

    private void doExport(Uri uri) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("app", "RetroPlayers");
            o.put("version", 1);
            org.json.JSONObject d = new org.json.JSONObject();
            for (Map.Entry<String, ?> en : getSharedPreferences("kh", 0).getAll().entrySet()) {
                if (en.getKey().startsWith("yw_")) continue;
                d.put(en.getKey(), en.getValue());
            }
            o.put("data", d);
            java.io.OutputStream os = getContentResolver().openOutputStream(uri, "wt");
            os.write(o.toString(1).getBytes("UTF-8"));
            os.close();
            android.widget.Toast.makeText(this, "Настройки сохранены в файл", android.widget.Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Не удалось сохранить файл", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void doImport(Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            org.json.JSONObject o = new org.json.JSONObject(bo.toString("UTF-8"));
            if (!"RetroPlayers".equals(o.optString("app"))) throw new Exception("bad");
            org.json.JSONObject d = o.getJSONObject("data");
            SharedPreferences.Editor e = getSharedPreferences("kh", 0).edit();
            java.util.Iterator<String> it = d.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (k.startsWith("yw_")) continue;
                Object v = d.get(k);
                if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) e.putInt(k, (Integer) v);
                else if (v instanceof Long) e.putLong(k, (Long) v);
                else if (v instanceof String) e.putString(k, (String) v);
            }
            e.commit();
            android.widget.Toast.makeText(this, "Настройки загружены", android.widget.Toast.LENGTH_LONG).show();
            recreate();
        } catch (Exception ex) {
            android.widget.Toast.makeText(this, "Это не файл настроек RetroPlayers", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_EXPORT || req == REQ_IMPORT) {
            if (res == Activity.RESULT_OK && data != null && data.getData() != null) {
                if (req == REQ_EXPORT) doExport(data.getData()); else doImport(data.getData());
            }
            super.onActivityResult(req, res, data);
            return;
        }
        if (req == PICK && chooser != null) {
            chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            chooser = null;
        }
        super.onActivityResult(req, res, data);
    }

    @Override public void onBackPressed() { moveTaskToBack(true); }

    @Override protected void onDestroy() {
        PlayerService.setCb(null);
        if (isFinishing()) { NativePlayer.drop(); stopService(new Intent(this, PlayerService.class)); }
        else NativePlayer.get(this).setEv(null);
        super.onDestroy();
    }
}
