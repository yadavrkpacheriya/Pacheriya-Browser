package com.pacheriya.vpbrowser;

import android.net.Uri;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;

final class AdBlock {
    private static final String[] HOSTS = {
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "pagead2.googlesyndication.com",
        "google-analytics.com", "2mdn.net", "moatads.com", "amazon-adsystem.com", "adnxs.com", "adsrvr.org", "rubiconproject.com",
        "pubmatic.com", "openx.net", "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "scorecardresearch.com", "quantserve.com",
        "exoclick.com", "exosrv.com", "exdynsrv.com", "juicyads.com", "trafficjunky.com", "trafficjunky.net", "popads.net", "popcash.net",
        "propellerads.com", "onclickads.net", "adcash.com", "clickadu.com", "hilltopads.net", "a-ads.com", "adsterra.com", "mgid.com",
        "revcontent.com", "zedo.com", "smaato.net", "inmobi.com", "applovin.com", "unityads.unity3d.com", "mopub.com", "chartboost.com",
        "vungle.com", "adcolony.com", "ironsrc.com", "supersonicads.com", "adform.net", "casalemedia.com", "contextweb.com", "serving-sys.com",
        "advertising.com", "adtechus.com", "yieldmo.com", "sharethrough.com", "teads.tv", "smartadserver.com", "bidswitch.net", "adsafeprotected.com",
        "doubleverify.com", "tapad.com", "bluekai.com", "demdex.net", "krxd.net", "exelator.com", "mathtag.com", "turn.com", "everesttech.net",
        "adroll.com", "perfectaudience.com", "bidr.io", "33across.com", "lijit.com", "sovrn.com", "indexww.com", "conversantmedia.com",
        "tribalfusion.com", "adblade.com", "clicksor.com", "bidvertiser.com", "plugrush.com", "tsyndicate.com", "realsrv.com", "magsrv.com",
        "ad-maven.com", "admaven.com", "adspyglass.com", "ero-advertising.com", "eroadvertising.com", "adxpansion.com",
        "yllix.com", "monetag.com", "pushame.com", "richpush.co", "rtbsystem.com", "mc.yandex.ru", "adriver.ru", "hotjar.com", "mouseflow.com",
        "fullstory.com", "crazyegg.com", "luckyorange.com", "adtrue.com", "ad-score.com", "adskeeper.com", "adnium.com", "ads.yahoo.com",
        "ads.twitter.com", "analytics.twitter.com", "ads.linkedin.com", "adsymptotic.com", "adthrive.com", "tremorhub.com",
        "spotxchange.com", "springserve.com", "stickyadstv.com", "videohub.tv", "innovid.com", "flashtalking.com", "jwpltx.com", "imrworldwide.com",
        "outbrainimg.com", "tynt.com", "disqusads.com", "ads.pubmatic.com", "advertserve.com", "buysellads.com", "carbonads.net", "adbrite.com",
        "clickaine.com", "clk-sec.com", "pushnami.com", "notix.io", "evadav.com", "pushprofit.net",
        "highperformanceformat.com", "profitableratecpm.com", "effectiveratecpm.com", "pemsrv.com", "clickadilla.com",
        "poptm.com", "popunder.net", "adprovider.net", "adsco.re", "juicyadv.com", "exoclick.net", "syndication.exosrv.com",
        "ads-twitter.com", "bidgear.com", "adnetworkperformance.com", "galaksion.com", "adtng.com",
        "bestadbid.com", "cpmrevenuegate.com", "hotbartab.com", "vidstreamads.com", "pubpushup.com"
    };
    private static final String[] PATHS = {
        "/pagead/", "/api/stats/ads", "/ptracking?", "/ads/", "/adx/", "/adserv", "/advert",
        "/popunder", "/pop-under", "/popads", "/prebid", "/gampad", "/doubleclick",
        "/adtracker", "/affiliate", "/clickunder",
        "=popunder", "adsbygoogle", "/vast?", "/vmap?", "/preroll", "/midroll" };
    // A host containing any of these is almost always an ad/tracker network, whatever its exact domain.
    private static final String[] HOST_KEYWORDS = {
        "doubleclick", "googlesyndication", "googleadservices", "adservice", "adserver", "adsystem",
        "popads", "popunder", "popcash", "poptm", "propellerads", "exoclick", "exosrv", "juicyads",
        "trafficjunky", "trafficfactory", "adsterra", "hilltopads", "clickadu", "clickadilla", "mgid",
        "outbrain", "taboola", "revcontent", "adnxs", "rubiconproject", "pubmatic", "openx", "criteo",
        "smartadserver", "yieldmo", "adform", "casalemedia", "bidswitch", "moatads", "scorecardresearch",
        "quantserve", "adroll", "zedo", "bidvertiser", "a-ads", "coinzilla",
        "pushnami", "pushwoosh", "onesignal", "notix", "evadav", "galaksion", "adtng", "admaven",
        "vidstreamads", "cpmrevenuegate", "bestadbid", "adprovider" };
    private static final HashSet<String> SET = new HashSet<>(Arrays.asList(HOSTS));

    /** Throwaway popunder/redirect domains: cheap TLDs commonly used for one-off ad hops. Not a block of the TLD for
     *  normal navigation — only used by the pop-up / cross-site-redirect guards as an extra signal. */
    private static final String[] SKETCHY_TLD = { ".cfd", ".sbs", ".click", ".top", ".lol", ".cyou", ".rest", ".quest", ".bond", ".icu", ".monster", ".makeup", ".skin", ".hair", ".boats", ".autos", ".mom", ".beauty", ".fun", ".buzz" };
    static boolean sketchyHost(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            for (String t : SKETCHY_TLD) if (h.endsWith(t)) return true;
        } catch (Exception e) { /* ignore */ }
        return false;
    }

    /* Ad-server lists that are downloaded once a week and kept on the phone (Peter Lowe's list and AdAway's list: about
       10,000 known ad, pop-up and tracking servers, chosen because they rarely block a real site). The built-in list above
       still works offline and before the first download. */
    private static final String[] LISTS = {
        "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext",
        "https://adaway.org/hosts.txt" };
    private static volatile java.util.Set<String> extra = java.util.Collections.emptySet();
    private static boolean loading;

    /** Load the saved lists, and download fresh ones when they are over a week old. Safe to call often. */
    static synchronized void init(final android.content.Context c) {
        if (loading) return;
        loading = true;
        new Thread(new Runnable() { public void run() {
            java.io.File f = new java.io.File(c.getFilesDir(), "adhosts.txt");
            try { if (f.exists()) extra = read(new java.io.FileInputStream(f)); } catch (Throwable e) { /* keep built-in list */ }
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000 && extra.size() > 1000) return;
            StringBuilder all = new StringBuilder();
            for (String u : LISTS) {
                try {
                    java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                    h.setConnectTimeout(10000); h.setReadTimeout(20000);
                    h.setRequestProperty("User-Agent", "PacheriyaBrowser");
                    if (h.getResponseCode() != 200) continue;
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(h.getInputStream(), "UTF-8"));
                    String line; int n = 0;
                    while ((line = br.readLine()) != null && n < 200000) { all.append(line).append('\n'); n++; }
                    br.close();
                } catch (Throwable e) { /* offline: try again next time */ }
            }
            try {
                java.util.Set<String> fresh = read(new java.io.ByteArrayInputStream(all.toString().getBytes("UTF-8")));
                if (fresh.size() > 1000) {
                    java.io.FileOutputStream os = new java.io.FileOutputStream(f);
                    StringBuilder out = new StringBuilder();
                    for (String h : fresh) out.append(h).append('\n');
                    os.write(out.toString().getBytes("UTF-8")); os.close();
                    extra = fresh;
                }
            } catch (Throwable e) { /* keep what we had */ }
        } }).start();
    }

    /** One host per line, either "host" or "127.0.0.1 host"; comments and localhost lines are skipped. */
    private static java.util.Set<String> read(java.io.InputStream in) throws java.io.IOException {
        java.util.HashSet<String> set = new java.util.HashSet<>();
        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) {
            int hash = line.indexOf('#'); if (hash >= 0) line = line.substring(0, hash);
            line = line.trim(); if (line.isEmpty()) continue;
            String[] p = line.split("\\s+");
            String h = p[p.length - 1].toLowerCase(Locale.ROOT);
            if (h.indexOf('.') < 0 || h.equals("localhost") || h.equals("localhost.localdomain") || h.startsWith("0.") || h.startsWith("127.")) continue;
            set.add(h);
        }
        br.close();
        return set;
    }

    /** Is this address on a known ad / pop-up server? Looks at the host only, so a real site's own page is never blocked by its path. */
    static boolean blockedHost(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            java.util.Set<String> ex = extra;
            String hh = h;
            while (hh.indexOf('.') >= 0) {
                if (SET.contains(hh) || ex.contains(hh)) return true;
                hh = hh.substring(hh.indexOf('.') + 1);
            }
            for (String k : HOST_KEYWORDS) if (h.contains(k)) return true;   // catch ad networks on any sub/variant domain
        } catch (Exception e) { /* ignore */ }
        return false;
    }

    /** For the files a page loads (scripts, images, frames): the host check plus ad-only paths. */
    static boolean blocked(String url) {
        if (blockedHost(url)) return true;
        try {
            String low = url.toLowerCase(Locale.ROOT);
            for (String p : PATHS) if (low.contains(p)) return true;
        } catch (Exception e) { /* ignore */ }
        return false;
    }
}
