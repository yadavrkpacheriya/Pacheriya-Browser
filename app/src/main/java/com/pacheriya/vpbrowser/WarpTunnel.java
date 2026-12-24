package com.pacheriya.vpbrowser;

import android.content.Context;
import android.content.SharedPreferences;

import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import com.wireguard.crypto.KeyPair;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Built-in "Secure tunnel" (15 Dec 2026, Rakesh: "I need inbuilt functions, it should work").
 * Cloudflare's free WARP network over WireGuard, inside the browser - no other app.
 * - First use registers a free WARP device (the same sign-up the open-source wgcf tool uses) and keeps it.
 * - Only THIS browser's traffic goes through the tunnel (IncludedApplications), so broker and bank apps
 *   on the phone keep their normal connection.
 * - The internet provider sees only encrypted traffic to Cloudflare, so sites it cuts off open normally.
 */
final class WarpTunnel {
    private static final String API = "https://api.cloudflareclient.com/v0a1922/reg";
    private static final String WARP_PEER = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=";
    // WARP has many entry points. If your ISP blocks one IP or port, another usually
    // works, so we try them in turn until the handshake succeeds.
    private static final String[] WARP_ENDPOINTS = {
        "162.159.192.1:2408", "162.159.192.1:500", "162.159.192.1:1701", "162.159.192.1:4500",
        "162.159.195.1:2408", "162.159.193.10:2408", "188.114.98.224:2408", "188.114.99.224:2408",
        "162.159.192.1:908", "162.159.192.1:987"
    };

    private static GoBackend backend;
    private static final Tunnel TUNNEL = new Tunnel() {
        @Override public String getName() { return "pbwarp"; }
        @Override public void onStateChange(State s) { }
    };

    private WarpTunnel() { }

    static synchronized GoBackend backend(Context c) {
        if (backend == null) backend = new GoBackend(c.getApplicationContext());
        return backend;
    }

    static boolean isUp(Context c) {
        try { return backend(c).getState(TUNNEL) == Tunnel.State.UP; } catch (Throwable e) { return false; }
    }

    /** Turn the tunnel on or off. Runs network and tunnel work - call it off the main thread. Returns a short status. */
    static String set(Context c, SharedPreferences sp, boolean on) throws Exception {
        if (!on) {
            backend(c).setState(TUNNEL, Tunnel.State.DOWN, null);
            return "Secure tunnel off";
        }
        String conf = sp.getString("warp_conf", "");
        if (conf.isEmpty()) {
            conf = register(c);
            sp.edit().putString("warp_conf", conf).apply();
        }
        // Try endpoints in turn: bring the tunnel up on each and check the handshake
        // actually completed. Start with the one that worked last time, if any.
        String best = sp.getString("warp_ep", "");
        java.util.ArrayList<String> order = new java.util.ArrayList<>();
        if (!best.isEmpty()) order.add(best);
        for (String e : WARP_ENDPOINTS) if (!e.equals(best)) order.add(e);

        Exception last = null;
        for (String ep : order) {
            try {
                String tryConf = conf.replaceAll("Endpoint = .*", "Endpoint = " + ep);
                Config cfg = Config.parse(new ByteArrayInputStream(tryConf.getBytes(StandardCharsets.UTF_8)));
                backend(c).setState(TUNNEL, Tunnel.State.UP, cfg);
                if (handshakeOk(c)) {
                    sp.edit().putString("warp_ep", ep).apply();     // remember what worked
                    return "Secure tunnel ON (Cloudflare WARP) - only this browser uses it";
                }
                // no handshake on this endpoint - take it down and try the next
                backend(c).setState(TUNNEL, Tunnel.State.DOWN, null);
            } catch (Exception e) { last = e; }
        }
        throw new Exception(last != null ? "no reachable WARP endpoint: " + last.getMessage()
                                         : "no reachable WARP endpoint (network may block all of them)");
    }

    /** Wait briefly for the WireGuard handshake to complete (proves the endpoint is reachable). */
    private static boolean handshakeOk(Context c) {
        for (int i = 0; i < 10; i++) {   // up to ~5s
            try {
                if (backend(c).getState(TUNNEL) != Tunnel.State.UP) return false;
                com.wireguard.android.backend.Statistics st = backend(c).getStatistics(TUNNEL);
                if (st != null && st.totalRx() > 0) return true;   // bytes received back → handshake worked
            } catch (Throwable e) {}
            try { Thread.sleep(500); } catch (InterruptedException e) { return false; }
        }
        return false;
    }

    /** Forget the saved WARP device so the next switch-on registers a fresh one (used when a tunnel stops working). */
    static void reset(SharedPreferences sp) { sp.edit().remove("warp_conf").apply(); }

    private static String register(Context c) throws Exception {
        KeyPair kp = new KeyPair();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONObject body = new JSONObject();
        body.put("key", kp.getPublicKey().toBase64());
        body.put("install_id", "");
        body.put("fcm_token", "");
        body.put("tos", f.format(new Date()));
        body.put("model", "PC");
        body.put("serial_number", "");
        body.put("type", "Android");
        body.put("locale", "en_US");

        HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
        h.setRequestMethod("POST");
        h.setConnectTimeout(15000);
        h.setReadTimeout(15000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        h.setRequestProperty("User-Agent", "okhttp/3.12.1");
        h.setRequestProperty("CF-Client-Version", "a-6.3-1922");
        try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = h.getResponseCode();
        InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[4096];
        for (int n; in != null && (n = in.read(b)) > 0; ) buf.write(b, 0, n);
        if (in != null) try { in.close(); } catch (Throwable e) {}
        h.disconnect();
        String txt = buf.toString("UTF-8");
        if (code >= 400) throw new Exception("WARP sign-up refused (" + code + ")");

        JSONObject j = new JSONObject(txt);
        JSONObject res = j.has("result") ? j.getJSONObject("result") : j;
        JSONObject config = res.getJSONObject("config");
        JSONObject addr = config.getJSONObject("interface").getJSONObject("addresses");
        String v4 = addr.optString("v4", "172.16.0.2");
        String v6 = addr.optString("v6", "");
        String peer = WARP_PEER;
        try { peer = config.getJSONArray("peers").getJSONObject(0).optString("public_key", WARP_PEER); } catch (Exception ignored) { }

        return "[Interface]\n"
            + "PrivateKey = " + kp.getPrivateKey().toBase64() + "\n"
            + "Address = " + v4 + "/32" + (v6.isEmpty() ? "" : ", " + v6 + "/128") + "\n"
            + "DNS = 1.1.1.1, 1.0.0.1\n"
            + "MTU = 1280\n"
            + "IncludedApplications = " + c.getPackageName() + "\n"
            + "\n[Peer]\n"
            + "PublicKey = " + peer + "\n"
            + "AllowedIPs = 0.0.0.0/0, ::/0\n"
            + "Endpoint = " + WARP_ENDPOINTS[0] + "\n"
            + "PersistentKeepalive = 25\n";
    }
}
