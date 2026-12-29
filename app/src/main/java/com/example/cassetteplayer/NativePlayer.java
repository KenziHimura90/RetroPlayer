package com.example.cassetteplayer;

import android.content.ContentUris;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.Equalizer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.io.File;

/** Нативное воспроизведение: MediaPlayer + системный Equalizer. Веб-часть только управляет им через мост. */
final class NativePlayer {
    interface Ev { void on(String name); }

    private static NativePlayer inst;

    static synchronized NativePlayer get(Context c) {
        if (inst == null) inst = new NativePlayer(c.getApplicationContext());
        return inst;
    }

    static synchronized void drop() {
        if (inst != null) {
            inst.ev = null;
            inst.release();
            inst = null;
        }
    }

    private static final int[] FREQ = {60, 230, 910, 3600, 14000};
    private final Context ctx;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final AudioManager am;
    private final int sid;
    private volatile MediaPlayer mp;
    private volatile boolean prepared = false;
    private volatile int dur = 0;
    private boolean wantPlay = false, ducked = false, lostTransient = false, hasFocus = false;
    private int pendingSeek = -1;
    private float vol = 0.8f;
    private final int[] gains = new int[5];
    private Equalizer eq;
    private AudioFocusRequest focusReq;
    private volatile Ev ev;

    private final AudioManager.OnAudioFocusChangeListener fl = c -> h.post(() -> onFocus(c));

    private NativePlayer(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int s = -1;
        try { s = am.generateAudioSessionId(); } catch (Exception e) { }
        sid = s;
    }

    void setEv(Ev e) { ev = e; }

    private void emit(String n) {
        Ev e = ev;
        if (e != null) e.on(n);
    }

    private AudioAttributes attrs() {
        return new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    void src(String url) { h.post(() -> doSrc(url)); }

    private void doSrc(String url) {
        killPlayer();
        prepared = false; dur = 0; pendingSeek = -1; wantPlay = false; ducked = false; lostTransient = false;
        try {
            String path = Uri.parse(url).getPath();
            if (path == null) throw new Exception("path");
            File f = null;
            Uri uri = null;
            if (path.startsWith("/ms/")) {
                uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(path.substring(4)));
            } else if (path.startsWith("/yw/")) {
                f = YaWave.find(new File(ctx.getCacheDir(), "yw"), path.substring(4));
                if (f == null) throw new Exception("no file");
            } else throw new Exception("bad url");
            final MediaPlayer p = new MediaPlayer();
            mp = p;
            if (sid > 0) p.setAudioSessionId(sid);
            p.setAudioAttributes(attrs());
            p.setOnPreparedListener(m -> {
                if (m != mp) return;
                prepared = true;
                dur = Math.max(0, m.getDuration());
                applyVol();
                if (pendingSeek >= 0) { seekNow(pendingSeek); pendingSeek = -1; }
                emit("meta");
                if (wantPlay) startNow();
            });
            p.setOnCompletionListener(m -> {
                if (m != mp) return;
                wantPlay = false;
                abandon();
                emit("ended");
            });
            p.setOnErrorListener((m, w, x) -> {
                if (m != mp) return true;
                prepared = false; wantPlay = false;
                emit("error");
                return true;
            });
            p.setOnSeekCompleteListener(m -> { if (m == mp) emit("seeked"); });
            if (f != null) p.setDataSource(f.getAbsolutePath()); else p.setDataSource(ctx, uri);
            applyEq();
            p.prepareAsync();
        } catch (Exception e) {
            killPlayer();
            emit("error");
        }
    }

    void play() {
        h.post(() -> {
            wantPlay = true;
            MediaPlayer p = mp;
            try { if (p != null && prepared && !p.isPlaying()) startNow(); } catch (Exception e) { }
        });
    }

    private void startNow() {
        MediaPlayer p = mp;
        if (p == null) return;
        if (!requestFocus()) { wantPlay = false; emit("pause"); return; }
        try { p.start(); } catch (Exception e) { wantPlay = false; emit("error"); }
    }

    void pause() {
        h.post(() -> {
            wantPlay = false; lostTransient = false;
            MediaPlayer p = mp;
            try { if (p != null && prepared && p.isPlaying()) p.pause(); } catch (Exception e) { }
            abandon();
        });
    }

    void stop() {
        h.post(() -> { killPlayer(); abandon(); });
    }

    void seek(int ms) {
        h.post(() -> {
            if (mp != null && prepared) seekNow(ms); else pendingSeek = Math.max(0, ms);
        });
    }

    private void seekNow(int ms) {
        MediaPlayer p = mp;
        if (p == null) return;
        try {
            int t = Math.max(0, ms);
            if (Build.VERSION.SDK_INT >= 26) p.seekTo(t, MediaPlayer.SEEK_CLOSEST); else p.seekTo(t);
        } catch (Exception e) { }
    }

    int pos() {
        MediaPlayer p = mp;
        if (p == null || !prepared) return Math.max(0, pendingSeek);
        try { return p.getCurrentPosition(); } catch (Exception e) { return 0; }
    }

    int dur() { return dur; }

    void vol(double v) {
        vol = (float) Math.max(0, Math.min(1, v));
        h.post(this::applyVol);
    }

    private void applyVol() {
        MediaPlayer p = mp;
        if (p == null) return;
        float v = ducked ? vol * 0.25f : vol;
        try { p.setVolume(v, v); } catch (Exception e) { }
    }

    void eq(String csv) {
        try {
            String[] s = csv.split(",");
            for (int i = 0; i < 5 && i < s.length; i++) gains[i] = Math.max(-12, Math.min(12, (int) Math.round(Double.parseDouble(s[i].trim()))));
        } catch (Exception e) { return; }
        h.post(this::applyEq);
    }

    private void applyEq() {
        if (sid <= 0) return;
        boolean any = false;
        for (int g : gains) if (g != 0) any = true;
        try {
            if (eq == null) {
                if (!any) return;
                eq = new Equalizer(0, sid);
            }
            short nb = eq.getNumberOfBands();
            short[] r = eq.getBandLevelRange();
            for (short b = 0; b < nb; b++) {
                double cf = Math.max(1, eq.getCenterFreq(b) / 1000.0);
                int best = 0;
                double bd = 1e9;
                for (int k = 0; k < FREQ.length; k++) {
                    double d = Math.abs(Math.log(cf / FREQ[k]));
                    if (d < bd) { bd = d; best = k; }
                }
                int lvl = Math.max(r[0], Math.min(r[1], gains[best] * 100));
                eq.setBandLevel(b, (short) lvl);
            }
            eq.setEnabled(any);
        } catch (Exception e) { }
    }

    private boolean requestFocus() {
        if (hasFocus) return true;
        int r;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs()).setOnAudioFocusChangeListener(fl).build();
                r = am.requestAudioFocus(focusReq);
            } else {
                r = am.requestAudioFocus(fl, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Exception e) { return true; }
        hasFocus = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        return hasFocus;
    }

    private void abandon() {
        if (!hasFocus) return;
        hasFocus = false;
        try {
            if (Build.VERSION.SDK_INT >= 26) { if (focusReq != null) am.abandonAudioFocusRequest(focusReq); }
            else am.abandonAudioFocus(fl);
        } catch (Exception e) { }
    }

    private boolean playingNow() {
        MediaPlayer p = mp;
        try { return p != null && prepared && p.isPlaying(); } catch (Exception e) { return false; }
    }

    private void onFocus(int c) {
        MediaPlayer p = mp;
        switch (c) {
            case AudioManager.AUDIOFOCUS_LOSS:
                if (playingNow()) { try { p.pause(); } catch (Exception e) { } emit("pause"); }
                wantPlay = false; lostTransient = false; hasFocus = false;
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (playingNow()) { try { p.pause(); } catch (Exception e) { } lostTransient = true; emit("pause"); }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                ducked = true; applyVol();
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                ducked = false; applyVol();
                if (lostTransient && p != null && prepared) {
                    lostTransient = false; wantPlay = true;
                    try { p.start(); emit("play"); } catch (Exception e) { }
                }
                break;
            default: break;
        }
    }

    private void killPlayer() {
        MediaPlayer p = mp;
        mp = null;
        prepared = false;
        wantPlay = false;
        if (p != null) {
            try { p.setOnPreparedListener(null); p.setOnCompletionListener(null); p.setOnErrorListener(null); p.setOnSeekCompleteListener(null); } catch (Exception e) { }
            try { p.release(); } catch (Exception e) { }
        }
    }

    private void release() {
        killPlayer();
        abandon();
        if (eq != null) { try { eq.release(); } catch (Exception e) { } eq = null; }
    }
}
