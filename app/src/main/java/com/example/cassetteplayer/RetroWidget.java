package com.example.cassetteplayer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.widget.RemoteViews;

public class RetroWidget extends AppWidgetProvider {
    static final String PREF = "rp_widget";

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews rv = build(c);
        for (int id : ids) m.updateAppWidget(id, rv);
    }

    static void refresh(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, RetroWidget.class));
            if (ids == null || ids.length == 0) return;
            RemoteViews rv = build(c);
            for (int id : ids) m.updateAppWidget(id, rv);
        } catch (Exception e) { }
    }

    private static PendingIntent svc(Context c, String action, int code) {
        Intent i = new Intent(c, PlayerService.class).setAction(action);
        int fl = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 26) return PendingIntent.getForegroundService(c, code, i, fl);
        return PendingIntent.getService(c, code, i, fl);
    }

    static RemoteViews build(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREF, 0);
        String title = p.getString("t", "RetroPlayers");
        boolean pl = p.getBoolean("p", false);
        int th = p.getInt("th", 0);
        int[] T = WidgetThemes.get(th);
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.retro_widget);
        rv.setImageViewBitmap(R.id.w_bg, bg(T));
        rv.setImageViewBitmap(R.id.w_icon, icon(T));
        rv.setTextViewText(R.id.w_title, title);
        rv.setTextColor(R.id.w_title, T[WidgetThemes.TX]);
        rv.setTextViewText(R.id.w_sub, "RetroPlayers \u00B7 " + WidgetThemes.name(th));
        rv.setTextColor(R.id.w_sub, T[WidgetThemes.AC]);
        rv.setImageViewBitmap(R.id.w_prev, btn(T, 0, false));
        rv.setImageViewBitmap(R.id.w_play, btn(T, 1, pl));
        rv.setImageViewBitmap(R.id.w_next, btn(T, 2, false));
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent oi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        rv.setOnClickPendingIntent(R.id.w_icon, oi);
        rv.setOnClickPendingIntent(R.id.w_info, oi);
        rv.setOnClickPendingIntent(R.id.w_prev, svc(c, "prev", 11));
        rv.setOnClickPendingIntent(R.id.w_play, svc(c, "toggle", 12));
        rv.setOnClickPendingIntent(R.id.w_next, svc(c, "next", 13));
        return rv;
    }

    private static Bitmap bg(int[] T) {
        int w = 640, h = 160;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF r = new RectF(2, 2, w - 2, h - 2);
        p.setShader(new LinearGradient(0, 0, 0, h, T[WidgetThemes.C1], T[WidgetThemes.C3], Shader.TileMode.CLAMP));
        cv.drawRoundRect(r, 30, 30, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(T[WidgetThemes.C4]);
        cv.drawRoundRect(r, 30, 30, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x44FFFFFF);
        cv.drawRect(34, 10, w - 34, 14, p);
        p.setColor(T[WidgetThemes.AC]);
        cv.drawRect(34, h - 16, w - 34, h - 12, p);
        return b;
    }

    private static Bitmap icon(int[] T) {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF body = new RectF(4, 20, 92, 76);
        p.setColor(T[WidgetThemes.C2]);
        cv.drawRoundRect(body, 8, 8, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        p.setColor(T[WidgetThemes.C4]);
        cv.drawRoundRect(body, 8, 8, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(T[WidgetThemes.TX]);
        cv.drawRect(12, 26, 84, 40, p);
        p.setColor(T[WidgetThemes.AC]);
        cv.drawRect(12, 26, 84, 31, p);
        p.setColor(T[WidgetThemes.DK]);
        cv.drawRoundRect(new RectF(14, 46, 82, 70), 6, 6, p);
        for (int k = 0; k < 2; k++) {
            float cx = k == 0 ? 32 : 64;
            p.setColor(T[WidgetThemes.AC]);
            cv.drawCircle(cx, 58, 9, p);
            p.setColor(T[WidgetThemes.TX]);
            cv.drawCircle(cx, 58, 4, p);
            p.setColor(T[WidgetThemes.DK]);
            cv.drawCircle(cx, 58, 1.6f, p);
        }
        return b;
    }

    private static Bitmap btn(int[] T, int type, boolean playing) {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF r = new RectF(6, 14, 90, 82);
        p.setShader(new LinearGradient(0, 14, 0, 82, T[WidgetThemes.B1], T[WidgetThemes.B2], Shader.TileMode.CLAMP));
        cv.drawRoundRect(r, 14, 14, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        p.setColor(T[WidgetThemes.C4]);
        cv.drawRoundRect(r, 14, 14, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(T[WidgetThemes.TX]);
        Path g = new Path();
        if (type == 0) {
            g.moveTo(48, 28); g.lineTo(48, 68); g.lineTo(26, 48); g.close();
            g.moveTo(70, 28); g.lineTo(70, 68); g.lineTo(48, 48); g.close();
            cv.drawPath(g, p);
        } else if (type == 2) {
            g.moveTo(26, 28); g.lineTo(26, 68); g.lineTo(48, 48); g.close();
            g.moveTo(48, 28); g.lineTo(48, 68); g.lineTo(70, 48); g.close();
            cv.drawPath(g, p);
        } else if (playing) {
            cv.drawRect(30, 28, 41, 68, p);
            cv.drawRect(55, 28, 66, 68, p);
        } else {
            p.setColor(T[WidgetThemes.AC]);
            g.moveTo(34, 26); g.lineTo(34, 70); g.lineTo(68, 48); g.close();
            cv.drawPath(g, p);
        }
        return b;
    }
}
