package com.pacheriya.vpbrowser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Runs the 100-site diagnosis as a foreground service so it keeps going when the
 * phone is LOCKED or the app is in the background.
 *
 * The honest hard part: Android freezes an off-screen WebView the moment the screen
 * turns off, so a plain hidden WebView returns nothing (the "tested 0 sites" bug).
 * The only way a WebView keeps PAINTING with the screen off is to live in a real
 * window on the display. So this service:
 *   - holds a PARTIAL_WAKE_LOCK  (CPU stays awake, screen may be off)
 *   - adds a 1x1px WindowManager overlay and puts the tester's WebView in it
 *     (a real on-display window => the renderer keeps running while locked)
 *   - shows a progress notification (required for a foreground service)
 *
 * Needs the "Display over other apps" permission (SYSTEM_ALERT_WINDOW). If that is
 * not granted we fall back to the in-app container (works only while the app is open).
 */
public class TesterService extends Service {
    static final String CH = "vp_tester";
    static final int NOTE_ID = 7781;
    static TesterService RUNNING;

    private PowerManager.WakeLock wake;
    private WindowManager wm;
    private FrameLayout overlay;
    private SiteTester tester;

    static boolean canOverlay(Context c) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try { return android.provider.Settings.canDrawOverlays(c); } catch (Throwable e) { return false; }
    }

    /** Start the background test. Returns false if it couldn't (no overlay permission). */
    static boolean begin(Context c) {
        if (!canOverlay(c)) return false;
        Intent i = new Intent(c, TesterService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        return true;
    }
    static void stop(Context c) {
        try { c.stopService(new Intent(c, TesterService.class)); } catch (Throwable e) {}
    }
    static boolean isRunning() { return RUNNING != null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (tester != null) return START_NOT_STICKY;   // already going
        RUNNING = this;
        startForeground(NOTE_ID, note("Starting site diagnosis…"));
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vpb:tester");
            wake.setReferenceCounted(false);
            wake.acquire(60L * 60 * 1000);   // max 60 min safety cap
        } catch (Throwable e) {}

        try {
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            overlay = new FrameLayout(this);
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            // 1x1 px, transparent, not focusable, off in the top-left corner
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    1, 1, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                  | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                  | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSPARENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            wm.addView(overlay, lp);
        } catch (Throwable e) { overlay = null; }

        tester = new SiteTester(this);
        if (overlay != null) tester.attachHost(overlay);
        tester.setProgress(new SiteTester.Progress() {
            public void onStep(int done, int total, String host) {
                update("Testing " + done + "/" + total + "  " + (host == null ? "" : host));
            }
        });
        tester.setOnDone(new Runnable() { public void run() {
            update("Diagnosis complete — open Diagnostics to see the report");
            // keep the notification briefly so the user sees it finished, then stop
            try { Thread.sleep(0); } catch (Throwable e) {}
            stopSelf();
        } });
        tester.start(new java.util.ArrayList<String>());
        return START_NOT_STICKY;
    }

    private Notification note(String text) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "Site diagnosis", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        return b.setContentTitle("Pacheriya Browser")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build();
    }
    private void update(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTE_ID, note(text));
        } catch (Throwable e) {}
    }

    @Override public void onDestroy() {
        RUNNING = null;
        try { if (tester != null) tester.stop(); } catch (Throwable e) {}
        tester = null;
        try { if (overlay != null && wm != null) wm.removeView(overlay); } catch (Throwable e) {}
        overlay = null;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable e) {}
        wake = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
