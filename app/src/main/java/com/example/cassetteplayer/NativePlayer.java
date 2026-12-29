package com.example.cassetteplayer;

import android.content.ContentUris;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import java.io.File;

/** Нативное воспроизведение на ExoPlayer (Media3) с собственным программным эквалайзером EqProcessor. */
@UnstableApi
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

    private final Context ctx;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final EqProcessor eqp = new EqProcessor();
    private ExoPlayer pl;
    private volatile int posC = 0, durC = 0;
    private boolean metaSent = false, endSent = false;
    private float vol = 0.8f;
    private volatile Ev ev;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            sync();
            if (pl != null && pl.isPlaying()) h.postDelayed(this, 250);
        }
    };

    private NativePlayer(Context c) { ctx = c; }

    void setEv(Ev e) { ev = e; }

    private void emit(String n) {
        Ev e = ev;
        if (e != null) e.on(n);
    }

    private AudioSink sink(Context c) {
        return new DefaultAudioSink.Builder(c)
            .setEnableFloatOutput(false)
            .setAudioProcessors(new AudioProcessor[]{eqp})
            .build();
    }

    private ExoPlayer ensure() {
        if (pl != null) return pl;
        DefaultRenderersFactory rf = new DefaultRenderersFactory(ctx) {
            protected AudioSink buildAudioSink(Context c, boolean f, boolean p) { return sink(c); }
            protected AudioSink buildAudioSink(Context c, boolean f, boolean p, boolean o) { return sink(c); }
        };
        rf.setEnableDecoderFallback(true);
        ExoPlayer p = new ExoPlayer.Builder(ctx, rf).build();
        p.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        p.setHandleAudioBecomingNoisy(true);
        p.setVolume(vol);
        p.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int s) {
                sync();
                if (s == Player.STATE_READY && !metaSent) {
                    metaSent = true;
                    emit("meta");
                } else if (s == Player.STATE_ENDED && !endSent) {
                    endSent = true;
                    if (pl != null) pl.setPlayWhenReady(false);
                    emit("ended");
                }
            }
            @Override public void onPlayWhenReadyChanged(boolean pwr, int reason) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                    || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return;
                emit(pwr ? "play" : "pause");
            }
            @Override public void onPlaybackSuppressionReasonChanged(int r) {
                if (pl == null || !pl.getPlayWhenReady()) return;
                emit(r == Player.PLAYBACK_SUPPRESSION_REASON_NONE ? "play" : "pause");
            }
            @Override public void onIsPlayingChanged(boolean playing) {
                sync();
                if (playing) { h.removeCallbacks(tick); h.post(tick); }
            }
            @Override public void onPlayerError(PlaybackException e) { emit("error"); }
            @Override public void onPositionDiscontinuity(Player.PositionInfo o, Player.PositionInfo n, int r) {
                if (r == Player.DISCONTINUITY_REASON_SEEK) { sync(); emit("seeked"); }
            }
        });
        pl = p;
        return p;
    }

    private void sync() {
        ExoPlayer p = pl;
        if (p == null) return;
        try {
            posC = (int) Math.max(0, p.getCurrentPosition());
            long d = p.getDuration();
            if (d != C.TIME_UNSET && d > 0) durC = (int) d;
        } catch (Exception e) { }
    }

    void src(String url) { h.post(() -> doSrc(url)); }

    private void doSrc(String url) {
        try {
            String path = Uri.parse(url).getPath();
            if (path == null) throw new Exception("path");
            Uri uri;
            if (path.startsWith("/ms/")) {
                uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(path.substring(4)));
            } else if (path.startsWith("/yw/")) {
                File f = YaWave.find(new File(ctx.getCacheDir(), "yw"), path.substring(4));
                if (f == null) throw new Exception("no file");
                uri = Uri.fromFile(f);
            } else throw new Exception("bad url");
            ExoPlayer p = ensure();
            metaSent = false; endSent = false; posC = 0; durC = 0;
            p.setPlayWhenReady(false);
            p.setMediaItem(MediaItem.fromUri(uri));
            p.prepare();
        } catch (Exception e) {
            emit("error");
        }
    }

    void play() {
        h.post(() -> {
            ExoPlayer p = pl;
            if (p == null) return;
            if (p.getPlaybackState() == Player.STATE_ENDED) { endSent = false; p.seekTo(0); }
            p.setPlayWhenReady(true);
        });
    }

    void pause() {
        h.post(() -> {
            ExoPlayer p = pl;
            if (p == null) return;
            p.setPlayWhenReady(false);
            sync();
        });
    }

    void stop() {
        h.post(() -> {
            ExoPlayer p = pl;
            if (p == null) return;
            p.setPlayWhenReady(false);
            p.stop();
            p.clearMediaItems();
            posC = 0; durC = 0; metaSent = false; endSent = false;
        });
    }

    void seek(int ms) {
        int t = Math.max(0, ms);
        posC = t;
        h.post(() -> {
            ExoPlayer p = pl;
            if (p == null) return;
            endSent = false;
            p.seekTo(t);
        });
    }

    int pos() { return posC; }

    int dur() { return durC; }

    void vol(double v) {
        vol = (float) Math.max(0, Math.min(1, v));
        h.post(() -> { if (pl != null) pl.setVolume(vol); });
    }

    void eq(String csv) {
        try {
            String[] s = csv.split(",");
            int[] g = new int[5];
            for (int i = 0; i < 5 && i < s.length; i++)
                g[i] = Math.max(-12, Math.min(12, (int) Math.round(Double.parseDouble(s[i].trim()))));
            eqp.setGains(g);
        } catch (Exception e) { }
    }

    private void release() {
        h.removeCallbacks(tick);
        ExoPlayer p = pl;
        pl = null;
        if (p != null) { try { p.release(); } catch (Exception e) { } }
    }
}
