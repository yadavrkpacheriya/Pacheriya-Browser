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
    // A small set of TLDs that cover almost all legitimate sites. A cross-site
    // redirect to a host whose TLD is NOT here is almost always a pop-under ad
    // domain (e.g. kx.bawkeatresy.qpon). Used only to judge cross-site jumps.
    private static final java.util.HashSet<String> REAL_TLD = new java.util.HashSet<String>(java.util.Arrays.asList(
        "com","org","net","edu","gov","mil","int","io","co","ai","app","dev","me","tv","cc","info","biz","pro","name",
        "in","us","uk","ca","au","de","fr","es","it","nl","ru","cn","jp","kr","br","mx","za","se","no","fi","dk","pl",
        "ch","at","be","ie","nz","sg","hk","tw","ae","sa","id","my","th","vn","ph","pk","bd","lk","np","ir","tr","ua",
        "gr","pt","cz","ro","hu","il","eg","ng","ke","ar","cl","pe","edu.in","gov.in","ac.in","co.in","co.uk","org.uk",
        "blog","news","tech","media","agency","studio","wiki","cloud","email","gg","fm"
        // NOTE: cheap TLDs heavily abused by pop-under redirects (shop, xyz, top, online,
        // site, store, live, life, world, click, link, page, to, sh, so, is, ...) are
        // DELIBERATELY left out, so a cross-site redirect to them counts as sketchy and
        // is blocked. A site on such a TLD still opens when you type/tap its link directly
        // (explicitNav), just not as a silent pop-under.
    ));
    /** True when a host's TLD is not a recognised real one — a strong pop-under signal. */
    static boolean weirdTld(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            if (h.matches("^[0-9.]+$")) return false;           // raw IP: handled elsewhere
            int dot = h.lastIndexOf('.');
            if (dot < 0) return false;
            String tld = h.substring(dot + 1);
            return !REAL_TLD.contains(tld);
        } catch (Exception e) { return false; }
    }
    static boolean sketchyHost(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            for (String t : SKETCHY_TLD) if (h.endsWith(t)) return true;
            if (weirdTld(url)) return true;                     // unknown TLD = treat as sketchy
        } catch (Exception e) { /* ignore */ }
        return false;
    }

    /* Ad-server lists that are downloaded once a week and kept on the phone (Peter Lowe's list and AdAway's list: about
       10,000 known ad, pop-up and tracking servers, chosen because they rarely block a real site). The built-in list above
       still works offline and before the first download. */
    private static final String[] LISTS = {
        "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext",
        "https://adaway.org/hosts.txt",
        // Pop-under / redirect ad networks (the "revolving domain" kind that hijack a tap on
        // sites like wtr-lab) - ~182k popup/popunder adserver domains. This is the list that
        // specifically stops these redirects, which the general ad lists above miss.
        "https://raw.githubusercontent.com/AdroitAdorKhan/antipopads-re/master/formats/domains.txt",
        // StevenBlack unified hosts - the most comprehensive ad + tracker domain
        // list (~130k), catches trackers/ad CDNs the lists above miss.
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts" };
    private static volatile java.util.Set<String> extra = java.util.Collections.emptySet();
    private static boolean loading;

    /** Load the saved lists, and download fresh ones when they are over a week old. Safe to call often. */
    static synchronized void init(final android.content.Context c) {
        if (loading) return;
        loading = true;
        loadRelaxed(c);   // sites the blocker relaxed because it broke their content
        loadProfiles(c);  // per-site auto-tuned loading profiles
        loadLearned(c);   // load what the blocker has learned onpast visits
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
                    while ((line = br.readLine()) != null && n < 700000) { all.append(line).append('\n'); n++; }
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

    /** Built-in list only: host names and ad-network keywords. */
    private static boolean builtInHost(String h) {
        String hh = h;
        while (hh.indexOf('.') >= 0) {
            if (SET.contains(hh)) return true;
            hh = hh.substring(hh.indexOf('.') + 1);
        }
        for (String k : HOST_KEYWORDS) if (h.contains(k)) return true;   // catch ad networks on any sub/variant domain
        return false;
    }
    // An ad-ish subdomain prefix: ads., adserver., track., pixel., analytics., etc.
    private static final String[] AD_SUB = {
        "ads.", "ad.", "adserver.", "adservice.", "adsystem.", "adnxs.", "track.", "tracker.",
        "tracking.", "pixel.", "analytics.", "stat.", "stats.", "metric.", "metrics.", "telemetry.",
        "beacon.", "collect.", "banner.", "banners.", "popunder.", "promo.", "sponsor."
    };
    private static boolean adSubdomain(String h) {
        for (String s : AD_SUB) if (h.startsWith(s) || h.contains("." + s)) return true;
        return false;
    }
    private static final String[] AD_PATH = {
        "/ads/", "/ad/", "/adserver", "/adframe", "/advert", "/banner", "/popunder", "/sponsor",
        "/track", "/pixel", "/analytics", "/telemetry", "/beacon", "/collect", "/doubleclick"
    };
    private static boolean adPathish(String low) {
        for (String p : AD_PATH) if (low.contains(p)) return true;
        return false;
    }
    private static boolean extraHost(String h) {
        java.util.Set<String> ex = extra;
        if (ex.isEmpty()) return false;
        // EXACT host match only. The old version walked up to the registrable domain,
        // so one listed subdomain (e.g. ads.example.com) would block the whole domain
        // incl. its media/image CDNs - which broke photo/video sites with the blocker on.
        // Match the host, or its immediate www. form only.
        if (ex.contains(h)) return true;
        if (h.startsWith("www.") && ex.contains(h.substring(4))) return true;
        if (!h.startsWith("www.") && ex.contains("www." + h)) return true;
        return false;
    }
    private static String reg(String h) {
        if (h == null) return "";
        String[] p = h.toLowerCase(Locale.ROOT).split("\\.");
        return p.length <= 2 ? h.toLowerCase(Locale.ROOT) : p[p.length - 2] + "." + p[p.length - 1];
    }
    private static final java.util.regex.Pattern MEDIA_FILE = java.util.regex.Pattern.compile(
        ".*\\.(mp4|m4v|webm|mkv|mov|m3u8|mpd|ts|m4s|m4a|aac|mp3|vtt|srt|jpg|jpeg|png|gif|webp|avif|svg)(\\?.*|#.*)?$");
    /** Video, preview and picture servers: the downloaded lists include some shared CDNs that video sites play
     *  their clips and previews from, so those are never blocked by the downloaded lists (only by the built-in one). */
    private static boolean mediaLike(String h, String low) {
        if (MEDIA_FILE.matcher(low).matches()) return true;
        if (low.contains("/hls/") || low.contains("/dash/") || low.contains(".m3u8") || low.contains(".mp4") || low.contains("videoplayback")) return true;
        return h.contains("cdn") || h.contains("video") || h.contains("media") || h.contains("stream") || h.contains("thumb") || h.contains("img")
            || h.contains("image") || h.contains("static") || h.contains("cloudfront") || h.contains("akamai") || h.contains("fastly")
            || h.contains("jwp") || h.contains("vimeo") || h.contains("brightcove") || h.contains("imasdk") || h.contains("player");
    }

    // ---- Self-healing: sites where the blocker broke content get relaxed automatically ----
    // If a page reports many of its own resources failed while the blocker was on, we add
    // its host here and stop blocking on it, so the breakage never repeats on that site.
    private static final java.util.Set<String> relaxed = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static java.io.File relaxFile;
    static void loadRelaxed(android.content.Context c) {
        try {
            relaxFile = new java.io.File(c.getFilesDir(), "adrelaxed.txt");
            if (relaxFile.exists()) {
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(relaxFile));
                String l; while ((l = br.readLine()) != null) { l = l.trim(); if (!l.isEmpty()) relaxed.add(l); }
                br.close();
            }
        } catch (Throwable e) {}
    }
    // Sites where our DOM SCRIPTS (vp-core/CSS) break the content, so we don't inject them -
    // but the AD-BLOCKER stays ON. wtr-lab's text was hidden by the learned-selector CSS, not
    // by the blocker, so this blocks the ad AND keeps the chapter text.
    private static final String[] SCRIPTS_OFF = { "wtr-lab.com", "wtr-lab.net" };
    static boolean scriptsOff(String pageUrl) {
        try {
            String ph = Uri.parse(pageUrl).getHost(); if (ph == null) return false;
            String d = reg(ph.toLowerCase(Locale.ROOT));
            for (String r : SCRIPTS_OFF) if (d.equals(r)) return true;
        } catch (Exception e) {}
        return false;
    }
    static boolean isRelaxed(String pageUrl) {
        try {
            String ph = Uri.parse(pageUrl).getHost(); if (ph == null) return false;
            return relaxed.contains(reg(ph.toLowerCase(Locale.ROOT)));
        } catch (Exception e) { return false; }
    }
    /** Called when a page reports its content was broken by the blocker: relax that site for good. */
    static synchronized void relaxSite(String pageUrl) {
        try {
            String ph = Uri.parse(pageUrl).getHost(); if (ph == null) return;
            String d = reg(ph.toLowerCase(Locale.ROOT));
            if (relaxed.add(d) && relaxFile != null) {
                java.io.FileWriter w = new java.io.FileWriter(relaxFile, true); w.write(d + "\n"); w.close();
            }
        } catch (Throwable e) {}
    }

    // ---- Per-site loading profile (auto-tuned) ----
    // profileOf(host) -> 0 Normal, 1 No-adblock, 2 Clean, 3 Clean+Desktop, 4 Clean+Tunnel.
    // The browser climbs this ladder until a site loads cleanly, then remembers the winner.
    private static final java.util.Map<String,Integer> profiles = java.util.Collections.synchronizedMap(new java.util.HashMap<String,Integer>());
    private static java.io.File profFile;
    static void loadProfiles(android.content.Context c) {
        try {
            profFile = new java.io.File(c.getFilesDir(), "siteprofiles.txt");
            if (profFile.exists()) {
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(profFile));
                String l; while ((l = br.readLine()) != null) { int sp = l.lastIndexOf(' '); if (sp > 0) try { profiles.put(l.substring(0, sp), Integer.parseInt(l.substring(sp + 1))); } catch (Exception e) {} }
                br.close();
            }
        } catch (Throwable e) {}
    }
    static int profileOf(String pageUrl) {
        try { String ph = Uri.parse(pageUrl).getHost(); if (ph == null) return 0; Integer p = profiles.get(reg(ph.toLowerCase(Locale.ROOT))); return p == null ? 0 : p; }
        catch (Exception e) { return 0; }
    }
    /** Wipe everything the ad-blocker has self-learned (undo a wrongly-learned host like
     *  wtr-lab's content/translation API that was blanking the page). */
    static synchronized void clearLearned() {
        try {
            if (learned != null) learned.clear();
            if (learnFile != null && learnFile.exists()) learnFile.delete();
        } catch (Throwable e) {}
    }
    /** Wipe all learned per-site profiles (used to undo a poisoned tune run). */
    static synchronized void clearProfiles() {
        try {
            profiles.clear();
            if (profFile != null && profFile.exists()) profFile.delete();
        } catch (Throwable e) {}
    }
    static synchronized void setProfile(String pageUrl, int prof) {
        try {
            String ph = Uri.parse(pageUrl).getHost(); if (ph == null) return;
            String d = reg(ph.toLowerCase(Locale.ROOT));
            Integer cur = profiles.get(d); if (cur != null && cur == prof) return;
            profiles.put(d, prof);
            // rewrite the file (small, per-domain)
            if (profFile != null) {
                StringBuilder sb = new StringBuilder();
                synchronized (profiles) { for (java.util.Map.Entry<String,Integer> e : profiles.entrySet()) sb.append(e.getKey()).append(' ').append(e.getValue()).append('\n'); }
                java.io.FileWriter w = new java.io.FileWriter(profFile, false); w.write(sb.toString()); w.close();
            }
        } catch (Throwable e) {}
    }

    // ---- Self-learning layer ----
    // Every domain we catch doing ad/redirect/pop-under behaviour is remembered and
    // persisted, so on its next appearance (on ANY site) it's blocked on first sight,
    // before it can act. This is how the blocker "learns" new ad patterns per site.
    private static final java.util.Set<String> learned = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static java.io.File learnFile;
    private static long lastSave;

    static void loadLearned(android.content.Context c) {
        try {
            learnFile = new java.io.File(c.getFilesDir(), "adlearned.txt");
            if (learnFile.exists()) {
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(learnFile), "UTF-8"));
                String l; int n = 0;
                while ((l = br.readLine()) != null && n < 20000) { l = l.trim(); if (!l.isEmpty() && !neverLearn(l)) { learned.add(l); n++; } }
                br.close();
            }
        } catch (Throwable e) { /* start empty */ }
    }

    /** Remember a bad domain (registrable part) so it's blocked everywhere next time. */
    // NEVER learn (block) these: security/verification, captcha, auth, and major CDN/
    // infra. Learning one of these breaks the page (e.g. an endless Cloudflare
    // "Performing security verification" loop). Allowlist wins over learning.
    private static final String[] NEVER_LEARN = {
        "cloudflare.com", "cloudflare.net", "cloudflareinsights.com", "cf-ipv", "challenges.cloudflare",
        "hcaptcha.com", "recaptcha.net", "gstatic.com", "google.com", "googleapis.com", "googleusercontent.com",
        "cloudfront.net", "akamai", "akamaihd.net", "fastly.net", "jsdelivr.net", "cdnjs", "unpkg.com",
        "cloudflare-dns", "turnstile", "datadome", "perimeterx", "px-cloud", "arkoselabs", "funcaptcha",
        "jquery.com", "bootstrapcdn.com", "amazonaws.com", "azureedge.net", "gvt1.com", "gvt2.com",
        // content CDNs that serve a site's own images/video (NOT ad networks) - some
        // blocklists wrongly flag these, which broke the actual page content.
        "phncdn.com", "rdtcdn.com", "ypncdn.com", "xhcdn.com", "xvideos-cdn.com",
        "xnxx-cdn.com", "spankcdn.net", "tnaflixcdn.com",
        // reading/content sites whose chapter text comes from their own API/translation
        // endpoint - never learn these as ads or the page goes blank
        "wtr-lab.com", "wtr-lab.net" };
    static boolean neverLearn(String h) {
        for (String s : NEVER_LEARN) if (h.contains(s)) return true;
        return false;
    }
    static void learn(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return;
            String h = host.toLowerCase(Locale.ROOT);
            if (neverLearn(h)) return;                       // never learn security/captcha/CDN/infra
            if (mediaLike(h, url.toLowerCase(Locale.ROOT))) return;   // never learn a content/media CDN as an ad
            String reg = registrable(h);
            if (reg == null || reg.length() < 4) return;
            if (learned.add(reg)) saveLearned();
        } catch (Throwable e) { /* ignore */ }
    }

    private static synchronized void saveLearned() {
        if (learnFile == null) return;
        long now = System.currentTimeMillis();
        if (now - lastSave < 4000) return;   // coalesce bursts
        lastSave = now;
        try {
            StringBuilder sb = new StringBuilder();
            synchronized (learned) { for (String h : learned) sb.append(h).append('\n'); }
            java.io.FileOutputStream os = new java.io.FileOutputStream(learnFile);
            os.write(sb.toString().getBytes("UTF-8")); os.close();
        } catch (Throwable e) { /* best effort */ }
    }

    /** host or any parent domain is in the learned set. */
    private static boolean learnedHost(String h) {
        String hh = h;
        while (hh.indexOf('.') >= 0) {
            if (learned.contains(hh)) return true;
            int d = hh.indexOf('.'); hh = hh.substring(d + 1);
        }
        return false;
    }

    /** Registrable domain: last two labels (good enough to pin an ad network across subdomains). */
    private static String registrable(String h) { return regDomain(h); }
    /** Registrable domain (last two labels). Public so MainActivity shares one definition. */
    public static String regDomain(String h) {
        if (h == null) return "";
        String[] p = h.split("\\.");
        if (p.length < 2) return h;
        return p[p.length - 2] + "." + p[p.length - 1];
    }

    /** Is this address on a known ad / pop-up server? Looks at the host only (for whole pages, pop-ups and redirects). */
    static boolean blockedHost(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            if (neverLearn(h)) return false;                 // allowlist: never block security/captcha/CDN/infra
            return builtInHost(h) || extraHost(h) || learnedHost(h);
        } catch (Exception e) { return false; }
    }

    /** Built-in list only (no downloaded lists). */
    static boolean builtInBlockedHost(String url) {
        try { String host = Uri.parse(url).getHost(); return host != null && builtInHost(host.toLowerCase(Locale.ROOT)); }
        catch (Exception e) { return false; }
    }

    static boolean blocked(String url) { return blocked(url, null, false); }
    static boolean blocked(String url, String pageUrl) { return blocked(url, pageUrl, false); }

    /** For the files a page loads (scripts, images, frames, video): the built-in host and path checks, plus the downloaded
     *  lists for third-party files that are not video, previews or pictures. The page's own site is never blocked by those lists.
     *  isImage: the request is an image/media resource - be lenient so a site's OWN content CDN is never killed as if it were an ad. */
    static boolean blocked(String url, String pageUrl, boolean isImage) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT), low = url.toLowerCase(Locale.ROOT);
            if (low.contains("/cdn-cgi/")) return false;         // Cloudflare's own path (challenge/verify) - never block, or the site loops
            if (neverLearn(h)) return false;                     // allowlist wins: security/captcha/CDN/infra never blocked
            // FIRST-PARTY is sacred: a resource from the same registrable domain as the
            // page (its own CDN/subdomains included) is the site's OWN content - never
            // block it, whatever any list says. This alone stops most "blocker broke the
            // page" bugs for good.
            if (pageUrl != null) { String ph = Uri.parse(pageUrl).getHost();
                if (ph != null && reg(ph).equals(reg(h))) return false; }
            // A site the user chose to relax (self-healed earlier, see relaxed set) - skip the blocker.
            if (pageUrl != null && isRelaxed(pageUrl)) return false;
            // Hard ad hosts (static list + keywords) are blocked even for images - those
            // ARE ad networks. But the softer signals (self-learned, downloaded lists) must
            // NOT kill an image/media request: that's how a site's own thumbnails broke.
            if (builtInHost(h)) return true;                     // definite ad/tracker host
            for (String p : PATHS) if (low.contains(p)) return true;   // definite ad path
            if (isImage || mediaLike(h, low)) return false;      // image/media from a non-ad host: let it load
            // Soft signals (self-learned + downloaded lists) only block a request that ALSO
            // has an ad-ish shape (third-party subdomain like ads./track./pixel., or an ad
            // path). A bare host match is NOT enough - that is what kept killing a site's own
            // thumbnail CDN after the learner wrongly learned it. Content always loads.
            boolean adShape = adSubdomain(h) || adPathish(low);
            if (adShape && (learnedHost(h) || extraHost(h))) return true;
            return false;
        } catch (Exception e) { return false; }
    }
}
