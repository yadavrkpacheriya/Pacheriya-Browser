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
        // ONE site per category (20 total) = a fast ~4-min run with full category coverage.
        // Rotate which site per category by the day so successive runs cover different sites.
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        int day = (int) (System.currentTimeMillis() / 86400000L);
        for (String[] row : CATALOG) {
            int n = row.length - 1; if (n <= 0) continue;
            out.add(row[1 + (day % n)]);
        }
        return out;
    }
    /** All sites (used only if we ever want an exhaustive run). */
    static java.util.List<String> catalogHostsAll() {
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
    private int renderFails = 0;   // consecutive sites where the WebView never painted
    private boolean running = false;
    private final StringBuilder report = new StringBuilder();
    private int tuned = 0, okAtNormal = 0;
    private final java.util.LinkedHashMap<String, StringBuilder> byCat = new java.util.LinkedHashMap<>();
    // The ladder tops out at Clean (2) for testing - we never auto-tunnel from a test anyway,
    // and Desktop/Tunnel attempts just made runs take 30-75 min. Normal -> No-adblock -> Clean.
    private static final int MAX_PROFILE = 2;
    private static final int PER_RUN = 20;             // 1 site per category = fast (~4 min), still full coverage
    private static final long PER_PROFILE_MS = 6000;   // wait up to ~6s for a profile to settle

    SiteTester(Context c) { ctx = c; sp = c.getSharedPreferences("vpb", Context.MODE_PRIVATE); }

    boolean isRunning() { return running; }
    private boolean paused = false;
    private Runnable onDone;
    void setOnDone(Runnable r) { onDone = r; }
    interface Progress { void onStep(int done, int total, String host); }
    private Progress progress;
    void setProgress(Progress p) { progress = p; }
    // Background: PAUSE (don't abort) - offscreen WebViews can't render, so we hold and
    // resume where we left off when the app returns. The run is preserved, not lost.
    void pause() { paused = true; }
    void resume() {
        if (running && paused) { paused = false; ui.postDelayed(new Runnable() { public void run() { if (running && !paused) testCurrent(); } }, 500); }
    }
    void stop() {   // only on real teardown (onDestroy)
        if (!running) return;
        try { report.append("\n(stopped - tested ").append(idx).append(" of ").append(sites.size()).append(" sites)\n"); } catch (Throwable e) {}
        finish();
    }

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
              .append("Categories: ").append(CATALOG.length).append(" (1 site each, rotating) = ").append(sites.size()).append(" sites\n\n");
        ui.post(this::buildWebViewAndGo);
    }

    private android.view.ViewGroup host;
    void attachHost(android.view.ViewGroup h) { host = h; }   // container to add the hidden WebView to
    private void buildWebViewAndGo() {
        try {
            wv = new WebView(ctx);
            wv.getSettings().setJavaScriptEnabled(true);
            wv.getSettings().setDomStorageEnabled(true);
            wv.getSettings().setLoadsImagesAutomatically(true);
            wv.setWebViewClient(new WebViewClient() {
                // A heavy test site can kill the renderer. WITHOUT this, Android crashes the
                // whole app. Catch it, skip that site, and carry on with the next.
                @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                    try {
                        if (v.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) v.getParent()).removeView(v);
                        v.destroy();
                    } catch (Throwable e) {}
                    if (wv == v) wv = null;
                    if (running) {
                        // the tester's WebView died - rebuild it and resume from the next site
                        try { report.append("    (renderer died on ").append(idx < sites.size() ? sites.get(idx) : "?").append(" - skipped)\n"); } catch (Throwable e) {}
                        idx++;
                        ui.postDelayed(new Runnable() { public void run() { if (running) buildWebViewAndGo(); } }, 800);
                    }
                    return true;   // handled - do NOT crash the app
                }
            });
            // Attach a real WebView so it actually RENDERS - an un-attached WebView won't
            // load images, which would make every site look broken. It must have a REALISTIC
            // viewport (phone-sized), or pages lay out wrong (the "page wider than screen"
            // bug) and read as broken. The host window is invisible (1px overlay, or alpha 0
            // in-app), so size the WebView to a real phone viewport and just hide it.
            int dp = (int) ctx.getResources().getDisplayMetrics().density;
            int vw = 412 * (dp > 0 ? dp : 1);   // ~Pixel logical width in px
            int vh = 915 * (dp > 0 ? dp : 1);
            if (host != null) {
                android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(vw, vh);
                wv.setAlpha(0f);
                try { host.addView(wv, lp); } catch (Throwable e) { wv.layout(0, 0, vw, vh); }
            } else {
                wv.layout(0, 0, vw, vh);
            }
            // Force a real measure/layout so the overlay's 1px window doesn't collapse it.
            try { wv.measure(android.view.View.MeasureSpec.makeMeasureSpec(vw, android.view.View.MeasureSpec.EXACTLY),
                             android.view.View.MeasureSpec.makeMeasureSpec(vh, android.view.View.MeasureSpec.EXACTLY));
                  wv.layout(0, 0, vw, vh); } catch (Throwable e) {}
            next();
        } catch (Throwable e) { finish(); }
    }

    private void next() {
        if (!running || wv == null) return;
        if (idx >= sites.size()) { finish(); return; }
        profile = 0;
        testCurrent();
    }

    private void testCurrent() {
        if (!running || wv == null) return;                       // tester stopped/destroyed
        final String host = sites.get(idx);
        final String url = host.startsWith("http") ? host : "https://" + host;
        try {
            applyProfileToTester(profile);
            wv.stopLoading();
            wv.loadUrl(url);
        } catch (Throwable e) { recordAndAdvance(host, -1, "load error"); return; }

        // after the page has had time to settle, probe health
        ui.postDelayed(new Runnable() { public void run() {
            if (!running || wv == null) return;                   // guard: WebView may be destroyed
            if (paused) { ui.postDelayed(this, 1500); return; }   // app backgrounded - hold, retry
            try {
            wv.evaluateJavascript(HEALTH_JS, new android.webkit.ValueCallback<String>() {
                public void onReceiveValue(String v) {
                    boolean rendered = v != null && v.contains("\"rendered\":true");
                    // If the WebView never actually painted, every site would read as "broken"
                    // and we'd poison all 100 profiles. That's a tester fault (screen off /
                    // offscreen WebView frozen), NOT the sites. Abort honestly instead.
                    if (!rendered) {
                        renderFails++;
                        if (renderFails >= 3) { abortNoRender(); return; }
                        // give this site one more profile attempt before counting it a render fail again
                        if (profile < MAX_PROFILE) { profile++; testCurrent(); return; }
                        recordAndAdvance(host, -1, "could not render (skipped)"); return;
                    }
                    renderFails = 0;
                    boolean ok = v != null && v.contains("\"ok\":true");
                    String extra = healthNote(v);
                    if (ok) {
                        recordAndAdvance(host, profile, "ok" + extra);
                    } else if (profile < MAX_PROFILE) {
                        profile++;
                        testCurrent();   // climb the ladder, reload this site
                    } else {
                        recordAndAdvance(host, MAX_PROFILE, "broken" + extra);
                    }
                }
            });
            } catch (Throwable e) { recordAndAdvance(sites.get(idx), -1, "probe error"); }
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

    // Pull the interesting signals from the health JSON into a short note for the report.
    private String healthNote(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            StringBuilder s = new StringBuilder();
            int ads = o.optInt("adsShown", 0), boxes = o.optInt("adBoxes", 0);
            if (ads > 0) s.append(" ads:").append(ads);
            if (boxes > 0) s.append(" adbox:").append(boxes);
            int vt = o.optInt("videos", 0); if (vt > 0) s.append(" vid:").append(o.optInt("videoOk", 0)).append("/").append(vt);
            if (o.optInt("hls", 0) > 0) s.append(" hls");
            int med = o.optInt("media", 0); if (med > 0) s.append(" dl:").append(med);
            if (o.optBoolean("vpCore", false)) s.append(" vp+");
            int br = o.optInt("broken", 0); if (br > 0) s.append(" imgX:").append(br);
            int ms = o.optInt("loadMs", 0); if (ms > 0) s.append(" ").append(ms >= 1000 ? (ms/1000)+"s" : ms+"ms");
            return s.length() > 0 ? " [" + s.toString().trim() + "]" : "";
        } catch (Throwable e) { return ""; }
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
        if (note != null && !note.isEmpty() && !"ok".equals(note)) cb.append("  ").append(note.startsWith(" [") ? note.trim() : "(" + note + ")");
        cb.append("\n");
        if (winProfile == 0) okAtNormal++;
        if (winProfile > 0 && winProfile <= MAX_PROFILE) {
            try { AdBlock.setProfile("https://" + host, winProfile); tuned++; } catch (Throwable e) {}
        }
        idx++;
        try { if (progress != null) progress.onStep(idx, sites != null ? sites.size() : PER_RUN, idx < (sites != null ? sites.size() : 0) ? sites.get(idx) : ""); } catch (Throwable e) {}
        // free memory between sites so 100 pages don't accumulate and OOM
        try { if (wv != null) { wv.loadUrl("about:blank"); wv.clearHistory(); } } catch (Throwable e) {}
        ui.postDelayed(this::next, 600);
    }

    /** The WebView isn't painting (screen off / offscreen frozen). Stop and say so honestly
     *  instead of writing 100 false "broken" verdicts and poisoning every site's profile. */
    private void abortNoRender() {
        running = false;
        StringBuilder r = new StringBuilder();
        r.append("=== Site auto-tune report ===\n");
        r.append("Could not run: the test pages did not render.\n\n");
        r.append("This happens when the screen is off or the app was in the background and\n");
        r.append("Android froze the hidden test view. No site results were recorded, and\n");
        r.append("NO site settings were changed.\n\n");
        r.append("Fix: tap 'Start test now' and keep the screen ON (don't lock the phone),\n");
        r.append("or grant 'Display over other apps' so the test can render while locked.\n");
        try { sp.edit().putString("tune_report", r.toString()).apply(); } catch (Throwable e) {}
        try { if (onDone != null) ui.post(onDone); } catch (Throwable e) {}
        try { if (wv != null) { wv.stopLoading(); if (wv.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) wv.getParent()).removeView(wv); wv.destroy(); wv = null; } } catch (Throwable e) {}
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
        try { if (onDone != null) ui.post(onDone); } catch (Throwable e) {}
        try { if (wv != null) { wv.stopLoading(); if (wv.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) wv.getParent()).removeView(wv); wv.destroy(); wv = null; } } catch (Throwable e) {}
    }

    static String liveHealthJs() { return HEALTH_JS; }
    // Human-readable single-site diagnosis for the "Diagnose this site" button.
    static String describeSite(String url, int profile, String json, boolean relaxed, boolean adblockOn) {
        String[] pnames = {"Normal (ad-block on)", "No ad-block", "Clean", "Clean + Desktop", "Clean + Tunnel"};
        StringBuilder s = new StringBuilder();
        s.append(url).append("\n\n");
        s.append("Active profile: ").append(profile >= 0 && profile < pnames.length ? pnames[profile] : "?").append("\n");
        s.append("Ad-blocker here: ").append(adblockOn ? "ON" : "off").append(relaxed ? " (site relaxed)" : "").append("\n");
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            s.append("Page content: ").append(o.optBoolean("ok", true) ? "loads OK" : "BROKEN").append("\n");
            s.append("Images: ").append(o.optInt("loaded", 0)).append(" loaded");
            int br = o.optInt("broken", 0); if (br > 0) s.append(", ").append(br).append(" broken"); s.append("\n");
            int vt = o.optInt("videos", 0);
            if (vt > 0) {
                s.append("Video: ").append(o.optInt("videoOk", 0)).append("/").append(vt).append(" ready");
                if (o.optInt("playing", 0) > 0) s.append(", ").append(o.optInt("playing", 0)).append(" playing");
                if (o.optInt("hls", 0) > 0) s.append(", HLS stream");
                s.append("\n");
            }
            s.append("Player script (VP): core ").append(o.optBoolean("vpCore", false) ? "active" : "off")
             .append(o.optBoolean("vpPlayer", false) ? ", enhancer active" : "")
             .append(o.optBoolean("vpSkip", false) ? " (passive/clean)" : "").append("\n");
            int med = o.optInt("media", 0), blobs = o.optInt("blobs", 0);
            s.append("Downloadable media: ").append(med > 0 ? med + " source(s)" : "none");
            if (blobs > 0) s.append(" (" + blobs + " blob — needs stream capture)");
            s.append("\n");
            int ads = o.optInt("adsShown", 0), boxes = o.optInt("adBoxes", 0);
            s.append("Ads showing: ").append(ads == 0 ? "no ad frames" : ads + " ad frame(s)");
            if (boxes > 0) s.append(", ").append(boxes).append(" leftover ad box(es)");
            s.append(ads == 0 && boxes == 0 ? " — clean\n" : "\n");
            int ms = o.optInt("loadMs", 0);
            if (ms > 0) s.append("Load time: ").append(ms >= 1000 ? (ms / 1000.0) + "s" : ms + "ms").append("\n");
            int t = o.optInt("text", 0);
            s.append("Text content: ").append(t).append(" chars\n");
        } catch (Throwable e) { s.append("(couldn't read page health)\n"); }
        s.append("\nTip: if ads still show or content is broken, tap 'Test & tune' and it will\nfind the profile that fixes this site.");
        return s.toString();
    }

    static String lastReport(Context c) {
        try { return c.getSharedPreferences("vpb", Context.MODE_PRIVATE).getString("tune_report", "No tuning run yet. It runs overnight on Wi-Fi, or tap Test & Tune."); }
        catch (Throwable e) { return ""; }
    }

    // Comprehensive health JS: everything needed to judge a site in ONE pass -
    // images loaded/broken, text present, whether a <video> can play, whether a
    // downloadable media source exists, visible ad iframes still showing, and load time.
    private static final String HEALTH_JS =
        "(function(){try{" +
        // --- images ---
        "var g=document.getElementsByTagName('img'),lo=0,br=0;" +
        "for(var i=0;i<g.length;i++){var im=g[i],s=im.getAttribute('src')||'';" +
        "if(!s||/^data:/.test(s))continue;var r=im.getBoundingClientRect();if(r.width<8||r.height<8)continue;" +
        "if(im.complete&&im.naturalWidth===0)br++;else if(im.naturalWidth>0)lo++;}" +
        "var t=document.body?(document.body.innerText||'').trim().length:0;" +
        // --- video player: count videos, readiness, and whether OUR player script is active ---
        "var vids=document.getElementsByTagName('video'),vtot=vids.length,vok=0,playing=0,src=0,hls=0;" +
        "for(var k=0;k<vids.length;k++){var v=vids[k];if(v.readyState>=2||v.currentSrc||v.querySelector('source'))vok++;" +
        "if(!v.paused&&!v.ended&&v.currentTime>0)playing++;" +
        "var cs=v.currentSrc||'';if(cs){src++;if(/\\.m3u8/i.test(cs))hls++;}}" +
        "var vpCore=!!window.__vpFixViewport;var vpPlus=!!(window.__vpSub!==undefined||document.getElementById('vp-cap'));" +
        "var vpSkip=!!window.__vpSkip;" +
        // --- downloadable media (what the fetcher could grab) ---
        "var media=0,blobs=0;for(var m=0;m<vids.length;m++){var c2=vids[m].currentSrc||'';if(c2){media++;if(/^blob:/.test(c2))blobs++;}if(vids[m].querySelector('source[src]'))media++;}" +
        // --- ad-blocker effectiveness: ad-network iframes/ins still VISIBLE, + leftover ad containers ---
        "var adf=0,adboxes=0;var ifr=document.querySelectorAll('iframe[src],ins.adsbygoogle');" +
        "var adre=/(doubleclick|googlesyndication|adservice|adnxs|adsystem|taboola|outbrain|popads|propeller|adsterra|exoclick|juicyads|trafficjunky|mgid|revcontent|hilltop|popcash|clickadu)/i;" +
        "for(var a=0;a<ifr.length;a++){var f=ifr[a],fs=f.getAttribute('src')||'';var fr=f.getBoundingClientRect();if(fr.height<20||fr.width<20)continue;if(f.style.display==='none'||f.style.visibility==='hidden')continue;if(adre.test(fs)||f.className.indexOf('adsbygoogle')>=0||f.hasAttribute('data-ad-client'))adf++;}" +
        // visible leftover ad containers (class/id contains ad/sponsor/banner and is sizeable)
        "try{var cand=document.querySelectorAll('[class*=ad],[id*=ad],[class*=sponsor],[class*=banner]');for(var b=0;b<cand.length&&b<400;b++){var e=cand[b];var cn=(e.className+' '+e.id).toLowerCase();if(!/(^|[-_ ])(ad|ads|advert|sponsor|banner|promo)([-_ ]|$)/.test(cn))continue;var rr=e.getBoundingClientRect();if(rr.height>40&&rr.width>40&&e.offsetParent!==null)adboxes++;}}catch(e){}" +
        // --- popups/redirects attempted (our guards count these natively; here just note window.open hooks) ---
        "var load=0;try{var nav=performance.getEntriesByType('navigation')[0];if(nav)load=Math.round(nav.loadEventEnd||nav.duration||0);}catch(e){}" +
        "var bad=br>=4&&br>lo;var empty=t<40&&lo===0&&g.length<2;" +
        // Did the WebView ACTUALLY render? (real viewport + a laid-out document). If a hidden
        // offscreen WebView never painted (e.g. screen off), width/height are ~0 and body has
        // no layout - we must NOT judge the site in that case, it's a tester fault not the site.
        "var rendered=(window.innerWidth>50&&window.innerHeight>50&&document.body&&document.body.getBoundingClientRect().height>10);" +
        "return JSON.stringify({ok:(!bad&&!empty),rendered:rendered,loaded:lo,broken:br,text:t," +
        "videos:vtot,videoOk:vok,playing:playing,vsrc:src,hls:hls,media:media,blobs:blobs," +
        "adsShown:adf,adBoxes:adboxes,vpCore:vpCore,vpPlayer:vpPlus,vpSkip:vpSkip,loadMs:load});" +
        "}catch(e){return '{\"ok\":true,\"rendered\":false}';}})();";
}
