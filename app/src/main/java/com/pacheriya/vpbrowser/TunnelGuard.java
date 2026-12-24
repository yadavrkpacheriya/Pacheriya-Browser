package com.pacheriya.vpbrowser;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;

/**
 * Tiny service that exists only to catch onTaskRemoved - the callback Android
 * delivers when the user swipes the app away from recents (where an Activity's
 * onDestroy is often skipped). When that happens it brings the WARP tunnel DOWN,
 * so the phone's VPN key icon clears and every other app returns to its normal
 * connection the moment the browser is closed. The saved pref stays ON so the
 * tunnel auto-reconnects on next launch.
 *
 * Started when the tunnel goes up, stopped when it goes down.
 */
public class TunnelGuard extends Service {
    static void start(Context c) { try { c.startService(new Intent(c, TunnelGuard.class)); } catch (Throwable e) {} }
    static void stop(Context c)  { try { c.stopService(new Intent(c, TunnelGuard.class)); } catch (Throwable e) {} }

    @Override public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onTaskRemoved(Intent root) {
        try {
            SharedPreferences sp = getSharedPreferences("vpb", MODE_PRIVATE);
            if (WarpTunnel.isUp(this)) WarpTunnel.set(this, sp, false);  // drop tunnel; pref stays ON
        } catch (Throwable e) { /* ignore */ }
        stopSelf();
        super.onTaskRemoved(root);
    }
}
