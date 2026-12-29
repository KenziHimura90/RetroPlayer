package com.example.cassetteplayer;

import android.app.*;
import android.content.*;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;
import android.view.KeyEvent;

public class PlayerService extends Service {
    public interface Cb { void onCmd(String cmd); }
    public static Cb cb;
    static String pending = null;
    static long pendingAt = 0;
    static PlayerService inst;
    static String pTitle = "RetroPlayers";
    static boolean pPlaying = false;
    static long pPos = 0, pDur = 0;
    static int pTheme = 0, wTheme = -1;
    private static final String CH = "player";
    private MediaSession session;
    private PowerManager.WakeLock wl;
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) send("pause");
        }
    };

    static void setCb(Cb c) {
        cb = c;
        if (c != null && pending != null) {
            String p = pending;
            pending = null;
            if (SystemClock.elapsedRealtime() - pendingAt < 60000) c.onCmd(p);
        }
    }

    static void push(String t, boolean playing, long pos, long dur) {
        if (t != null && t.length() > 2 && t.charAt(0) == '\u0001') {
            int e = t.indexOf('\u0001', 1);
            if (e > 0) {
                try { pTheme = Integer.parseInt(t.substring(1, e)); } catch (Exception x) { }
                t = t.substring(e + 1);
            }
        }
        boolean full = !t.equals(pTitle) || playing != pPlaying || dur != pDur;
        pTitle = t; pPlaying = playing; pPos = pos; pDur = dur;
        if (inst != null) {
            inst.refresh(full);
            if (full || pTheme != wTheme) inst.saveWidget(true);
        }
    }

    private void saveWidget(boolean playingNow) {
        try {
            wTheme = pTheme;
            getSharedPreferences(RetroWidget.PREF, 0).edit()
                .putString("t", pTitle).putBoolean("p", playingNow && pPlaying).putInt("th", pTheme).apply();
            RetroWidget.refresh(this);
        } catch (Exception e) { }
    }

    @Override public void onCreate() {
        super.onCreate();
        inst = this;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel(CH, "Воспроизведение", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "RetroPlayers");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { send("play"); }
            @Override public void onPause() { send("pause"); }
            @Override public void onSkipToNext() { send("next"); }
            @Override public void onSkipToPrevious() { send("prev"); }
            @Override public void onStop() { send("stop"); }
            @Override public void onSeekTo(long pos) { send("seek:" + pos); }
            @Override public void onFastForward() { send("seek:+10000"); }
            @Override public void onRewind() { send("seek:-10000"); }
        });
        session.setMediaButtonReceiver(PendingIntent.getBroadcast(this, 0,
            new Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(new ComponentName(this, MediaButtonReceiver.class)),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        session.setActive(true);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "retroplayers:play");
        IntentFilter nf = new IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, nf, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, nf);
        startAsFg();
        refresh(true);
    }

    private void send(String c) {
        if (cb != null) cb.onCmd(c);
        else {
            pending = c; pendingAt = SystemClock.elapsedRealtime();
            if (c.equals("play") || c.equals("toggle") || c.equals("next") || c.equals("prev")) {
                try {
                    startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                } catch (Exception e) { }
            }
        }
    }

    private void onKey(KeyEvent ev) {
        if (ev == null || ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0) return;
        switch (ev.getKeyCode()) {
            case KeyEvent.KEYCODE_MEDIA_PLAY: send("play"); break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: send("pause"); break;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK: send("toggle"); break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: send("next"); break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: send("prev"); break;
            case KeyEvent.KEYCODE_MEDIA_STOP: send("stop"); break;
            default: break;
        }
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        String a = i == null ? null : i.getAction();
        if (Intent.ACTION_MEDIA_BUTTON.equals(a)) onKey((KeyEvent) i.getParcelableExtra(Intent.EXTRA_KEY_EVENT));
        else if ("reshow".equals(a)) refresh(true);
        else if (a != null) send(a);
        return START_NOT_STICKY;
    }

    private PendingIntent act(String a) {
        Intent i = new Intent(this, PlayerService.class).setAction(a);
        return PendingIntent.getService(this, a.hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification build() {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent oi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Action prev = new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_previous), "Назад", act("prev")).build();
        Notification.Action pp = pPlaying
            ? new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Пауза", act("pause")).build()
            : new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_play), "Играть", act("play")).build();
        Notification.Action next = new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_next), "Вперёд", act("next")).build();
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        return nb
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(pTitle).setContentText("from KenziHimura")
            .setContentIntent(oi).setDeleteIntent(act("reshow"))
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(prev).addAction(pp).addAction(next)
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
            .build();
    }

    private void startAsFg() {
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, n);
    }

    void refresh(boolean full) {
        if (full) {
            session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, pTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "from KenziHimura")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, pDur).build());
        }
        session.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND)
            .setState(pPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pPos, pPlaying ? 1f : 0f, SystemClock.elapsedRealtime()).build());
        if (pPlaying) { if (!wl.isHeld()) wl.acquire(6 * 60 * 60 * 1000L); }
        else if (wl.isHeld()) wl.release();
        if (full) getSystemService(NotificationManager.class).notify(1, build());
    }

    @Override public void onDestroy() {
        inst = null;
        NativePlayer.drop();
        try {
            getSharedPreferences(RetroWidget.PREF, 0).edit().putBoolean("p", false).apply();
            RetroWidget.refresh(this);
        } catch (Exception e) { }
        try { unregisterReceiver(noisy); } catch (Exception e) { }
        session.setActive(false);
        session.release();
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
