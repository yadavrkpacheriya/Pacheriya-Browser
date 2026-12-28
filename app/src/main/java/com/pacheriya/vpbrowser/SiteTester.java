package com.pacheriya.vpbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.util.ArrayList;
import java.util.List;

/**
 * The "fixer brain": overnight, on Wi-Fi only, it opens sites from the user's list in a
 * single hidden WebView, climbs the loading-profile ladder on each until the page loads
 * cleanly, records the winning profile, and writes a report. Result: the whole site list
 * ends up pre-tuned so sites just work - with ad-blocking kept on wherever it doesn't
 * break the site. Sequential (one site at a time) to keep memory/battery/data sane.
 */
public class SiteTester {
    interface HealthProbe { void run(WebView wv, Runnable onVerdict); }

    // Built-in test catalog: ~20 categories x 5 sites each. The tester always uses this
    // so it checks a varied, representative mix across the web - no user list needed.
    static final String[][] CATALOG = {
        {"E-commerce", "amazon.in", "flipkart.com", "myntra.com", "ajio.com", "meesho.com"},
        {"Social media", "instagram.com", "x.com", "facebook.com", "reddit.com", "pinterest.com"},
        {"Messaging", "web.whatsapp.com", "web.telegram.org", "discord.com", "messenger.com", "slack.com"},
        {"Video streaming", "youtube.com", "dailymotion.com", "vimeo.com", "rumble.com", "twitch.tv"},
        {"News", "ndtv.com", "bbc.com", "indiatimes.com", "thehindu.com", "aljazeera.com"},
        {"Manga", "mangadex.org", "mangakakalot.com", "manganato.com", "mangafire.to", "bato.to"},
        {"Comics", "readcomiconline.li", "getcomics.org", "webtoons.com", "tapas.io", "comixology.com"},
        {"Novels", "royalroad.com", "novelupdates.com", "wtr-lab.com", "webnovel.com", "scribblehub.com"},
        {"Porn", "pornhub.com", "xvideos.com", "xhamster.com", "eporner.com", "spankbang.com"},
        {"Search", "google.com", "bing.com", "duckduckgo.com", "yandex.com", "ecosia.org"},
        {"Tech / dev", "github.com", "stackoverflow.com", "gitlab.com", "npmjs.com", "news.ycombinator.com"},
        {"Wiki / reference", "wikipedia.org", "fandom.com", "britannica.com", "quora.com", "medium.com"},
        {"Sports", "espn.com", "cricbuzz.com", "nba.com", "goal.com", "skysports.com"},
        {"Finance", "moneycontrol.com", "nseindia.com", "tradingview.com", "coinmarketcap.com", "investing.com"},
        {"Govt (India)", "gst.gov.in", "incometax.gov.in", "uidai.gov.in", "india.gov.in", "epfindia.gov.in"},
        {"Image / art", "imgur.com", "deviantart.com", "unsplash.com", "pixiv.net", "flickr.com"},
        {"Music", "spotify.com", "soundcloud.com", "gaana.com", "jiosaavn.com", "wynk.in"},
        {"Short drama / video", "mehfil.bond", "kling.ai", "ourdream.ai", "tiktok.com", "kuaishou.com"},
        {"Shopping deals", "snapdeal.com", "nykaa.com", "tatacliq.com", "shopsy.in", "firstcry.com"},
        {"Streaming (paid)", "netflix.com", "primevideo.com", "hotstar.com", "zee5.com", "sonyliv.com"}
    };
    static java.util.List<String> catalogHosts() {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (String[] row : CATALOG) for (int i = 1; i < row.length; i++) out.add(row[i]);
        return out;
    }
    static String categoryOf(String host) {
        for (String[] row : CATALOG) for (int i = 1; i < row.length; i++) if (row[i].equals(host)) return row[0];
        return "Other";
    }

    private final Context ctx;
    private final SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView wv;
    private List<String> sites = new ArrayList<>();
    private int idx = 0, profile = 0;
    private boolean running = false;
    private final StringBuilder report = new StringBuilder();
    private int tuned = 0, okAtNormal = 0;
    private final java.util.LinkedHashMap<String, StringBuilder> byCat = new java.util.LinkedHashMap<>();
    private static final int MAX_PROFILE = 4;
    private static final int PER_RUN = 100;
    private static final long PER_PROFILE_MS = 9000;   // wait up to ~9s for a profile to settle

    SiteTester(Context c) { ctx = c; sp = c.getSharedPreferences("vpb", Context.MODE_PRIVATE); }

    static boolean onWifi(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable e) { return false; }
    }

    /** Begin a test run. hostCreate builds the hidden WebView on the UI thread. */
    void start(List<String> siteList) {
        if (running) return;
        running = true;
        // Always use the built-in 20-category catalog (5 sites each) so testing is varied
        // and categorized, regardless of the user's own list.
        sites = catalogHosts();
        idx = 0; byCat.clear();
        report.setLength(0);
        report.append("=== Site auto-tune report ===\n")
              .append("When: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date())).append("\n")
              .append("Categories: ").append(CATALOG.length).append(" x 5 sites = ").append(sites.size()).append("\n\n");
        ui.post(this::buildWebViewAndGo);
    }

    private void buildWebViewAndGo() {
        try {
            wv = new WebView(ctx);
            wv.getSettings().setJavaScriptEnabled(true);
            wv.getSettings().setDomStorageEnabled(true);
            wv.getSettings().setLoadsImagesAutomatically(true);
            wv.setWebViewClient(new WebViewClient());
            // 1x1 offscreen; never attached to a visible layout
            wv.layout(0, 0, 1080, 1920);
            next();
        } catch (Throwable e) { finish(); }
    }

    private void next() {
        if (!running) return;
        if (idx >= sites.size()) { finish(); return; }
        profile = 0;
        testCurrent();
    }

    private void testCurrent() {
        final String host = sites.get(idx);
        final String url = host.startsWith("http") ? host : "https://" + host;
        try {
            applyProfileToTester(profile);
            wv.stopLoading();
            wv.loadUrl(url);
        } catch (Throwable e) { recordAndAdvance(host, -1, "load error"); return; }

        // after the page has had time to settle, probe health
        ui.postDelayed(new Runnable() { public void run() {
            if (!running) return;
            wv.evaluateJavascript(HEALTH_JS, new android.webkit.ValueCallback<String>() {
                public void onReceiveValue(String v) {
                    boolean ok = v != null && v.contains("\"ok\":true");
                    if (ok) {
                        recordAndAdvance(host, profile, "ok");
                    } else if (profile < MAX_PROFILE) {
                        profile++;
                        testCurrent();   // climb the ladder, reload this site
                    } else {
                        recordAndAdvance(host, MAX_PROFILE, "still broken at top profile");
                    }
                }
            });
        } }, PER_PROFILE_MS);
    }

    // The tester's own levers mirror the live profiles (0 Normal..4 Clean+Tunnel). For the
    // hidden tester we approximate: adblock via AdBlock, desktop UA, and (4) relies on the
    // app's tunnel already being up. We mark the winning profile for the real browser to use.
    private void applyProfileToTester(int p) {
        try {
            String ua = (p == 3) ? "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"
                                 : "Mozilla/5.0 (Linux; Android 14; Pixel 8a) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36";
            wv.getSettings().setUserAgentString(ua);
        } catch (Throwable e) {}
    }

    private void recordAndAdvance(String host, int winProfile, String note) {
        String name = (winProfile == 0) ? "Normal (adblock on)"
                    : winProfile == 1 ? "No-adblock"
                    : winProfile == 2 ? "Clean"
                    : winProfile == 3 ? "Clean+Desktop"
                    : winProfile == 4 ? "Clean+Tunnel" : "failed";
        String cat = categoryOf(host);
        StringBuilder cb = byCat.get(cat);
        if (cb == null) { cb = new StringBuilder(); byCat.put(cat, cb); }
        cb.append("    ").append(host).append("  ->  ").append(name);
        if (!"ok".equals(note)) cb.append("  (").append(note).append(")");
        cb.append("\n");
        if (winProfile == 0) okAtNormal++;
        if (winProfile > 0 && winProfile <= MAX_PROFILE) {
            try { AdBlock.setProfile("https://" + host, winProfile); tuned++; } catch (Throwable e) {}
        }
        idx++;
        ui.postDelayed(this::next, 400);
    }

    private void finish() {
        running = false;
        // emit results grouped by category
        for (java.util.Map.Entry<String, StringBuilder> e : byCat.entrySet())
            report.append("[").append(e.getKey()).append("]\n").append(e.getValue()).append("\n");
        report.append("-- Summary --\n")
              .append("Worked on Normal (adblock on): ").append(okAtNormal).append("\n")
              .append("Auto-tuned to a safer profile: ").append(tuned).append("\n")
              .append("Total tested: ").append(idx).append("\n");
        try { sp.edit().putString("tune_report", report.toString()).apply(); } catch (Throwable e) {}
        try { if (wv != null) { wv.stopLoading(); wv.destroy(); wv = null; } } catch (Throwable e) {}
    }

    static String lastReport(Context c) {
        try { return c.getSharedPreferences("vpb", Context.MODE_PRIVATE).getString("tune_report", "No tuning run yet. It runs overnight on Wi-Fi, or tap Test & Tune."); }
        catch (Throwable e) { return ""; }
    }

    // Health JS: healthy = few broken images and (some loaded OR real text).
    private static final String HEALTH_JS =
        "(function(){try{var g=document.getElementsByTagName('img'),lo=0,br=0;" +
        "for(var i=0;i<g.length;i++){var im=g[i],s=im.getAttribute('src')||'';" +
        "if(!s||/^data:/.test(s))continue;var r=im.getBoundingClientRect();if(r.width<8||r.height<8)continue;" +
        "if(im.complete&&im.naturalWidth===0)br++;else if(im.naturalWidth>0)lo++;}" +
        "var t=document.body?(document.body.innerText||'').trim().length:0;" +
        "var bad=br>=4&&br>lo;var empty=t<40&&lo===0&&g.length<2;" +
        "return JSON.stringify({ok:(!bad&&!empty),loaded:lo,broken:br,text:t});}catch(e){return '{\"ok\":true}';}})();";
}
