package com.example.cassetteplayer;

import android.content.*;
import android.os.Build;

public class MediaButtonReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !Intent.ACTION_MEDIA_BUTTON.equals(i.getAction())) return;
        Intent s = new Intent(c, PlayerService.class).setAction(Intent.ACTION_MEDIA_BUTTON);
        if (i.getExtras() != null) s.putExtras(i.getExtras());
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
        } catch (Exception e) { }
    }
}
