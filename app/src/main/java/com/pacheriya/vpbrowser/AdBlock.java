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

    static boolean blocked(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            String hh = h;
            while (hh.indexOf('.') >= 0) {
                if (SET.contains(hh)) return true;
                hh = hh.substring(hh.indexOf('.') + 1);
            }
            for (String k : HOST_KEYWORDS) if (h.contains(k)) return true;   // catch ad networks on any sub/variant domain
            String low = url.toLowerCase(Locale.ROOT);
            for (String p : PATHS) if (low.contains(p)) return true;
        } catch (Exception e) { /* ignore */ }
        return false;
    }
}
