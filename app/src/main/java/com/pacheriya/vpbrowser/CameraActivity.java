package com.pacheriya.vpbrowser;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.ui.PlayerView;

/**
 * Native CCTV / NVR / DVR / IP-camera player. Plays RTSP (the near-universal camera
 * protocol) with ExoPlayer, plus HTTP progressive and HLS. WebView's <video> cannot do
 * RTSP at all, which is why camera streams never played before. Retries over TCP (which
 * most NVRs need) and auto-retries on the drops that cameras are prone to.
 */
public class CameraActivity extends Activity {
    private ExoPlayer player;
    private PlayerView view;
    private TextView status;
    private String url;
    private String[] cands;            // candidate stream URLs to try in order
    private int ci = 0;                // current candidate index
    private boolean forceTcp = true;   // TCP first: most NVRs/DVRs refuse UDP across networks
    private boolean triedUdp = false;  // for the current candidate, have we also tried UDP?
    private boolean connected = false; // a stream has played at least once (the URL is good)
    private int reconnects = 0;        // mid-view drop reconnect attempts

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        url = getIntent().getStringExtra("url");
        String list = getIntent().getStringExtra("candidates");
        if (list != null && !list.isEmpty()) cands = list.split("\\n");
        else if (url != null) cands = new String[]{ url };
        if (cands != null && cands.length > 0) url = cands[0];
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new PlayerView(this);
        view.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view.setKeepScreenOn(true);
        root.addView(view);

        status = new TextView(this);
        status.setTextColor(0xFFFFFFFF);
        status.setTextSize(14);
        status.setPadding(40, 40, 40, 40);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.gravity = android.view.Gravity.CENTER;
        root.addView(status, sp);

        setContentView(root);
        if (url == null || url.isEmpty()) { finish(); return; }
        start();
    }

    private void start() {
        try {
            status.setText("Connecting to camera…");
            status.setVisibility(View.VISIBLE);
            if (player != null) { player.release(); player = null; }
            player = new ExoPlayer.Builder(this).build();
            view.setPlayer(player);

            MediaSource src = buildSource(url);
            player.setMediaSource(src);
            player.setPlayWhenReady(true);
            player.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int state) {
                    if (state == Player.STATE_READY) { connected = true; reconnects = 0; status.setVisibility(View.GONE); }
                    else if (state == Player.STATE_BUFFERING) { status.setText("Buffering…"); status.setVisibility(View.VISIBLE); }
                }
                @Override public void onPlayerError(PlaybackException e) {
                    // If this URL already played and the stream dropped mid-view (weak WiFi,
                    // camera hiccup), just reconnect the SAME URL a few times - don't fall
                    // back to other paths or the failure screen.
                    if (connected) {
                        if (reconnects++ < 20) {
                            status.setText("Stream dropped — reconnecting…");
                            status.setVisibility(View.VISIBLE);
                            view.postDelayed(new Runnable() { public void run() { start(); } }, 1500);
                        } else {
                            status.setText("Lost connection to the camera.\n\nTap Back and Play again.");
                            status.setVisibility(View.VISIBLE);
                        }
                        return;
                    }
                    // First connection: try the current URL TCP then UDP; if both fail move
                    // to the next candidate path, so one "Play" opens whatever the
                    // NVR/DVR/camera actually speaks without the user guessing.
                    if (url.startsWith("rtsp") && !triedUdp) {
                        triedUdp = true; forceTcp = false;
                        status.setText("Reconnecting over UDP…");
                        view.postDelayed(new Runnable() { public void run() { start(); } }, 800);
                    } else if (cands != null && ci + 1 < cands.length) {
                        ci++; url = cands[ci]; triedUdp = false; forceTcp = true;
                        status.setText("Trying another stream path… (" + (ci + 1) + "/" + cands.length + ")");
                        view.postDelayed(new Runnable() { public void run() { start(); } }, 600);
                    } else {
                        status.setText("Couldn't play this camera.\n\nCheck the IP, port, user/password,\nand that you're on the same WiFi as the NVR\n(or the port is forwarded for remote access).\n\nXMEye P2P 'cloud' IDs can't be opened here —\nonly a real IP/port works. Tap Back, then\n'Open in VLC' for stubborn cameras.");
                        status.setVisibility(View.VISIBLE);
                    }
                }
            });
            player.prepare();
        } catch (Throwable e) {
            status.setText("Player error: " + e.getMessage());
        }
    }

    private MediaSource buildSource(String u) {
        MediaItem item = MediaItem.fromUri(u);
        String lo = u.toLowerCase();
        if (lo.startsWith("rtsp")) {
            return new RtspMediaSource.Factory()
                .setForceUseRtpTcp(forceTcp)
                .setTimeoutMs(15000)
                .createMediaSource(item);
        }
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0")
            .setConnectTimeoutMs(15000).setReadTimeoutMs(15000)
            .setAllowCrossProtocolRedirects(true);
        if (lo.contains(".m3u8")) return new HlsMediaSource.Factory(http).createMediaSource(item);
        return new ProgressiveMediaSource.Factory(http).createMediaSource(item);
    }

    @Override protected void onStop() { super.onStop(); if (player != null) player.pause(); }
    @Override protected void onDestroy() { super.onDestroy(); if (player != null) { player.release(); player = null; } }
}
