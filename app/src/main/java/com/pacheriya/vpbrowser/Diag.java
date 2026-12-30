package com.pacheriya.vpbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Lightweight diagnostics log: records app events (errors, slow pages, crashes, assistant use) for a copy-paste report. */
final class Diag {
    private Diag() {}

    private static SharedPreferences sp;
    private static final String KEY = "diaglog";
    private static final int MAX = 400;

    static void init(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("vp_diag", Context.MODE_PRIVATE);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StackTraceElement[] st = e.getStackTrace();
                    String where = st != null && st.length > 0 ? st[0].toString() : "";
                    log("CRASH", e.getClass().getSimpleName() + ": " + e.getMessage() + " @ " + where);
                } catch (Throwable ignore) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
        bump("launches");
    }

    static synchronized void log(String type, String detail) {
        if (sp == null) return;
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            JSONObject o = new JSONObject();
            o.put("t", new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date()));
            o.put("k", type);
            o.put("d", detail == null ? "" : (detail.length() > 240 ? detail.substring(0, 240) : detail));
            arr.put(o);
            while (arr.length() > MAX) arr.remove(0);
            sp.edit().putString(KEY, arr.toString()).apply();
        } catch (Throwable e) { /* ignore */ }
    }

    static synchronized void bump(String counter) {
        if (sp == null) return;
        sp.edit().putInt("c_" + counter, sp.getInt("c_" + counter, 0) + 1).apply();
    }

    // Remember the distinct hosts the blocker killed on the CURRENT page, so a blank-page
    // report shows exactly what was blocked (e.g. a site's own translation API).
    private static String blkPage = "";
    private static final java.util.LinkedHashSet<String> blkHosts = new java.util.LinkedHashSet<>();
    static synchronized void blockedOn(String pageUrl, String resUrl) {
        try {
            String p = pageUrl == null ? "" : pageUrl;
            if (!p.equals(blkPage)) { blkPage = p; blkHosts.clear(); }
            String h = android.net.Uri.parse(resUrl).getHost();
            if (h != null && blkHosts.size() < 40) blkHosts.add(h);
        } catch (Throwable e) {}
    }
    static synchronized String blockedListForReport() {
        if (blkHosts.isEmpty()) return "";
        StringBuilder s = new StringBuilder("\n-- Blocked on current page --\n");
        for (String h : blkHosts) s.append("  ").append(h).append("\n");
        return s.toString();
    }

    static synchronized void clear() {
        if (sp == null) return;
        SharedPreferences.Editor e = sp.edit();
        e.putString(KEY, "[]");
        for (String k : sp.getAll().keySet()) if (k.startsWith("c_") || k.startsWith("scan_") || k.startsWith("issue_")) e.remove(k);
        e.apply();
    }

    private static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    /** Accumulate a page's scan result into TODAY's per-site bucket. Auto-rolls by date;
        keeps only the last 2 days so it never grows unbounded. */
    static synchronized void scan(Context c, String host, int hidden, int slipped) {
        if (sp == null) { init(c); if (sp == null) return; }
        try {
            String day = today();
            String key = "scan_" + day;
            JSONObject root = new JSONObject(sp.getString(key, "{}"));
            JSONObject site = root.optJSONObject(host);
            if (site == null) site = new JSONObject();
            site.put("blocked", site.optInt("blocked", 0) + hidden);
            site.put("slipped", site.optInt("slipped", 0) + slipped);
            site.put("visits", site.optInt("visits", 0) + 1);
            root.put(host, site);
            SharedPreferences.Editor e = sp.edit();
            e.putString(key, root.toString());
            // prune scan buckets older than yesterday
            String yday = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(System.currentTimeMillis() - 86400000L));
            for (String k : sp.getAll().keySet()) {
                if (k.startsWith("scan_") && !k.equals("scan_" + day) && !k.equals("scan_" + yday)) e.remove(k);
            }
            e.apply();
        } catch (Throwable e) { /* ignore */ }
    }

    /** Record a non-ad problem (slow load, black-space/layout, player slow, subtitles
        failed, tunnel issue, page not loading) into today's issue log. */
    static synchronized void issue(Context c, String kind, String host, String detail) {
        if (sp == null) { init(c); if (sp == null) return; }
        try {
            String key = "issue_" + today();
            JSONArray arr = new JSONArray(sp.getString(key, "[]"));
            // de-dupe: same kind+host already logged today → skip (avoid spam)
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.getJSONObject(i);
                if (kind.equals(e.optString("k")) && host.equals(e.optString("h"))) return;
            }
            JSONObject o = new JSONObject();
            o.put("k", kind); o.put("h", host == null ? "" : host);
            o.put("d", detail == null ? "" : (detail.length() > 160 ? detail.substring(0, 160) : detail));
            o.put("t", new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
            arr.put(o);
            while (arr.length() > 200) arr.remove(0);
            SharedPreferences.Editor ed = sp.edit();
            ed.putString(key, arr.toString());
            String yday = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(System.currentTimeMillis() - 86400000L));
            for (String k : sp.getAll().keySet()) {
                if (k.startsWith("issue_") && !k.equals(key) && !k.equals("issue_" + yday)) ed.remove(k);
            }
            ed.apply();
        } catch (Throwable e) { /* ignore */ }
    }

    /** Today's logged non-ad issues, grouped. */
    static synchronized String issueSummary() {
        if (sp == null) return "";
        try {
            JSONArray arr = new JSONArray(sp.getString("issue_" + today(), "[]"));
            if (arr.length() == 0) return "";
            StringBuilder sb = new StringBuilder("-- Today's issues --\n");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                sb.append("  [").append(o.optString("k")).append("] ").append(o.optString("h"));
                String d = o.optString("d"); if (!d.isEmpty()) sb.append(" — ").append(d);
                sb.append(" (").append(o.optString("t")).append(")\n");
            }
            return sb.append("\n").toString();
        } catch (Throwable e) { return ""; }
    }

    /** Today's auto-scan summary: per-site ads blocked / ads that slipped through. */
    static synchronized String scanSummary() {
        if (sp == null) return "";
        try {
            JSONObject root = new JSONObject(sp.getString("scan_" + today(), "{}"));
            if (root.length() == 0) return "";
            StringBuilder sb = new StringBuilder();
            sb.append("-- Today's auto-scan (").append(today()).append(") --\n");
            int tb = 0, ts = 0;
            java.util.Iterator<String> it = root.keys();
            java.util.List<String> lines = new java.util.ArrayList<>();
            while (it.hasNext()) {
                String h = it.next(); JSONObject s = root.getJSONObject(h);
                int b = s.optInt("blocked", 0), sl = s.optInt("slipped", 0), v = s.optInt("visits", 0);
                tb += b; ts += sl;
                lines.add(h + " — " + b + " ads blocked, " + sl + " slipped through, " + v + " visit(s)");
            }
            java.util.Collections.sort(lines);
            sb.append("Totals: ").append(tb).append(" blocked, ").append(ts).append(" slipped through across ").append(root.length()).append(" site(s)\n");
            for (String ln : lines) sb.append("  ").append(ln).append("\n");
            if (ts > 0) sb.append("NOTE: 'slipped through' = ads still showing — send this report so they can be fixed.\n");
            return sb.append("\n").toString();
        } catch (Throwable e) { return ""; }
    }

    /** Full plain-text report for copy-paste. */
    static synchronized String report() {
        if (sp == null) return "No diagnostics yet.";
        StringBuilder sb = new StringBuilder();
        sb.append("=== Pacheriya Browser diagnostics ===\n");
        sb.append("Time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date())).append("\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
          .append(" (Android ").append(Build.VERSION.RELEASE).append(")\n");
        sb.append("App build: ").append(BuildBuild.CODE).append("\n\n");

        sb.append(scanSummary());
        sb.append(issueSummary());

        sb.append("-- Counters --\n");
        int launches = 0, crashes = 0, pageErr = 0, slow = 0, ask = 0;
        for (String k : sp.getAll().keySet()) {
            if (!k.startsWith("c_")) continue;
            int v = sp.getInt(k, 0);
            String name = k.substring(2);
            sb.append(name).append(": ").append(v).append("\n");
        }
        sb.append("\n-- Recent events (newest last) --\n");
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            int start = Math.max(0, arr.length() - 120);
            for (int i = start; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                sb.append(o.optString("t")).append("  ").append(o.optString("k")).append("  ").append(o.optString("d")).append("\n");
            }
            if (arr.length() == 0) sb.append("(no events logged)\n");
        } catch (Throwable e) { sb.append("(log unreadable)\n"); }
        sb.append("=== end ===\n");
        return sb.toString();
    }
}
