package com.example.cassetteplayer;

import android.content.SharedPreferences;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.crypto.CipherInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Личный режим: неофициальный доступ к «Моей волне». Токен и ключ вводит пользователь. */
class YaWave {
    interface Out { void js(String code); }

    private static final String BASE = "https://api.music.yandex.net";
    private final ExecutorService api = Executors.newSingleThreadExecutor();
    private final ExecutorService dl = Executors.newSingleThreadExecutor();
    private final SharedPreferences sp;
    private final File dir;
    private final Out out;
    private String sid = "", batch = "";
    private final java.util.ArrayList<String> seen = new java.util.ArrayList<>();

    YaWave(File cache, SharedPreferences prefs, Out o) {
        dir = new File(cache, "yw");
        dir.mkdirs();
        sp = prefs;
        out = o;
    }

    static String q(String s) { return JSONObject.quote(s == null ? "" : s); }

    private String token() { return sp.getString("yw_token", ""); }
    private String key() { return sp.getString("yw_key", ""); }

    private String http(String method, String path, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(path.startsWith("http") ? path : BASE + path).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization", "OAuth " + token());
        c.setRequestProperty("X-Yandex-Music-Client", "YandexMusicAndroid/24023621");
        c.setRequestProperty("User-Agent", "Yandex-Music-API");
        c.setRequestProperty("Accept", "application/json");
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write(body.getBytes("UTF-8"));
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String s = "";
        if (is != null) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            s = bo.toString("UTF-8");
        }
        if (code >= 400) throw new Exception("HTTP " + code + " " + method + " " + path.split("\\?")[0] + " " + (s.length() > 160 ? s.substring(0, 160) : s));
        return s;
    }

    private JSONArray parse(JSONObject res) throws Exception {
        JSONArray seq = res.optJSONArray("sequence");
        JSONArray arr = new JSONArray();
        if (seq == null) return arr;
        for (int i = 0; i < seq.length(); i++) {
            JSONObject t = seq.getJSONObject(i).optJSONObject("track");
            if (t == null) continue;
            String id = t.optString("id").split(":")[0];
            String alb = "";
            JSONArray al = t.optJSONArray("albums");
            if (al != null && al.length() > 0) alb = al.getJSONObject(0).optString("id");
            String art = "";
            JSONArray ar = t.optJSONArray("artists");
            if (ar != null && ar.length() > 0) art = ar.getJSONObject(0).optString("name");
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("aid", alb);
            o.put("title", t.optString("title"));
            o.put("artist", art);
            o.put("ms", t.optLong("durationMs"));
            arr.put(o);
            seen.add(alb.isEmpty() ? id : id + ":" + alb);
        }
        return arr;
    }

    private void fail(String where, Exception e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        out.js("window.onWaveError&&window.onWaveError(" + q(where + ": " + m) + ")");
    }

    void start() {
        api.execute(() -> {
            try {
                if (token().isEmpty()) throw new Exception("не задан токен");
                String r = http("POST", "/rotor/session/new", "{\"seeds\":[\"user:onyourwave\"],\"includeTracksInResponse\":true}");
                JSONObject j = new JSONObject(r);
                JSONObject res = j.has("result") ? j.getJSONObject("result") : j;
                sid = res.optString("radioSessionId");
                batch = res.optString("batchId");
                seen.clear();
                JSONArray tr = parse(res);
                JSONObject o = new JSONObject();
                o.put("tracks", tr);
                o.put("append", false);
                try {
                    JSONObject ev = new JSONObject();
                    ev.put("type", "radioStarted");
                    ev.put("timestamp", now());
                    ev.put("from", "radio-mobile-user-onyourwave-default");
                    JSONObject fb = new JSONObject();
                    fb.put("event", ev);
                    fb.put("batchId", batch);
                    http("POST", "/rotor/session/" + sid + "/feedback", fb.toString());
                } catch (Exception e0) { }
                out.js("window.onWaveTracks&&window.onWaveTracks(" + o.toString() + ")");
            } catch (Exception e) { fail("старт волны", e); }
        });
    }

    void more(String lastId, String lastAlbum) {
        api.execute(() -> {
            try {
                if (sid.isEmpty()) throw new Exception("нет сессии");
                JSONArray queue = new JSONArray();
                int from = Math.max(0, seen.size() - 40);
                for (int i = from; i < seen.size(); i++) queue.put(seen.get(i));
                String r = http("POST", "/rotor/session/" + sid + "/tracks", "{\"queue\":" + queue.toString() + "}");
                JSONObject j = new JSONObject(r);
                JSONObject res = j.has("result") ? j.getJSONObject("result") : j;
                String b = res.optString("batchId");
                if (!b.isEmpty()) batch = b;
                JSONObject o = new JSONObject();
                o.put("tracks", parse(res));
                o.put("append", true);
                out.js("window.onWaveTracks&&window.onWaveTracks(" + o.toString() + ")");
            } catch (Exception e) { fail("продолжение волны", e); }
        });
    }

    void feedback(String type, String trackId, double seconds) {
        api.execute(() -> {
            try {
                if (sid.isEmpty()) return;
                JSONObject ev = new JSONObject();
                ev.put("type", type);
                ev.put("timestamp", now());
                ev.put("trackId", trackId);
                ev.put("totalPlayedSeconds", seconds);
                JSONObject b = new JSONObject();
                b.put("event", ev);
                b.put("batchId", batch);
                http("POST", "/rotor/session/" + sid + "/feedback", b.toString());
            } catch (Exception e) { }
        });
    }

    private static String now() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date()) + "+00:00";
    }

    private String sign(String data) throws Exception {
        String k = key();
        if (k.isEmpty()) throw new Exception("не задан ключ подписи");
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(k.getBytes("UTF-8"), "HmacSHA256"));
        String s = Base64.encodeToString(m.doFinal(data.getBytes("UTF-8")), Base64.NO_WRAP);
        while (s.endsWith("=")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private JSONObject info(String id, String quality, String codecs, String transport) throws Exception {
        long ts = System.currentTimeMillis() / 1000;
        String data = ts + id + quality + codecs.replace(",", "") + transport;
        String url = "/get-file-info?ts=" + ts + "&trackId=" + id + "&quality=" + quality
            + "&codecs=" + URLEncoder.encode(codecs, "UTF-8") + "&transports=" + transport
            + "&sign=" + URLEncoder.encode(sign(data), "UTF-8");
        JSONObject j = new JSONObject(http("GET", url, null));
        JSONObject res = j.has("result") ? j.getJSONObject("result") : j;
        return res.getJSONObject("downloadInfo");
    }

    static File find(File dir, String id) {
        File[] fs = dir.listFiles();
        if (fs == null) return null;
        for (File f : fs) if (f.getName().startsWith(id + ".") && !f.getName().endsWith(".tmp") && f.length() > 0) return f;
        return null;
    }

    File fileFor(String id) { return find(dir, id); }

    private void clean() {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= 8) return;
        Arrays.sort(fs, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < fs.length - 8; i++) fs[i].delete();
    }

    void fetch(String id) {
        dl.execute(() -> {
            try {
                if (id == null || !id.matches("\\d+")) throw new Exception("плохой id");
                File have = find(dir, id);
                if (have != null) { have.setLastModified(System.currentTimeMillis()); ok(id); return; }
                clean();
                JSONObject d;
                try {
                    d = info(id, "nq", "mp3", "raw");
                } catch (Exception e1) {
                    d = info(id, "nq", "flac,aac,he-aac,mp3,flac-mp4,aac-mp4,he-aac-mp4", "encraw");
                }
                String qual = d.optString("quality");
                if (qual.contains("preview")) throw new Exception("доступен только фрагмент (проверьте токен и подписку)");
                String url = d.optString("url");
                if (url.isEmpty() && d.optJSONArray("urls") != null) url = d.getJSONArray("urls").getString(0);
                if (url.isEmpty()) throw new Exception("нет ссылки на файл");
                String codec = d.optString("codec");
                String ext = codec.contains("flac") ? "flac" : (codec.contains("aac") ? "m4a" : "mp3");
                String hex = d.optString("key");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "Yandex-Music-API");
                if (c.getResponseCode() >= 400) throw new Exception("загрузка HTTP " + c.getResponseCode());
                InputStream in = c.getInputStream();
                if (!hex.isEmpty()) {
                    byte[] kb = new byte[hex.length() / 2];
                    for (int i = 0; i < kb.length; i++) kb[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
                    Cipher ci = Cipher.getInstance("AES/CTR/NoPadding");
                    ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(kb, "AES"), new IvParameterSpec(new byte[16]));
                    in = new CipherInputStream(in, ci);
                }
                File tmp = new File(dir, id + ".tmp");
                FileOutputStream fo = new FileOutputStream(tmp);
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
                fo.close();
                in.close();
                if (!tmp.renameTo(new File(dir, id + "." + ext))) throw new Exception("не удалось сохранить файл");
                ok(id);
            } catch (Exception e) {
                out.js("window.onWaveFile&&window.onWaveFile(" + q(id) + ",false," + q(e.getMessage() == null ? e.toString() : e.getMessage()) + ")");
            }
        });
    }

    private void ok(String id) {
        out.js("window.onWaveFile&&window.onWaveFile(" + q(id) + ",true,'')");
    }
}
