package com.pacheriya.vpbrowser;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.PictureInPictureParams;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.WindowManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Rational;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.webkit.ProfileStore;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    static final String UPDATE_URL = "https://video-player-4wm.pages.dev/video-plus.user.js";
    static final String HOME = "file:///android_asset/home.html";
    static final Pattern MEDIA = Pattern.compile("(?i)^https?://[^?#]+\\.(mp4|m3u8|webm|mkv|mov|m4v|mp3|m4a|mpd)(\\?.*)?(#.*)?$");

    static class Tab {
        WebView wv;
        String title = "New tab";
        String url = "";
        final ArrayList<String> media = new ArrayList<String>();
        ScriptHandler sh;
        boolean incognito;
        String fallback;
        final ArrayList<Entry> entries = new ArrayList<Entry>();
        final java.util.HashSet<String> covered = new java.util.HashSet<String>();
        int gen, pending, uaMode = -1; // -1 = follow global
        long loadStart;
        String pendingUrl;   // a restored tab: its page loads only when you open the tab (faster start)
        long lastTap;     // when the user last physically touched this page (any touch)
        long lastRealTap; // when the user last tapped a GENUINE link/button (set by the page script) — authorizes a redirect
        String pageHost;  // host of the page the user actually navigated to
        boolean adOff;    // ad blocker turned off for THIS site only (anti-adblock walls)
        boolean opened;   // this tab was opened by a page (window.open), not by the user
        boolean firstNav = true; // still waiting for this tab's first navigation
        String altScheme;
        androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipe;
        boolean panelOpen, autoShown;
        long tapChainUntil;   // after a real finger tap: the hops that follow it (login, form result) are allowed until this time
        long navOkUntil;   // a user-started navigation: its own redirect chain is allowed until this time
        boolean swipeOff;  // reader mode asked for pull-to-refresh to stay off
        boolean cf;        // a Cloudflare / bot-check challenge is currently running on this tab
        boolean clean;     // Clean mode: no VP scripts, no ad blocker on this tab (for diagnosing a broken page)
        boolean collapseAdSlots; // scripts-off site: collapse empty ad-slot boxes (text-safe)
        boolean tunnelRetried; // we've already auto-tunnel-retried this page load (reset per navigation)
        boolean netRetried;    // we've already retried once after a NETWORK_CHANGED blip
        boolean loaded;        // this page has finished loading at least once (has content to show)
        long reloadWindowStart; int reloadCount;   // rate-limit auto-reloads so nothing can loop the app into an ANR
        boolean healthLatched;  // health verdict settled for this page: ignore further reports
        int profile = -1;  // active loading profile for THIS tab's site (-1 = not applied yet)
        boolean probing;   // currently climbing the profile ladder to find one that works
        long profTs;       // when the current profile was applied (to debounce health reports)
    }

    static class Opt { String label; String url; boolean hls; String tag = "video"; boolean finder; }
    static class Entry { String url; boolean hidden; List<Opt> opts; }

    private final ArrayList<Tab> tabs = new ArrayList<Tab>();
    private Tab cur;
    private FrameLayout root, content, fsHost;
    private LinearLayout main, bar;
    private EditText urlBox;
    private TextView tabBtn, dlHead, lockIcon;
    private LinearLayout dlPanel, dlList, navBar, dlOverlay;
    private FrameLayout dlIcon;
    private TextView dlBadge;
    private android.widget.ScrollView dlScroll;
    private final java.util.concurrent.ExecutorService resolver = java.util.concurrent.Executors.newFixedThreadPool(3);
    private ProgressBar pb;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private int orientLock;    // 0 = auto, 1 = locked landscape, 2 = locked portrait (player panel "Rotation" button)
    /** One place that decides the screen rotation. */
    private void applyOrient() {
        int o;
        if (orientLock == 1) o = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        else if (orientLock == 2) o = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;
        else o = customView != null ? (wantLand ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR) : ActivityInfo.SCREEN_ORIENTATION_FULL_USER;
        try { setRequestedOrientation(o); } catch (Throwable e) { /* ignore */ }
    }
    private boolean wantLand;  // user's "Auto landscape" setting, mirrored from the player script
    private SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile long lastPlayTs = 0;
    /* 18 Nov: the room's light (lux) for the Auto picture, and a full-brightness screen while a video plays in sunlight */
    private SensorManager sensors;
    private float lux = -1f;
    private long luxSentTs = 0;
    private boolean sunBoost = false;
    private final SensorEventListener luxListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            lux = e.values[0];
            long now = SystemClock.uptimeMillis();
            if (now - luxSentTs < 2000) return;
            luxSentTs = now;
            if (cur != null) { try { cur.wv.evaluateJavascript("window.__vpLux=" + Math.round(lux), null); } catch (Exception ex) { /* ignore */ } }
            boolean want = lux >= 3000 && now - lastPlayTs < 6000;
            if (want != sunBoost) {
                sunBoost = want;
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.screenBrightness = want ? 1f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                getWindow().setAttributes(lp);
            }
        }
        @Override public void onAccuracyChanged(Sensor s, int a) { }
    };
    private float lastScale = 0f;
    private boolean immersive = false, picTr = true;
    private String ocrJs = "";
    private final java.util.concurrent.ExecutorService ocrPool = java.util.concurrent.Executors.newFixedThreadPool(2);

    private void setReadMode(boolean b) {
        immersive = b;
        if (inPip) return;
        bar.setVisibility(b ? View.GONE : View.VISIBLE);
        navBar.setVisibility(b ? View.GONE : View.VISIBLE);
        if (customView == null) hideBars(b);
        if (b) { barsHidden = false; ui.removeCallbacks(hideChromeR); if (handle != null) handle.setVisibility(View.GONE); }
        refreshBadge();
        if (!b) showChrome();
    }

    /* the address bar and the bottom buttons slide away after 3 seconds; scrolling up or the small arrow brings them back */
    private boolean barsHidden = false;
    private TextView handle;
    private final Runnable hideChromeR = new Runnable() { public void run() { hideChrome(); } };

    private void showChrome() {
        if (immersive || inPip || customView != null) return;
        barsHidden = false;
        bar.setVisibility(View.VISIBLE);
        navBar.setVisibility(View.VISIBLE);
        if (handle != null) handle.setVisibility(View.GONE);
        refreshBadge();
        ui.removeCallbacks(hideChromeR);
    }

    private void hideChrome() {
        if (barsHidden || immersive || inPip || customView != null || cur == null) return;
        if (urlBox.hasFocus() || (cur.panelOpen && dlPanel.getVisibility() == View.VISIBLE) || cur.url == null || !cur.url.startsWith("http")) { ui.removeCallbacks(hideChromeR); ui.postDelayed(hideChromeR, 3000); return; }
        barsHidden = true;
        bar.setVisibility(View.GONE);
        navBar.setVisibility(View.GONE);
        if (handle != null) handle.setVisibility(View.VISIBLE);
        refreshBadge();
    }
    private WebView subWv;
    private Tab subTab;

    private void subCall(String fn, String args) {
        try {
            if (subWv == null) {
                subWv = new WebView(this);
                WebSettings ss = subWv.getSettings();
                ss.setJavaScriptEnabled(true);
                ss.setDomStorageEnabled(true);
                ss.setAllowFileAccess(true);
                ss.setMediaPlaybackRequiresUserGesture(false);
                subWv.addJavascriptInterface(new SubBridge(), "SubApp");
                final androidx.webkit.WebViewAssetLoader al = new androidx.webkit.WebViewAssetLoader.Builder().addPathHandler("/assets/", new androidx.webkit.WebViewAssetLoader.AssetsPathHandler(this)).build();
                subWv.setWebViewClient(new WebViewClient() {
                    @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return al.shouldInterceptRequest(r.getUrl()); }
                });
                /* a real https origin lets the engine keep the AI model in the browser cache instead of downloading it every time */
                subWv.loadUrl("https://appassets.androidplatform.net/assets/sub.html");
                addContentView(subWv, new android.widget.FrameLayout.LayoutParams(1, 1));
            }
            subWv.evaluateJavascript("(function f(){if(window.__ok)window.__" + fn + "(" + args + ");else setTimeout(f,400)})()", null);
        } catch (Throwable e) { subPush("{\"t\":\"err\",\"msg\":\"engine could not start\"}"); }
    }

    private void subPush(final String json) {
        ui.post(new Runnable() { public void run() { try { if (subTab != null) subTab.wv.evaluateJavascript("window.__vpSub&&window.__vpSub(" + json + ")", null); } catch (Throwable e) { /* ignore */ } } });
    }

    private class SubBridge {
        @JavascriptInterface public void prog(int p) { subPush("{\"t\":\"prog\",\"p\":" + p + "}"); }
        @JavascriptInterface public void ready() { subPush("{\"t\":\"ready\"}"); }
        @JavascriptInterface public void err(String m) { subPush("{\"t\":\"err\",\"msg\":" + org.json.JSONObject.quote(m == null ? "" : m) + "}"); }
        @JavascriptInterface public void res(String j) { subPush(j); }
    }
    private boolean playing = false, inPip = false, desktop = false, adblock = true, scripts = true;
    private boolean autoPrev = true;
    private String lastPageReport = "";   // snapshot of the page you were on, for the diagnostics report
    private String readerJs = "", pwJs = "";
    private String autoTr = "";
    private String injected = "", defaultUa = "", desktopUa = "", UA_EDGE = "", UA_IE = "", UA_FF = "", authUa = "", camUa = "";
    private androidx.webkit.WebViewAssetLoader assetLoader;
    private final java.util.Map<String,String> pdfProxy = new java.util.concurrent.ConcurrentHashMap<String,String>();
    private int uaMode = 0; // 0 default,1 desktop chrome,2 edge,3 IE11,4 firefox
    private static final String[] UA_NAMES = {"Default (mobile)", "Desktop Chrome", "Microsoft Edge", "Internet Explorer 11", "Firefox"};
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Integer>> ORIGINS = new java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Integer>>();
    private static String hostOf(String u) { try { return Uri.parse(u).getHost(); } catch (Exception e) { return null; } }
    private static void noteOrigin(String page, String req) {
        try {
            String ph = hostOf(page);
            Uri ru = Uri.parse(req);
            if (ph == null || ru.getHost() == null || ru.getScheme() == null || !ru.getScheme().startsWith("http")) return;
            String o = ru.getScheme() + "://" + ru.getHost();
            if (ru.getHost().equals(ph)) return;
            java.util.concurrent.ConcurrentHashMap<String, Integer> m = ORIGINS.get(ph);
            if (m == null) { m = new java.util.concurrent.ConcurrentHashMap<String, Integer>(); ORIGINS.put(ph, m); }
            Integer c = m.get(o);
            if (c == null && m.size() >= 40) return;
            m.put(o, c == null ? 1 : c + 1);
        } catch (Exception e) { /* ignore */ }
    }
    private static String topOrigins(String host) {
        java.util.concurrent.ConcurrentHashMap<String, Integer> m = ORIGINS.get(host);
        if (m == null) return "";
        List<java.util.Map.Entry<String, Integer>> es = new ArrayList<java.util.Map.Entry<String, Integer>>(m.entrySet());
        java.util.Collections.sort(es, new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
            public int compare(java.util.Map.Entry<String, Integer> a, java.util.Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); }
        });
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < es.size() && i < 8; i++) { if (i > 0) sb.append(','); sb.append(es.get(i).getKey()); }
        return sb.toString();
    }
    private boolean dark = false, httpsUp = true, saver = false;
    private boolean pullRef = false;   // pull-to-refresh: OFF by default (it hijacked scroll-up); use the reload button
    private int textZoom = 100;
    private String engine = "google";
    private ValueCallback<Uri[]> fileCb;
    private GeolocationPermissions.Callback geoCb;
    private String geoOrigin;
    private PermissionRequest pendPerm;
    private String[] pendRes;
    private LinearLayout findBar;
    private EditText findBox;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private String asset(String name) {
        try {
            InputStream in = getAssets().open(name);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    private static String jq(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "").replace("</", "<\\/") + "\"";
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Diag.init(this);
        AdBlock.init(getApplicationContext());   // load (and weekly refresh) the downloaded ad-server lists
        try { BuildBuild.CODE = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Throwable e) { /* ignore */ }
        sp = getSharedPreferences("vpb", MODE_PRIVATE);
        loadBlockedLearned();   // hosts the ISP has reset before → tunnel them before first load
        // One-time cleanup: build 290's tuner ran without rendering and saved bogus
        // "Clean+Tunnel" for all 100 sites (wikipedia, google, github included). Wipe that
        // poisoned profile store once so every site starts fresh on Normal again.
        if (sp.getInt("profiles_wiped_v", 0) < 295) {
            AdBlock.clearProfiles();
            AdBlock.clearLearned();   // wipe self-learned ad hosts
            android.content.SharedPreferences.Editor ed = sp.edit();
            ed.putInt("profiles_wiped_v", 295).putString("blockedhosts", "");
            // CRITICAL: wipe learned CSS selectors (adlrn_<host>). These hide elements with
            // display:none!important on next visit, and a wrong one was hiding wtr-lab's whole
            // chapter-text container in normal mode (Clean mode skips vp-core, so text showed).
            for (String k : new java.util.ArrayList<>(sp.getAll().keySet())) if (k.startsWith("adlrn_")) ed.remove(k);
            ed.apply();
            if (blockedLearned != null) blockedLearned.clear();
        }
        adblock = sp.getBoolean("adblock", true);
        wantLand = sp.getBoolean("autoland", true);
        orientLock = sp.getInt("orientlock", 0);
        AutoQuality.manual = sp.getInt("vq", 0);
        scripts = sp.getBoolean("scripts", true);
        dark = sp.getBoolean("dark", false);
        saver = sp.getBoolean("saver", false);
        httpsUp = sp.getBoolean("https", true);
        pullRef = sp.getBoolean("pullref", false);
        textZoom = sp.getInt("zoom", 100);
        engine = sp.getString("engine", "google");

        // Always use the script bundled in the app (which ships with each update) and ignore any older remote copy.
        // This keeps every player feature in the app itself, so updates fix them directly.
        String vp = null;
        try { sp.edit().remove("vpjs").apply(); } catch (Throwable e) {}
        String vpa = asset("video-plus.user.js");
        /* the downloaded copy is used only when it is at least as new as the one inside the app (18 Nov: an older web
           copy was hiding the app's newer Auto picture) */
        if (vp == null || vp.length() < 10000 || scriptVer(vp) <= scriptVer(vpa)) vp = vpa;
        String css = "(function(){var c=" + jq(asset("vp-cosmetic.css")) + ";function a(){var p=document.head||document.documentElement;if(!p){setTimeout(a,15);return}var s=document.createElement('style');s.textContent=c;p.appendChild(s)}a()})();";
        readerJs = asset("reader.js");
        ocrJs = asset("ocr.js");
        pwJs = asset("pw.js");
        picTr = sp.getBoolean("pictr", true);
        autoPrev = sp.getBoolean("autoprev", true);
        autoTr = sp.getString("autotr", "en");
        // Tell the player script whether the browser's ad blocker is on. When the user turns ads back on for a site (or
        // off globally), the player's OWN ad-blocking (the part anti-adblock walls detect) follows it, so the video
        // controls still work everywhere without the script looking like an ad blocker to the page.
        String adFlag = "(function(){try{window.__vpAdblock=" + (adblock ? "true" : "false") + ";}catch(e){}})();";
        // Mark sign-in / identity pages so NONE of our scripts (core, cosmetic
        // css, player) run on them - injecting anything breaks Google/MS/Apple
        // OAuth redirects and leaves a blank stuck page (e.g. /gsi/transform).
        String authGate = "(function(){try{var h=(location.hostname||'').toLowerCase(),p=(location.pathname||'').toLowerCase();"
            + "var A=['accounts.google.com','accounts.youtube.com','gds.google.com','login.microsoftonline.com','login.live.com','login.microsoft.com','appleid.apple.com','oauth','auth0.com','okta.com','accounts.spotify.com','auth.','signin.','login.',"
            + "'github.com','gitlab.com','bitbucket.org','discord.com/oauth','discord.com/login','slack.com','linkedin.com/oauth','api.twitter.com/oauth','x.com/i/oauth','facebook.com/login','facebook.com/dialog','facebook.com/v','id.atlassian.com','login.yahoo.com','amazon.com/ap/','signin.aws',"
            + "'challenges.cloudflare.com','hcaptcha.com','.hcaptcha.com','recaptcha.net','www.google.com/recaptcha','turnstile',"
            + "'.bank','netbanking','onlinesbi','hdfcbank','icicibank','axisbank','paytm','phonepe','razorpay','payu','billdesk','npci','upi','.gov.in','incometax','gst.gov','uidai','digilocker','irctc'];"
            + "var qs=(location.search||'');"
            // generic OAuth/login detection by URL shape - catches any provider, so new ones don't keep breaking:
            + "var oauthLike=/\\/(gsi|oauth|oauth2|openid|signin|sign_in|sso|saml|authorize|authenticate|login\\/oauth|connect\\/authorize|recaptcha|turnstile|cdn-cgi\\/challenge|checkout|payment|netbanking)(\\/|$|\\?)/.test(p)"
            + "||/[?&](redirect_uri|client_id|response_type|sso|saml|oauth_token)=/.test(qs);"
            // Sites that must ALWAYS run passive (like Clean mode) because our scripts/blocker
            // break them. Checked HERE at document-start, so __vpSkip is true BEFORE vp-core and
            // the CSS run - setting it later in onPageStarted was too late (scripts already fired
            // and hid the content). This is the real wtr-lab fix.
            + "var R=['wtr-lab.com','wtr-lab.net'];"
            + "var relaxed=R.some(function(x){return h===x||h==='www.'+x||h.indexOf('.'+x)>=0;});"
            + "window.__vpSkip=relaxed||A.some(function(x){return h===x||h.indexOf(x)>=0;})||oauthLike;"
            + "}catch(e){window.__vpSkip=false;}"
            // Passkey/WebAuthn catcher (runs on EVERY page, even skip ones): Android
            // WebView can't do passkeys, so when a page asks for one we tell native to
            // offer 'Open in Chrome' instead of failing silently.
            + "try{if(navigator.credentials){var _g=navigator.credentials.get?navigator.credentials.get.bind(navigator.credentials):null;"
            + "if(_g)navigator.credentials.get=function(o){try{if(o&&o.publicKey&&window.VPApp&&VPApp.needsChrome)VPApp.needsChrome('passkey');}catch(e){}return _g(o);};}}catch(e){}"
            + "})();";
        // ALWAYS-ON mobile viewport enforcer. Runs even in Clean mode and on relaxed/auth
        // sites (everything EXCEPT genuine desktop mode), because the #1 cause of black side
        // space is a page laying out at desktop width when vp-core is skipped. It only sets
        // width=device-width (what a normal mobile browser does) - no ad logic, no risk.
        // Gated by window.__vpDesktop, which native sets true only for desktop-mode tabs.
        // Mobile viewport enforcer: ensure a viewport meta exists ONCE, and ONLY if the page
        // doesn't already have one. No MutationObserver, no re-setting - an observer that kept
        // rewriting the meta on wtr-lab's React updates blanked the page. If the site ships its
        // own viewport meta we leave it completely alone.
        String vpMeta =
            "(function(){try{" +
            "if(/X11; Linux x86_64/.test(navigator.userAgent)||window.__vpDesktop)return;" +
            "function ensure(){try{if(document.querySelector('meta[name=viewport]'))return;" +
            "var m=document.createElement('meta');m.name='viewport';" +
            "m.content='width=device-width, initial-scale=1, viewport-fit=cover';" +
            "(document.head||document.documentElement).appendChild(m);}catch(e){}}" +
            "ensure();document.addEventListener('DOMContentLoaded',ensure,{once:true});" +
            "}catch(e){}})();\n";
        // guard css + player IIFEs so they also no-op on auth pages
        String g = "if(!window.__vpSkip){", gz = "}\n";
        injected = vpMeta + adFlag + "\n" + authGate + "\n" + asset("vp-core.js") + "\n" + g + css + gz + g + vp + gz;

        String ua = WebSettings.getDefaultUserAgent(this);
        java.util.regex.Matcher cm = Pattern.compile("Chrome/([\\d.]+)").matcher(ua);
        String cv = cm.find() ? cm.group(1) : "120.0.0.0";
        desktopUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + cv + " Safari/537.36";
        // Clean mobile-Chrome UA (no "wv", real Pixel). Used as the DEFAULT now: the old
        // default stripped "; wv" AND the Version/ token, producing a UA that matched no
        // real browser, which made Cloudflare Turnstile keep re-challenging ("Stuck
        // looping"). A genuine mobile-Chrome UA lets the security check complete.
        authUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8a) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + cv + " Mobile Safari/537.36";
        defaultUa = authUa;
        UA_EDGE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + cv + " Safari/537.36 Edg/" + cv;
        UA_IE = "Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko";
        // Old-Chrome UA that XMEye / Hikvision / Dahua DVR web pages demand ("download 44.0 or earlier"); auto-used on LAN IPs.
        camUa = "Mozilla/5.0 (Windows NT 6.1; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/44.0.2403.157 Safari/537.36";
        UA_FF = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";
        // Desktop mode is PER-TAB and OFF by default. We no longer restore a sticky global
        // desktop toggle: that made every site render in PC mode at full width (black side
        // space) just because Desktop was tapped once. Start every session in mobile mode.
        uaMode = 0;
        sp.edit().putInt("uamode", 0).apply();

        assetLoader = new androidx.webkit.WebViewAssetLoader.Builder().addPathHandler("/assets/", new androidx.webkit.WebViewAssetLoader.AssetsPathHandler(this)).build();
        buildUi();
        setContentView(root);
        checkWebView();                        // warn once if Android System WebView is outdated (breaks captcha/modern sites)
        { String pxy = sp.getString("proxy", ""); if (!pxy.isEmpty()) applyProxy(pxy); }   // restore the user's proxy choice
        if (sp.getBoolean("tunnel_on", false) && android.net.VpnService.prepare(this) == null && !WarpTunnel.isUp(this)) startTunnel(true);
        if (orientLock != 0) applyOrient();   // keep the user's rotation lock from last time
        // Keep the keyboard closed unless the user actually taps the address box (stops it popping on tab change / dialog close).
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }

        Uri d = getIntent() != null ? getIntent().getData() : null;
        String sharePayload = sharedFromIntent(getIntent());
        if (sharePayload != null) {
            JSONArray saved = Store.get(sp, "tabs");
            if (saved.length() == 0) newTab(HOME); else restoreTabs(saved);
            ui.postDelayed(new Runnable() { public void run() { openFinderWith(sharePayload); } }, 500);
        } else if (d != null) newTab(d.toString());
        else {
            JSONArray saved = Store.get(sp, "tabs");
            if (saved.length() == 0) newTab(HOME);
            else restoreTabs(saved);
        }

        ui.post(new Runnable() {
            public void run() {
                boolean p = SystemClock.uptimeMillis() - lastPlayTs < 4500;
                if (p != playing) setPlaying(p);
                if (!inPip && cur != null) { try { float sc = cur.wv.getScale(); if (sc > 0.2f && sc < 8f) lastScale = sc; } catch (Throwable e) { /* ignore */ } }
                ui.postDelayed(this, 2000);
            }
        });
        ui.postDelayed(new Runnable() { public void run() { Updater.check(MainActivity.this, false); } }, 4000);
    }

    private void updateScriptInBackground() {
        new Thread(new Runnable() {
            public void run() {
                try {
                    HttpURLConnection h = (HttpURLConnection) new URL(UPDATE_URL + "?t=" + System.currentTimeMillis()).openConnection();
                    h.setConnectTimeout(8000);
                    h.setReadTimeout(15000);
                    if (h.getResponseCode() != 200) return;
                    InputStream in = h.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] bb = new byte[16384];
                    int n;
                    while ((n = in.read(bb)) > 0) bo.write(bb, 0, n);
                    in.close();
                    String s = bo.toString("UTF-8");
                    if (s.startsWith("// ==UserScript==") && s.length() > 10000) sp.edit().putString("vpjs", s).apply();
                } catch (Exception e) { /* offline: keep the saved copy */ }
            }
        }).start();
    }

    // ---------------- UI ----------------
    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        // subtle top-bar gradient for depth instead of a flat dull fill
        GradientDrawable barBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF22222F, 0xFF16161F});
        bar.setBackground(barBg);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));

        TextView back = iconBtn("\u2039");
        back.setTextSize(28);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { goBack(); }
        });

        urlBox = new android.widget.AutoCompleteTextView(this);
        urlBox.setSingleLine(true);
        urlBox.setTextColor(Color.WHITE);
        urlBox.setHintTextColor(0xFF888888);
        urlBox.setHint("Search or type address");
        urlBox.setTextSize(15);
        urlBox.setSelectAllOnFocus(true);
        // URI input type disables suggestions; use plain text + no-suggestions flag so the custom dropdown works and the keyboard still behaves.
        urlBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // No full-screen keyboard editor (it hides the page and the address bar, e.g. in landscape)
        urlBox.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        urlBox.setBackground(null);
        urlBox.setPadding(dp(6), dp(8), dp(10), dp(8));
        setupUrlSuggestions();
        urlBox.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent e) {
                go(urlBox.getText().toString());
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                imm.hideSoftInputFromWindow(urlBox.getWindowToken(), 0);
                urlBox.clearFocus();
                return true;
            }
        });

        tabBtn = iconBtn("1");
        tabBtn.setTextSize(13);
        tabBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        GradientDrawable tb = new GradientDrawable();
        tb.setColor(0x00000000); tb.setStroke(dp(2), 0xFFCFCFE0); tb.setCornerRadius(dp(6));
        tabBtn.setBackground(tb);
        tabBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showTabs(); }
        });
        TextView menu = iconBtn("\u22EE");
        menu.setTextSize(24);
        menu.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showMenu(v); }
        });

        bar.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        // address pill: lock icon + url, Chrome-style rounded container
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF2B2B3A);
        gd.setCornerRadius(dp(22));
        gd.setStroke(dp(1), 0x1FFFFFFF);   // subtle rim so the pill reads as a raised element
        pill.setBackground(gd);
        pill.setPadding(dp(12), 0, dp(6), 0);
        lockIcon = new TextView(this);
        lockIcon.setText("🔒"); lockIcon.setTextSize(12); lockIcon.setTextColor(0xFF9AA0AA);
        pill.addView(lockIcon, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pill.addView(urlBox, new LinearLayout.LayoutParams(0, dp(42), 1f));
        bar.addView(pill, new LinearLayout.LayoutParams(0, dp(42), 1f));
        dlIcon = new FrameLayout(this);
        TextView dlI = iconBtn("\u2B07");
        dlI.setTextSize(20);
        dlI.setTextColor(0xFFFFC233);
        dlIcon.addView(dlI, new FrameLayout.LayoutParams(dp(40), dp(40)));
        dlBadge = new TextView(this);
        dlBadge.setTextColor(Color.WHITE);
        dlBadge.setTextSize(10);
        dlBadge.setGravity(Gravity.CENTER);
        GradientDrawable bd = new GradientDrawable();
        bd.setShape(GradientDrawable.OVAL);
        bd.setColor(0xFFE53935);
        dlBadge.setBackground(bd);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(18), dp(18));
        bl.gravity = Gravity.TOP | Gravity.END;
        bl.setMargins(0, dp(2), dp(1), 0);
        dlIcon.addView(dlBadge, bl);
        dlIcon.setVisibility(View.GONE);
        dlIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (cur != null) { cur.panelOpen = !cur.panelOpen; rebuildPanel(); } }
        });
        bar.addView(dlIcon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        bar.addView(tabBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        bar.addView(menu, new LinearLayout.LayoutParams(dp(36), dp(40)));

        findBar = new LinearLayout(this);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setBackgroundColor(0xFF262635);
        findBar.setVisibility(View.GONE);
        findBox = new EditText(this);
        findBox.setSingleLine(true);
        findBox.setTextColor(Color.WHITE);
        findBox.setHint("Find in page");
        findBox.setHintTextColor(0xFF888888);
        findBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { if (cur != null) { if (e.length() > 0) cur.wv.findAllAsync(e.toString()); else cur.wv.clearMatches(); } }
        });
        TextView fPrev = iconBtn("\u25B2"), fNext = iconBtn("\u25BC"), fClose = iconBtn("\u2715");
        fPrev.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (cur != null) cur.wv.findNext(false); } });
        fNext.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (cur != null) cur.wv.findNext(true); } });
        fClose.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { hideFind(); } });
        findBar.addView(findBox, new LinearLayout.LayoutParams(0, dp(44), 1f));
        findBar.addView(fPrev, new LinearLayout.LayoutParams(dp(44), dp(44)));
        findBar.addView(fNext, new LinearLayout.LayoutParams(dp(44), dp(44)));
        findBar.addView(fClose, new LinearLayout.LayoutParams(dp(44), dp(44)));

        pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setVisibility(View.INVISIBLE);

        dlPanel = new LinearLayout(this);
        dlPanel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable dpbg = new GradientDrawable();
        dpbg.setColor(0xFF262635);
        dpbg.setCornerRadius(dp(16));
        dpbg.setStroke(dp(1), 0x33FFFFFF);
        dlPanel.setBackground(dpbg);
        dlPanel.setElevation(dp(18));
        dlPanel.setVisibility(View.GONE);
        dlHead = new TextView(this);
        dlHead.setTextColor(0xFFFFC233);
        dlHead.setTextSize(14);
        dlHead.setTypeface(null, android.graphics.Typeface.BOLD);
        dlHead.setPadding(dp(16), dp(9), dp(16), dp(9));
        dlHead.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (cur != null) { cur.panelOpen = !cur.panelOpen; rebuildPanel(); } }
        });
        dlList = new LinearLayout(this);
        dlList.setOrientation(LinearLayout.VERTICAL);
        dlScroll = new android.widget.ScrollView(this) {
            @Override protected void onMeasure(int w, int h) { super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(dp(230), View.MeasureSpec.AT_MOST)); }
        };
        dlScroll.addView(dlList);
        dlPanel.addView(dlHead, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlPanel.addView(dlScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new FrameLayout(this);
        // A non-text view that can hold focus, so focus never falls to the address box (which would open the keyboard) on tab change.
        content.setFocusableInTouchMode(true);
        dlOverlay = dlPanel;
        main.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        main.addView(findBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        main.addView(pb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        main.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        FrameLayout.LayoutParams dol = new FrameLayout.LayoutParams((int) (getResources().getDisplayMetrics().widthPixels * 0.68f), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        dol.topMargin = dp(10); dol.rightMargin = dp(10);
        content.addView(dlPanel, dol);
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        // richer bar: a slightly lifted surface with a hairline top divider (drawn as a
        // layered background) so the buttons read as a real toolbar, not flat text.
        {
            android.graphics.drawable.GradientDrawable topLine = new android.graphics.drawable.GradientDrawable();
            topLine.setColor(0x14FFFFFF);
            android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
            fill.setColor(0xFF14141C);
            android.graphics.drawable.LayerDrawable bar = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{ topLine, fill });
            bar.setLayerInset(1, 0, dp(1), 0, 0);   // 1px divider shows at the very top
            navBar.setBackground(bar);
        }
        // clearer, heavier glyphs: bold chevrons, a filled house, a round refresh arrow
        String[] nl = {"\u276E", "\u276F", "\u2302", "\u21BB"};
        for (int ni = 0; ni < nl.length; ni++) {
            final int nid2 = ni;
            TextView nb = iconBtn(nl[ni]);
            nb.setTextSize(nid2 == 2 ? 26 : nid2 == 3 ? 26 : 22);
            nb.setTypeface(nb.getTypeface(), android.graphics.Typeface.BOLD);
            // touch feedback: a subtle rounded highlight when pressed
            android.graphics.drawable.StateListDrawable sld = new android.graphics.drawable.StateListDrawable();
            android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable();
            pressed.setColor(0x1AFFC233); pressed.setCornerRadius(dp(12));
            sld.addState(new int[]{ android.R.attr.state_pressed }, pressed);
            sld.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0x00000000));
            nb.setBackground(sld);
            nb.setTextColor(0xFFE8E8EE);                // brighter than before
            nb.setPadding(0, 0, 0, dp(2));
            nb.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (cur == null) return;
                    if (nid2 == 0) goBack();
                    else if (nid2 == 1) { if (cur.wv.canGoForward()) cur.wv.goForward(); else toast("No page to go forward to"); }
                    else if (nid2 == 2) cur.wv.loadUrl(HOME);
                    else doReload(cur);
                }
            });
            if (nid2 == 3) { // long-press Reload = rescue a stuck/frozen page (stop autoplay, unlock scroll, kill overlays)
                nb.setOnLongClickListener(new View.OnLongClickListener() {
                    public boolean onLongClick(View v) {
                        if (cur == null) return false;
                        if (customView != null) exitFullscreen();
                        cur.wv.evaluateJavascript("window.__vpUnstick&&window.__vpUnstick()", null);
                        toast("Unfroze page: autoplay stopped, scrolling restored");
                        return true;
                    }
                });
            }
            navBar.addView(nb, new LinearLayout.LayoutParams(0, dp(52), 1f));
        }
        main.addView(navBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(main, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));


        fsHost = new FrameLayout(this);
        fsHost.setBackgroundColor(Color.BLACK);
        fsHost.setVisibility(View.GONE);
        handle = new TextView(this);
        handle.setText("\u2303");
        handle.setTextColor(0xFFFFFFFF);
        handle.setTextSize(16);
        handle.setGravity(Gravity.CENTER);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(0x99000000);
        hb.setCornerRadius(dp(14));
        handle.setBackground(hb);
        handle.setVisibility(View.GONE);
        handle.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showChrome(); } });
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(dp(54), dp(26), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.bottomMargin = dp(12);
        root.addView(handle, hlp);
        root.addView(fsHost, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView iconBtn(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    // ---------------- tabs ----------------
    private Tab newTab(String url) { return newTab(url, false); }

    /** Start-up: bring back the saved tabs, but load only the one shown. The others load when you open them
        (loading up to 8 pages at once made the app slow to start and could leave the shown page blank). */
    private void restoreTabs(JSONArray saved) {
        Tab last = null;
        for (int i = 0; i < saved.length(); i++) {
            String u = saved.optString(i);
            if (u == null || u.isEmpty()) continue;
            Tab t = new Tab();
            t.wv = makeWebView(t);
            t.url = u; t.title = u; t.pendingUrl = u;
            tabs.add(t);
            last = t;
        }
        if (last == null) newTab(HOME); else select(last);
    }

    private Tab newTab(String url, boolean incognito) {
        Tab t = new Tab();
        t.incognito = incognito;
        t.wv = makeWebView(t);
        tabs.add(t);
        select(t);
        if (url != null) { t.navOkUntil = System.currentTimeMillis() + 8000; t.wv.loadUrl(upgrade(t, url)); }
        return t;
    }

    private boolean sameHostOtherScheme(String a, String b) {
        try { return Uri.parse(a).getHost() != null && Uri.parse(a).getHost().equals(Uri.parse(b).getHost()); } catch (Exception e) { return false; }
    }

    private String upgrade(Tab t, String u) {
        if (httpsUp && u.startsWith("http://")) {
            Uri p = Uri.parse(u);
            String h = p.getHost();
            if (h != null && !h.equals("localhost") && !h.matches("[0-9.:]+") && !h.endsWith(".local")) {
                t.fallback = u;
                return "https://" + u.substring(7);
            }
        }
        return u;
    }

    private void select(Tab t) {
        if (cur != null && cur.swipe != null && cur.swipe.getParent() == content) content.removeView(cur.swipe);
        cur = t;
        if (immersive) setReadMode(false); else if (bar != null && navBar != null) showChrome();
        if (t.swipe == null) {
            final Tab ft = t;
            t.swipe = new androidx.swiperefreshlayout.widget.SwipeRefreshLayout(this) {
                // Only allow pull-to-refresh when the WebView is really scrolled to the very top; otherwise let it scroll.
                @Override public boolean canChildScrollUp() {
                    return ft.wv != null && ft.wv.getScrollY() > 2;
                }
            };
            t.swipe.setColorSchemeColors(0xFFFFC233);
            // Require a longer pull so a normal upward swipe doesn't accidentally refresh.
            try { t.swipe.setDistanceToTriggerSync(dp(140)); } catch (Throwable e) {}
            t.swipe.setProgressBackgroundColorSchemeColor(0xFF1E1E2A);
            if (t.wv.getParent() != null) ((ViewGroup) t.wv.getParent()).removeView(t.wv);
            t.swipe.addView(t.wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            t.swipe.setOnRefreshListener(new androidx.swiperefreshlayout.widget.SwipeRefreshLayout.OnRefreshListener() {
                public void onRefresh() { doReload(ft); ui.postDelayed(new Runnable() { public void run() { if (ft.swipe != null) ft.swipe.setRefreshing(false); } }, 1200); }
            });
        }
        if (t.swipe.getParent() != null) ((ViewGroup) t.swipe.getParent()).removeView(t.swipe);
        content.addView(t.swipe, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (t.pendingUrl != null) { String pu = t.pendingUrl; t.pendingUrl = null; t.navOkUntil = System.currentTimeMillis() + 8000; t.wv.loadUrl(upgrade(t, pu)); }
        ((android.widget.AutoCompleteTextView) urlBox).setText(t.url.startsWith("file:") ? "" : t.url, false);
        setLock(t.url);
        bar.setBackgroundColor(t.incognito ? 0xFF241A33 : 0xFF16161F);
        tabBtn.setText(String.valueOf(tabs.size()));
        pb.setVisibility(View.INVISIBLE);
        refreshBadge();
        // Changing tab must not pop the keyboard: take focus off the address box and give it to the page, then hide the keyboard.
        try {
            urlBox.clearFocus();
            if (t.swipe != null) { t.swipe.setFocusableInTouchMode(true); t.swipe.requestFocus(); }
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
        } catch (Throwable e) { /* ignore */ }
    }

    private void closeTab(Tab t) {
        if (!tabs.remove(t)) return;   // already closed (e.g. a pop-up blocked twice)
        boolean wasCur = t == cur;
        // take the closed tab's pull-to-refresh wrapper off the screen too (it used to stay behind when the last tab closed)
        if (t.swipe != null && t.swipe.getParent() != null) ((ViewGroup) t.swipe.getParent()).removeView(t.swipe);
        if (wasCur) cur = null;
        if (t.wv.getParent() != null) ((ViewGroup) t.wv.getParent()).removeView(t.wv);
        t.wv.destroy();
        if (t.incognito) cleanupPrivate();
        if (tabs.isEmpty()) newTab(HOME);
        else if (wasCur) select(tabs.get(tabs.size() - 1));
        else tabBtn.setText(String.valueOf(tabs.size()));   // a background tab closed: stay on the tab you are reading
    }

    /** Capture a small thumbnail of a tab's current page for the tab switcher. */
    private android.graphics.Bitmap tabThumb(Tab t, int w, int h) {
        try {
            if (t.wv == null || t.wv.getWidth() == 0) return null;
            android.graphics.Bitmap full = android.graphics.Bitmap.createBitmap(t.wv.getWidth(), Math.min(t.wv.getHeight(), t.wv.getWidth() * h / Math.max(1, w)), android.graphics.Bitmap.Config.RGB_565);
            android.graphics.Canvas c = new android.graphics.Canvas(full);
            c.drawColor(Color.WHITE);
            t.wv.draw(c);
            android.graphics.Bitmap sc = android.graphics.Bitmap.createScaledBitmap(full, w, h, true);
            if (sc != full) full.recycle();
            return sc;
        } catch (Throwable e) { return null; }
    }

    /** Chrome-style grid tab switcher: 2-column thumbnail cards, each with a close \u2715; a New-tab bar at the bottom. */
    private void showTabs() {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout rootL = new LinearLayout(this);
        rootL.setOrientation(LinearLayout.VERTICAL);
        rootL.setBackgroundColor(0xFF0D0D14);

        // header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(18), dp(16), dp(18), dp(14));
        TextView ht = new TextView(this);
        ht.setText(tabs.size() + (tabs.size() == 1 ? " tab" : " tabs"));
        ht.setTextColor(Color.WHITE); ht.setTextSize(20);
        ht.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(ht, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView done = new TextView(this);
        done.setText("Done"); done.setTextColor(0xFFFFC233); done.setTextSize(16);
        done.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        done.setPadding(dp(12), dp(8), dp(4), dp(8));
        done.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { dlg.dismiss(); } });
        head.addView(done);
        rootL.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // scrollable 2-column grid
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(10), 0, dp(10), dp(90));
        int tw = (getResources().getDisplayMetrics().widthPixels - dp(40)) / 2;
        int th = tw * 5 / 4;
        for (int i = 0; i < tabs.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < i + 2 && j < tabs.size(); j++) {
                final Tab t = tabs.get(j);
                FrameLayout card = new FrameLayout(this);
                android.graphics.drawable.GradientDrawable cg = new android.graphics.drawable.GradientDrawable();
                cg.setColor(0xFF1E1E2A); cg.setCornerRadius(dp(14));
                if (t == cur) { cg.setStroke(dp(2), 0xFFFFC233); }
                card.setBackground(cg);
                LinearLayout cc = new LinearLayout(this); cc.setOrientation(LinearLayout.VERTICAL);
                // title row
                LinearLayout tr = new LinearLayout(this); tr.setOrientation(LinearLayout.HORIZONTAL);
                tr.setGravity(Gravity.CENTER_VERTICAL); tr.setPadding(dp(10), dp(8), dp(6), dp(6));
                TextView tt = new TextView(this);
                tt.setText(t.title == null || t.title.isEmpty() ? (t.url == null ? "New tab" : t.url) : t.title);
                tt.setTextColor(0xFFDDDDE2); tt.setTextSize(12); tt.setSingleLine(true);
                tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tr.addView(tt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView x = new TextView(this);
                x.setText("\u2715"); x.setTextColor(0xFF9A9AA6); x.setTextSize(15);
                x.setPadding(dp(6), dp(2), dp(8), dp(4));
                final android.app.Dialog fd = dlg;
                final FrameLayout cardRef = card;
                x.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    // Remove this card in place (smooth) instead of rebuilding the whole grid.
                    closeTab(t);
                    if (tabs.isEmpty()) { fd.dismiss(); return; }
                    cardRef.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(140)
                        .withEndAction(new Runnable() { public void run() { try { ((ViewGroup) cardRef.getParent()).removeView(cardRef); } catch (Throwable e) {} ht.setText(tabs.size() + (tabs.size() == 1 ? " tab" : " tabs")); } }).start();
                } });
                tr.addView(x);
                cc.addView(tr);
                // thumbnail
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setScaleType(android.widget.ImageView.ScaleType.FIT_START);
                iv.setBackgroundColor(0xFF000000);
                android.graphics.Bitmap bm = tabThumb(t, tw, th);
                if (bm != null) iv.setImageBitmap(bm);
                cc.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, th));
                card.addView(cc);
                android.util.TypedValue tvc = new android.util.TypedValue();
                getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvc, true);
                card.setForeground(getResources().getDrawable(tvc.resourceId, getTheme()));
                card.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { select(t); dlg.dismiss(); } });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(tw, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.setMargins(dp(5), dp(5), dp(5), dp(5));
                row.addView(card, clp);
            }
            grid.addView(row);
        }
        sv.addView(grid);
        rootL.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // bottom new-tab bar
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        bottom.setBackgroundColor(0xFF16161F);
        bottom.setPadding(dp(16), dp(14), dp(16), dp(16));
        TextView nt = new TextView(this);
        nt.setText("+  New tab"); nt.setTextColor(Color.WHITE); nt.setTextSize(16);
        nt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        android.graphics.drawable.GradientDrawable ntb = new android.graphics.drawable.GradientDrawable();
        ntb.setColor(0xFFFFC233); ntb.setCornerRadius(dp(24));
        nt.setBackground(ntb); nt.setGravity(Gravity.CENTER);
        nt.setTextColor(0xFF1A1405);
        nt.setPadding(dp(28), dp(12), dp(28), dp(12));
        nt.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { newTab(HOME); dlg.dismiss(); } });
        bottom.addView(nt);
        TextView inc = new TextView(this);
        inc.setText("Private"); inc.setTextColor(0xFFBBBBC4); inc.setTextSize(15);
        inc.setPadding(dp(20), dp(12), dp(10), dp(12));
        inc.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { newTab(HOME, true); toast("Private tab: no history saved"); dlg.dismiss(); } });
        bottom.addView(inc);
        rootL.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dlg.setContentView(rootL);
        dlg.show();
    }

    // ---------------- WebView ----------------
    private WebView makeWebView(final Tab t) {
        WebView w = new WebView(this);
        w.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, android.view.MotionEvent e) {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN || e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                    // A genuine finger touch also authorizes the navigation it triggers, so a real tap -> redirect is never
                    // mistaken for an ad redirect (this is what blocked some sites' own age-check / consent hops).
                    t.lastTap = System.currentTimeMillis();
                    t.lastRealTap = System.currentTimeMillis();
                    if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) t.tapChainUntil = System.currentTimeMillis() + 10000;
                }
                return false;
            }
        });
        w.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            public void onScrollChange(View v, int x, int y, int ox, int oy) {
                if (barsHidden && oy - y > dp(14)) showChrome();
                if (t.swipe != null) t.swipe.setEnabled(pullRef && y == 0 && !t.swipeOff);
            }
        });
        if (t.incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try { WebViewCompat.setProfile(w, "incognito"); } catch (Throwable e) { /* shared storage */ }
        }
        WebSettings s = w.getSettings();
        s.setTextZoom(textZoom);
        s.setCacheMode(saver ? WebSettings.LOAD_CACHE_ELSE_NETWORK : WebSettings.LOAD_DEFAULT);
        applyDark(s);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // Autoplay OFF by default: videos wait for your tap (setting "autoplay" flips this).
        s.setMediaPlaybackRequiresUserGesture(!sp.getBoolean("autoplay", false));
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        // Fit pages to the screen width. wideViewPort=true makes WebView honour
        // the page's viewport meta; vp-core.js forces that meta to
        // width=device-width on every page (phone mode), so the page lays out at
        // exactly screen width - full width, no shrink, no blank strip.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setGeolocationEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(uaFor(uaMode));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        // --- smoothness / speed (helps every tier) ---
        // Render a bit beyond the visible area so fast scrolling doesn't flash blank.
        try { w.getSettings().setOffscreenPreRaster(true); } catch (Throwable e) {}
        // No forced hardware layer: the WebView already draws with the GPU, and an extra layer copies every frame
        // into an off-screen buffer, which is what made long pages stutter while scrolling.
        try { w.getSettings().setEnableSmoothTransition(true); } catch (Throwable e) {}
        // Let the page tell the engine which hosts to pre-connect to (faster loads).
        w.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        w.addJavascriptInterface(new Bridge(t), "VPApp");

        if (scripts && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            t.sh = WebViewCompat.addDocumentStartJavaScript(w, injected, Collections.singleton("*"));
        }

        w.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                final String u = r.getUrl().toString();
                if (u.startsWith("https://appassets.androidplatform.net/")) {
                    java.util.regex.Matcher pm = java.util.regex.Pattern.compile("/assets/pdfjs/doc-([0-9a-f]+)\\.pdf$").matcher(r.getUrl().getPath());
                    if (pm.find()) {
                        String real = pdfProxy.get(pm.group(1));
                        if (real != null) return fetchPdf(real, t.url, v.getSettings().getUserAgentString());
                    }
                    return assetLoader.shouldInterceptRequest(r.getUrl());
                }
                // Is this request for an image/media resource? (so the blocker stays lenient
                // on a site's own content CDN and never breaks thumbnails/images.)
                boolean imgReq = false;
                try {
                    java.util.Map<String, String> hdr = r.getRequestHeaders();
                    String acc = hdr != null ? hdr.get("Accept") : null;
                    if (acc == null && hdr != null) acc = hdr.get("accept");   // header map can be case-sensitive
                    // images/media/stylesheet requests are page CONTENT - treat leniently so
                    // the soft blocklists never break thumbnails/video (Accept header is the
                    // reliable signal; extensions miss extension-less CDN thumbnail URLs)
                    if (acc != null) { String la = acc.toLowerCase();
                        if (la.startsWith("image/") || la.contains("image/") || la.startsWith("video/") || la.startsWith("audio/") || la.contains("text/css")) imgReq = true; }
                    else { String lu = u.toLowerCase(); int qx = lu.indexOf('?'); if (qx > 0) lu = lu.substring(0, qx);
                           if (lu.matches(".*\\.(jpe?g|png|gif|webp|avif|bmp|svg|ico)$")) imgReq = true; }
                } catch (Throwable e) {}
                final boolean adFile = ab(t) && AdBlock.blocked(u, t.url, imgReq);
                if (!r.isForMainFrame() && t.url != null && !adFile) noteOrigin(t.url, u);
                if (adFile) {
                    try { Diag.blockedOn(t.url, u); } catch (Throwable e) {}   // record what we blocked, per page, for diagnosis
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
                // NOTE: Data Saver used to BLANK every image/font here, which broke photos
                // on every site (and looked like an ad-blocker bug). That was wrong - a
                // saver that shows no images is just broken. Saver now keeps only the
                // harmless savings (cache-first + lower video quality via AutoQuality);
                // images and fonts always load. Left disabled intentionally.
                if (!r.isForMainFrame() && !u.contains("googlevideo.com") && u.toLowerCase().matches("^[^?#]*\\.m3u8(\\?.*)?$")) {
                    String before = AutoQuality.lastInfo;
                    WebResourceResponse q = AutoQuality.handle(MainActivity.this, r, saver);
                    if (q != null) {
                        final String info = AutoQuality.lastInfo;
                        if (!info.equals(before) && !info.isEmpty()) ui.post(new Runnable() { public void run() { toast("Quality: " + info); } });
                        ui.post(new Runnable() { public void run() { addMedia(t, u); } });
                        return q;
                    }
                }
                if (MEDIA.matcher(u).matches() && !u.contains("googlevideo.com")) {
                    ui.post(new Runnable() { public void run() { addMedia(t, u); } });
                }
                return null;
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sc = r.getUrl().getScheme();
                // Safe-browsing: warn before loading a known phishing/scam/malware-pattern host (when protection is on).
                if (r.isForMainFrame() && ("http".equals(sc) || "https".equals(sc)) && sp.getBoolean("safebrowse", true) && Security.isDangerousHost(r.getUrl().toString())) {
                    final String bad = r.getUrl().toString();
                    if (!bad.equals(sp.getString("safebrowse_skip", ""))) {
                        ui.post(new Runnable() { public void run() { warnDanger(bad); } });
                        return true;
                    }
                    sp.edit().remove("safebrowse_skip").apply(); // one-time pass used
                }
                // Google/Microsoft/Apple block sign-in inside WebViews. Primary fix: present a clean Chrome UA on the auth
                // host so the in-app WebView is accepted (no other browser needed). We let the navigation proceed here;
                // the UA swap happens in onPageStarted. Custom Tab is only a manual fallback (menu) if a site still refuses.
                // Redirect guard: block a main-frame jump to a different site that wasn't driven by a real, recent tap
                // (idle redirects, refresh redirects, tap-hijack pop-unders). Only when the blocker is on.
                boolean ownPage = own(t.url);   // the app's own home / manga / finder pages are trusted
                if (ownPage && r.isForMainFrame()) t.navOkUntil = System.currentTimeMillis() + 8000;
                if (ab(t) && !ownPage && r.isForMainFrame() && ("http".equals(sc) || "https".equals(sc))) {
                    try {
                        String full = r.getUrl().toString();
                        String dest = r.getUrl().getHost();
                        boolean adHost = AdBlock.blockedHost(full), sketchy = AdBlock.sketchyHost(full);
                        // A page-opened (window.open) tab whose first stop is an ad / throwaway host is a pop-under: kill the tab.
                        if (t.opened && t.firstNav && (adHost || sketchy)) {
                            final Tab dead = t;
                            Diag.bump("popups_blocked");
                            ui.post(new Runnable() { public void run() { closeTab(dead); } });   // silent
                            return true;
                        }
                        long since = System.currentTimeMillis() - t.lastRealTap;
                        boolean recentTap = since >= 0 && since < 1200;
                        boolean crossSite = t.pageHost != null && dest != null && !reg(dest).equals(reg(t.pageHost));
                        // Allow legitimate sign-in / OAuth / SSO hops: these are cross-site redirects with no tap, but to a known
                        // auth host (Google, Cloudflare, GitHub, Okta, Auth0...) or coming back from one. Only AD/sketchy hosts are blocked here.
                        boolean authHop = isAuthHost(dest == null ? "" : dest.toLowerCase())
                            || (t.pageHost != null && isAuthHost(t.pageHost.toLowerCase()))
                            || (dest != null && (dest.endsWith(".cloudflareaccess.com") || dest.contains("oauth") || dest.contains("/sso") || dest.contains("saml")));
                        // Block only when it's an ad/sketchy host, OR a cross-site jump that is NOT a login hop and had no real tap.
                        // A navigation the user started (tap / address bar) may be followed by its own site hops for a few seconds
                        // (age check, geo/consent gate, country mirror). Don't require Android to flag it as a "redirect" — many
                        // of these come through as fresh top-level loads. Ad/sketchy hosts are still handled by adHost/sketchy below.
                        boolean chain = System.currentTimeMillis() < t.navOkUntil || System.currentTimeMillis() < t.tapChainUntil;
                        // A server redirect (HTTP 3xx) is the site the user is on sending them on, e.g. after a login form:
                        // allow it unless it goes to an ad / throwaway host.
                        boolean serverHop = r.isRedirect() && !adHost && !sketchy;
                        authHop = authHop || looksLikeLogin(dest, full);
                        // NOTE: do NOT set navOkUntil from a tap here. navOkUntil means "the user
                        // explicitly navigated" (address bar / opened link) and excuses a jump to a
                        // sketchy/cheap-TLD host. A tap must not grant that, or a pop-under that rides
                        // the tap would be allowed. Taps already set tapChainUntil for same-site hops.
                        // A throwaway-TLD host only counts against a jump to ANOTHER site: browsing inside a .top/.fun site is normal.
                        // A cross-site jump to a sketchy/ad host is blocked even right after a tap -
                        // pop-under ads hijack your tap to open a junk domain (e.g. *.qpon), which a
                        // legit site never does. Tap only excuses jumps to NORMAL hosts.
                        // ad host: always block cross-site. weird/sketchy TLD: block even during the
                        // tap chain (pop-unders ride your tap), unless YOU explicitly navigated there
                        // via the address bar / an opened URL (navOkUntil) - a legit tap goes to a
                        // normal domain, never a fake-TLD ad host like *.qpon.
                        boolean explicitNav = System.currentTimeMillis() < t.navOkUntil;
                        boolean sketchyJump = crossSite && !serverHop && !authHop
                            && (adHost || (sketchy && !explicitNav));
                        boolean block = (adHost && (AdBlock.builtInBlockedHost(full) || !recentTap))
                            || sketchyJump
                            || (crossSite && !serverHop && !authHop && !recentTap && !(chain && !sketchy));
                        // Never block a Cloudflare challenge/verify navigation, or any nav while a
                        // challenge is running on this tab - that was looping the whole site.
                        boolean cfNav = t.cf || full.contains("/cdn-cgi/") || dest.endsWith("cloudflare.com");
                        if (block && !cfNav && t.pageHost != null) {
                            Diag.bump("redirects_blocked");   // silent — counted in Diagnostics, no toast
                            AdBlock.learn(full);              // LEARN this ad/redirect domain -> blocked on sight next time
                            return true;
                        }
                    } catch (Throwable ig) {}
                }
                if (r.isForMainFrame() && "http".equals(sc)) {
                    String up = upgrade(t, r.getUrl().toString());
                    if (!up.equals(r.getUrl().toString())) { v.loadUrl(up); return true; }
                }
                if (r.isForMainFrame() && ("http".equals(sc) || "https".equals(sc) || "file".equals(sc)) && isPdf(r.getUrl().toString())) {
                    v.loadUrl(pdfViewer(r.getUrl().toString())); return true;
                }
                if ("http".equals(sc) || "https".equals(sc) || "file".equals(sc) || "about".equals(sc) || "data".equals(sc) || "blob".equals(sc)) return false;
                return openExternal(v, r.getUrl().toString(), sc);
            }

            @Override public void onPageStarted(WebView v, String u, Bitmap f) {
                // Keep the REAL site URL. The built-in "Can't open this page" error is a
                // data: page - if we stored that as t.url, every refresh would reload the
                // error page instead of retrying the real site. So skip the URL update for
                // data: pages, but still run the rest of the page-start cleanup below.
                if (u == null || !u.startsWith("data:")) t.url = u;
                // Clear the per-page tunnel-retry guard when a genuinely new page begins
                // (not the data: error page, not the tunnel retry which fires within ~4s).
                if (u != null && u.startsWith("http") && System.currentTimeMillis() - t.profTs > 6000) { t.tunnelRetried = false; t.netRetried = false; t.loaded = false; t.healthLatched = false; }
                if (u != null && u.startsWith("http")) maybeAutoTunnel(u);   // auto-tunnel for ISP-blocked sites
                t.swipeOff = false;
                if (t.swipe != null) t.swipe.setEnabled(true);
                if (u != null && !u.startsWith("http")) t.pageHost = null;   // own page / file: no "previous site" for the redirect guard
                try { t.adOff = adAllowed(Uri.parse(u).getHost()); } catch (Throwable e) { t.adOff = false; }   // per-site ad-blocker allowance
                // Apply the site's remembered loading profile (auto-tuned earlier). On a new
                // host, start at profile 0 (full features) and let the health ladder climb.
                if (u != null && u.startsWith("http")) {
                    int saved = AdBlock.profileOf(u);
                    // A stored Tunnel profile (4) must NOT auto-connect the tunnel on every visit -
                    // that was the atovio.in bounce. Cap a remembered profile at Clean (2); the
                    // tunnel only ever comes from a real connection reset, not from a saved profile.
                    if (saved > 2) saved = 2;
                    if (saved > 0 || t.profile < 0) applyProfile(t, saved);
                    t.probing = false;
                }
                // Always-relaxed sites (e.g. wtr-lab) must behave EXACTLY like Clean mode. Clean
                // mode works by REMOVING the document-start script entirely (not by a late flag),
                // so do the same here: if this URL is relaxed and the script is still attached,
                // remove it and reload once so the page loads with NO injected scripts at all.
                try {
                    // Scripts-off sites (e.g. wtr-lab): remove the DOM script bundle like Clean
                    // mode does - but DON'T relax the ad-blocker, so ads are still blocked and the
                    // chapter text (which our scripts were hiding) shows.
                    boolean scriptsOff = u != null && u.startsWith("http") && AdBlock.scriptsOff(u);
                    boolean relax = u != null && u.startsWith("http") && AdBlock.isRelaxed(u);
                    if ((scriptsOff || relax) && t.sh != null) {
                        t.sh.remove(); t.sh = null;              // same as Clean mode: stop injecting the bundle
                        final WebView rv = v;
                        ui.post(new Runnable() { public void run() { try { if (cur != null && cur.wv == rv) rv.reload(); } catch (Throwable e) {} } });
                        return;                                   // this load still had scripts; the reload won't
                    }
                    // Left such a site: restore injection for normal sites if it was removed.
                    if (!scriptsOff && !relax && !t.clean && t.sh == null && scripts
                        && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        t.sh = WebViewCompat.addDocumentStartJavaScript(v, injected, Collections.singleton("*"));
                    }
                    // Belt-and-suspenders flag for anything still reading it.
                    if (u != null && u.startsWith("http") && (t.clean || relax || scriptsOff))
                        v.evaluateJavascript("window.__vpSkip=true;window.__vpProbe=true;", null);
                    // scriptsOff sites: the blocker kills the ad's network request, but the site's
                    // own EMPTY ad-slot box still reserves space. Collapse ONLY empty ad slots -
                    // never anything containing real text, so the chapter is untouched.
                    if (scriptsOff) t.collapseAdSlots = true;
                } catch (Throwable e) {}
                t.loadStart = System.currentTimeMillis();
                // Present a clean Chrome UA on sign-in hosts so Google/Microsoft accept the in-app WebView (no other browser needed).
                try {
                    String h0 = Uri.parse(u).getHost();
                    String want;
                    if (h0 != null && isAuthHost(h0.toLowerCase())) want = authUa;
                    // Local camera/DVR/router IP and the user hasn't forced an identity for this tab → pretend to be old Chrome 44 so XMEye-type pages work.
                    else if (t.uaMode < 0 && isLocalHost(h0)) want = camUa;
                    else want = uaFor(t.uaMode >= 0 ? t.uaMode : uaMode);
                    if (!want.equals(v.getSettings().getUserAgentString())) v.getSettings().setUserAgentString(want);
                } catch (Throwable ig) {}
                // A pop-under tab whose first page is an ad / throwaway host: close it on sight.
                if (ab(t) && t.opened && t.firstNav && u != null && u.startsWith("http") && (AdBlock.blockedHost(u) || AdBlock.sketchyHost(u))) {
                    final Tab dead = t;
                    Diag.bump("popups_blocked");
                    AdBlock.learn(u);   // learn this popunder domain
                    try { v.stopLoading(); } catch (Throwable ig) {}
                    ui.post(new Runnable() { public void run() { closeTab(dead); } });
                    return;
                }
                t.firstNav = false;
                // Record the host the user legitimately landed on (first load, a recent tap, or an in-app load like the address bar / reload).
                try {
                    String h = Uri.parse(u).getHost();
                    if (h != null && u.startsWith("http")) {
                        long since = System.currentTimeMillis() - t.lastTap;
                        if (t.pageHost == null || (since >= 0 && since < 1500) || reg(h).equals(t.pageHost == null ? "" : reg(t.pageHost))) t.pageHost = h;
                    }
                } catch (Throwable ig) {}
                if (t.altScheme != null && !u.equals(t.altScheme) && !sameHostOtherScheme(u, t.altScheme)) t.altScheme = null;
                if (u.startsWith("http")) Diag.bump("pages_opened");
                if (t == cur && immersive) setReadMode(false);
                else if (t == cur) showChrome();
                t.media.clear();
                t.entries.clear(); t.covered.clear(); t.gen++; t.pending = 0; t.panelOpen = false; t.autoShown = false;
                if (t == cur) {
                    // Show the real site in the address bar - never a file:/data: page.
                    String show = (u.startsWith("file:") || u.startsWith("data:")) ? (t.url != null && t.url.startsWith("http") ? t.url : "") : u;
                    ((android.widget.AutoCompleteTextView) urlBox).setText(show, false);
                    setLock(u);
                    refreshBadge();
                }
            }

            @Override public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (!r.isForMainFrame()) return;
                Diag.log("PAGE_ERROR", String.valueOf(e.getDescription()) + " :: " + r.getUrl());
                String d0 = String.valueOf(e.getDescription());
                // NETWORK_CHANGED = a transient wifi<->mobile blip, NOT a real failure. If the
                // page already has content (you're reading it), do NOTHING - never reload, never
                // show an error page. That was the Clean-mode "refreshes again and again" loop.
                if (d0.contains("NETWORK_CHANGED")) {
                    if (t.loaded) return;                       // already showing content: leave it
                    if (!t.netRetried) {                         // blank page: one quiet retry after the blip
                        t.netRetried = true;
                        final String ru = r.getUrl().toString();
                        ui.postDelayed(new Runnable() { public void run() {
                            if (cur != null && cur.wv == v) v.loadUrl(ru);
                        } }, 1500);
                    }
                    return;
                }
                try { String eh = Uri.parse(r.getUrl().toString()).getHost(); Diag.issue(MainActivity.this, "PAGE-FAIL", eh == null ? "" : eh, "didn't load: " + e.getDescription()); } catch (Exception ex) {}
                if (t.fallback != null && r.getUrl().toString().startsWith("https://")) {
                    String fb = t.fallback;
                    t.fallback = null;
                    v.loadUrl(fb);
                    return;
                }
                if (t.altScheme != null && r.isForMainFrame()) {
                    String alt = t.altScheme;
                    t.altScheme = null;
                    if (!alt.equals(r.getUrl().toString())) { v.loadUrl(alt); return; }
                }
                String fu = r.getUrl().toString();
                // --- ISP reset/timeout recovery: learn the host and retry THROUGH the tunnel once ---
                String desc = String.valueOf(e.getDescription());
                // ONLY a hard TCP reset/refusal is the ISP-block signature. NETWORK_CHANGED
                // (wifi<->mobile switch), TIMED_OUT and plain slowness are NOT blocks - those
                // sites (e.g. wtr-lab.com) open fine normally and must never be tunneled.
                boolean resetLike = desc.contains("CONNECTION_RESET") || desc.contains("CONNECTION_REFUSED")
                                 || desc.contains("CONNECTION_CLOSED");
                boolean lan = fu.contains("://192.168.") || fu.contains("://10.") || fu.contains("://127.");
                // Learn a host as blocked only if it resets REPEATEDLY, not on a one-off reset.
                // And only auto-tunnel on retry if it's an already-known geo-blocked site.
                if (resetLike && fu.startsWith("https") && !lan && sp.getBoolean("autotunnel", true)) {
                    try {
                        String eh = Uri.parse(fu).getHost();
                        boolean known = isGeoBlocked(fu);
                        int strikes = noteReset(eh);       // count resets for this host
                        if (!t.tunnelRetried && (known || strikes >= 3)) {   // 3 resets = really blocked
                            t.tunnelRetried = true;
                            if (strikes >= 3) rememberBlocked(eh);   // persist only proven blocks
                            if (!WarpTunnel.isUp(MainActivity.this)) {
                                toast("Network blocked this site — switching to the Secure tunnel…");
                                toggleTunnel(true);
                                final String retry = fu;
                                ui.postDelayed(new Runnable() { public void run() {
                                    if (cur != null && cur.wv == v && WarpTunnel.isUp(MainActivity.this)) v.loadUrl(retry);
                                } }, 3800);
                                return;                    // don't paint the error page; the retry will replace it
                            } else {
                                v.loadUrl(fu); return;     // tunnel already up: one clean retry
                            }
                        }
                    } catch (Throwable ex) {}
                }
                String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='background:#111;color:#eee;font-family:sans-serif;padding:28px'>"
                    + "<h2>Can't open this page</h2><p style='color:#f88'>" + android.text.TextUtils.htmlEncode(String.valueOf(e.getDescription())) + "</p>"
                    + "<p style='color:#999;word-break:break-all'>" + android.text.TextUtils.htmlEncode(fu) + "</p>"
                    + "<p><a style='color:#8ab4ff' href='" + android.text.TextUtils.htmlEncode(fu) + "'>Try again</a></p>"
                    + "<p style='color:#777;font-size:13px'>net::ERR_NAME_NOT_RESOLVED = the address was not found (no internet, or the network blocks it). ERR_CONNECTION_TIMED_OUT = too slow or blocked.</p></body></html>";
                v.loadDataWithBaseURL(fu, html, "text/html", "utf-8", fu);
            }

            // The WebView's renderer process died (heavy page out-of-memory, a page crash,
            // or Android reclaiming memory). WITHOUT handling this, Android crashes the WHOLE
            // app. Instead: recover the tab gracefully so the app keeps running.
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                try {
                    boolean crashed = d != null && d.didCrash();
                    Tab dead = null;
                    for (Tab tb : tabs) { if (tb.wv == v) { dead = tb; break; } }
                    final String last = dead != null ? dead.url : null;
                    Diag.log("RENDERER_GONE", (crashed ? "crash" : "killed-for-memory") + " :: " + (last == null ? "?" : last));
                    // the dead WebView can never be reused - detach and destroy it
                    try { if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v); } catch (Throwable e) {}
                    try { v.destroy(); } catch (Throwable e) {}
                    if (dead != null) {
                        final Tab ft = dead;
                        ui.post(new Runnable() { public void run() {
                            try {
                                ft.wv = makeWebView(ft);                       // fresh WebView for this tab
                                ft.sh = null;                                  // its doc-start script handle is gone with the old wv
                                if (ft == cur) select(ft);                     // re-attach to the view container
                                String go = (last != null && last.startsWith("http")) ? last : HOME;
                                ft.navOkUntil = System.currentTimeMillis() + 8000;
                                ft.wv.loadUrl(go);
                                toast("Page used too much memory — reloaded it");
                            } catch (Throwable e) {}
                        } });
                    }
                    return true;   // TRUE = we handled it; do NOT crash the app
                } catch (Throwable e) { return true; }
            }

            @Override public void onReceivedHttpAuthRequest(final WebView v, final android.webkit.HttpAuthHandler h, final String host, final String realm) {
                // HTTP Basic/Digest auth (router admin pages, some NVR web UIs, intranet).
                // Reuse saved creds once; otherwise ask with a native username/password box.
                String[] saved = v.getHttpAuthUsernamePassword(host, realm);
                if (h.useHttpAuthUsernamePassword() && saved != null && saved[0] != null) {
                    h.proceed(saved[0], saved[1]); return;
                }
                LinearLayout box = new LinearLayout(MainActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                int pad = dp(18);
                box.setPadding(pad, pad/2, pad, 0);
                final EditText un = new EditText(MainActivity.this); un.setHint("Username");
                un.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
                final EditText pw = new EditText(MainActivity.this); pw.setHint("Password");
                pw.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
                box.addView(un); box.addView(pw);
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Sign in")
                    .setMessage(host + (realm != null && realm.length() > 0 ? "  •  " + realm : ""))
                    .setView(box)
                    .setPositiveButton("Sign in", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w2) {
                            String u = un.getText().toString(), p = pw.getText().toString();
                            v.setHttpAuthUsernamePassword(host, realm, u, p);
                            h.proceed(u, p);
                        }
                    })
                    .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w2) { h.cancel(); }
                    })
                    .setOnCancelListener(new DialogInterface.OnCancelListener() {
                        public void onCancel(DialogInterface d) { h.cancel(); }
                    }).show();
            }

            @Override public void onReceivedSslError(WebView v, android.webkit.SslErrorHandler h, android.net.http.SslError e) {
                h.cancel();
                toast("Security certificate problem on this site");
            }

            @Override public void onPageFinished(WebView v, String u) {
                if (u != null && u.startsWith("http")) t.loaded = true;   // has real content now
                // Collapse empty ad-slot boxes on scripts-off sites (wtr-lab). Runs twice as the
                // page settles. Hides ONLY ad-marked boxes that hold no real text, so the chapter
                // text is never touched. Pure CSS/geometry - no page scripts re-enabled.
                if (t.collapseAdSlots) {
                    final String js =
                        "(function(){try{function clamp(e){try{e.style.setProperty('display','none','important');}catch(x){}}" +
                        "function emptyish(e){var t=(e.innerText||'').replace(/\\s+/g,'').length;return t<3;}" +
                        "function go(){try{" +
                        // 1) Known ad-slot selectors (various providers).
                        "var sel='ins.adsbygoogle,[id^=google_ads],[id*=_ad_],[id*=-ad-],[class*=adslot],[class*=ad-slot],[class*=ad-container],[class*=ad_container],[class*=adsbygoogle],[class*=adsbox],[class*=ad-wrap],[class*=ad-unit],[data-ad-slot],[data-ad-client],[data-ad],[aria-label*=Advert],iframe[src*=ads],iframe[id^=aswift],iframe[id^=google_ads]';" +
                        "var els=document.querySelectorAll(sel);for(var i=0;i<els.length;i++){var e=els[i];var r=e.getBoundingClientRect();if(emptyish(e)&&r.height>30){clamp(e);var p=e.parentElement;if(p&&emptyish(p)){var pr=p.getBoundingClientRect();if(pr.height>30&&pr.height<760)clamp(p);}}}" +
                        // 2) wtr-lab style: an empty box with an 'AD' badge, or a 'Report it here /
                        //    Problematic ad' notice. Find that text, collapse its empty ad sibling.
                        "var all=document.querySelectorAll('div,section,aside');for(var j=0;j<all.length;j++){var el=all[j];" +
                        "var tx=(el.innerText||'').trim();" +
                        "if(/^(ad|advertisement)$/i.test(tx)){ // a lone 'AD' label\n" +
                        "var box=el.parentElement;if(box){var br=box.getBoundingClientRect();if(br.height>60&&(box.innerText||'').replace(/\\s+/g,'').length<40)clamp(box);}}" +
                        "if(/problematic ad|report it here/i.test(tx)&&tx.length<80){ // the report-ad notice\n" +
                        "var sib=el.previousElementSibling;if(sib){var sr=sib.getBoundingClientRect();if(sr.height>60&&emptyish(sib))clamp(sib);}clamp(el);}}" +
                        "}catch(e){}}go();setTimeout(go,1000);setTimeout(go,2500);setTimeout(go,5000);}catch(e){}})();";
                    try { v.evaluateJavascript(js, null); } catch (Throwable e) {}
                }
                if (u.startsWith("http") && t.loadStart > 0) { long ms = System.currentTimeMillis() - t.loadStart; if (ms > 8000) { Diag.log("SLOW_PAGE", ms + "ms :: " + u); try { String sh = Uri.parse(u).getHost(); Diag.issue(MainActivity.this, "SLOW", sh == null ? "" : sh, (ms/1000) + "s to load"); } catch (Exception e) {} } }
                String ti = v.getTitle();
                t.title = (ti == null || ti.isEmpty()) ? u : ti;
                t.fallback = null;
                if (!t.incognito && u.startsWith("http")) Store.addHistory(sp, t.title, u);
                if (u.startsWith("http")) ui.postDelayed(new Runnable() { public void run() { if (t == cur) fitZoom(t, 0); } }, 900);
                if (u.startsWith("http")) v.evaluateJavascript(readerJs + ";window.__vpReader.page('" + autoTr + "')", null);
                if (picTr && u.startsWith("http")) v.evaluateJavascript(ocrJs + ";window.__vpPic&&window.__vpPic.start()", null);
                if (u.startsWith("http") && sp.getBoolean("pwsave", true) && !t.incognito) {
                    // Only the saved USER NAME is given to the page as a hint; the password is injected natively when you tap Fill.
                    String hint = null;
                    try { org.json.JSONArray cr = Passwords.forUrl(MainActivity.this, u); if (cr.length() > 0) hint = cr.optJSONObject(0).optString("u"); } catch (Throwable e) {}
                    v.evaluateJavascript("window.__vpPwHas=" + (hint == null ? "null" : org.json.JSONObject.quote(hint)) + ";" + pwJs, null);
                }
            }
            // SPA sites (e.g. WTR-LAB chapters) change the URL via JS without a full reload — catch those for history.
            @Override public void doUpdateVisitedHistory(WebView v, String u, boolean isReload) {
                if (u == null || u.startsWith("data:")) return;   // ignore the error data: page (keep the real URL)
                t.url = u;
                // the title here can still be the PREVIOUS page's (it saved pages under the wrong name): let onReceivedTitle fill it
                if (!t.incognito && u.startsWith("http")) Store.addHistory(sp, null, u);
                if (t == cur && u != null) { ((android.widget.AutoCompleteTextView) urlBox).setText(u.startsWith("file:") ? "" : u, false); setLock(u); }
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) {
                if (t == cur) {
                    pb.setProgress(p);
                    pb.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE);
                }
            }

            @Override public void onReceivedTitle(WebView v, String ti) {
                if (ti != null) {
                    // A Cloudflare / bot-check challenge titles the page "Just a moment…" /
                    // "Performing security verification" / "Attention Required". While it's up,
                    // mark the tab so ad-blocking is OFF (a blocked request was looping it).
                    boolean wasCf = t.cf;
                    t.cf = ti.matches("(?i).*(just a moment|attention required|performing security|security verification|checking your browser).*");
                    if (wasCf && !t.cf) { /* challenge passed */ }
                    t.title = ti;
                    if (!t.incognito && t.url != null && t.url.startsWith("http") && !t.cf) Store.addHistory(sp, ti, t.url);
                }
            }

            @Override public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }

            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view;
                customCb = cb;
                fsHost.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                // Always-available app-level close button, so a stuck fullscreen video can never trap the user.
                TextView fx = new TextView(MainActivity.this);
                fx.setText("✕"); fx.setTextColor(Color.WHITE); fx.setTextSize(20);
                fx.setGravity(Gravity.CENTER);
                GradientDrawable fg = new GradientDrawable(); fg.setShape(GradientDrawable.OVAL); fg.setColor(0xAA000000);
                fx.setBackground(fg);
                FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(42), dp(42));
                flp.gravity = Gravity.TOP | Gravity.END; flp.setMargins(0, dp(14), dp(14), 0);
                fx.setLayoutParams(flp);
                fx.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { exitFullscreen(); } });
                fsHost.addView(fx);
                fsHost.setVisibility(View.VISIBLE);
                // Auto landscape ON: force landscape so the video fills the screen even when the site's own player won't
                // rotate and even when the phone's auto-rotate is off. OFF: follow the phone's rotation freely.
                applyOrient();
                hideBars(true);
                refreshBadge();
            }

            @Override public void onHideCustomView() { exitFullscreen(); }

            @Override public boolean onCreateWindow(WebView v, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (ab(t)) {
                    // Pop-under / new-tab ad: a hijacked tap still reports a "gesture", so also require that the user
                    // really touched THIS page in the last ~1.2s AND that the opener wasn't itself an ad frame.
                    long since = System.currentTimeMillis() - t.lastRealTap;
                    boolean recentTap = since >= 0 && since < 3000;
                    // A sign-in pop-up ("Continue with Google", payment window) opens after the site has done some work, so the
                    // tap can be a second or two old. Allow it when the user really touched the page; the new tab's first
                    // address is still checked, and an ad / throwaway host closes it at once.
                    boolean onLogin = t.pageHost != null && (isAuthHost(t.pageHost.toLowerCase()) || looksLikeLogin(t.pageHost.toLowerCase(), t.url));
                    if (!recentTap && !(isUserGesture && onLogin)) {
                        Diag.bump("popups_blocked");   // silent
                        return false;
                    }
                    // Peek at the href the popup is trying to open; block if it's a known ad host or a throwaway popunder TLD.
                    String href = null;
                    try { android.os.Message m2 = v.getHandler().obtainMessage(); v.requestFocusNodeHref(m2); Object u = m2.getData().get("url"); if (u != null) href = u.toString(); } catch (Throwable ig) {}
                    if (href != null && (AdBlock.blockedHost(href) || AdBlock.sketchyHost(href))) { Diag.bump("popups_blocked"); AdBlock.learn(href); return false; }
                }
                Tab nt = newTab(null, t.incognito);
                nt.opened = true;
                WebView.WebViewTransport tr = (WebView.WebViewTransport) resultMsg.obj;
                tr.setWebView(nt.wv);
                resultMsg.sendToTarget();
                return true;
            }

            @Override public void onPermissionRequest(final PermissionRequest r) {
                final String[] res = r.getResources();
                boolean cam = false, mic = false;
                for (String x : res) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x)) cam = true;
                    else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x)) mic = true;
                }
                if (!cam && !mic) { r.grant(res); return; }
                final boolean fc = cam, fm = mic;
                final String what = (cam ? "camera" : "") + (cam && mic ? " and " : "") + (mic ? "microphone" : "");
                runOnUiThread(new Runnable() {
                    public void run() {
                        String host = r.getOrigin() == null ? "This site" : r.getOrigin().getHost();
                        new AlertDialog.Builder(MainActivity.this).setTitle("Allow " + host + " to use your " + what + "?")
                            .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d, int w) { askRuntime(r, res, fc, fm); }
                            })
                            .setNegativeButton("Block", new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d, int w) { r.deny(); }
                            })
                            .setOnCancelListener(new DialogInterface.OnCancelListener() {
                                public void onCancel(DialogInterface d) { r.deny(); }
                            }).show();
                    }
                });
            }

            @Override public void onGeolocationPermissionsShowPrompt(final String origin, final GeolocationPermissions.Callback cb) {
                new AlertDialog.Builder(MainActivity.this).setTitle("Allow " + Uri.parse(origin).getHost() + " to see your location?")
                    .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                                geoOrigin = origin; geoCb = cb;
                                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 79);
                            } else {
                                cb.invoke(origin, true, true);
                            }
                        }
                    })
                    .setNegativeButton("Block", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) { cb.invoke(origin, false, false); }
                    }).show();
            }

            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                return showFilePicker(p);
            }
        });

        w.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { return longPress(t); }
        });
        w.setDownloadListener(new DownloadListener() {
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                if ((mime != null && mime.contains("pdf")) || isPdf(url)) {
                    if (t == cur) t.wv.loadUrl(pdfViewer(url));
                    return;
                }
                Downloader.direct(MainActivity.this, url, ua, t.url, URLUtil.guessFileName(url, cd, mime));
            }
        });
        return w;
    }

    private void askRuntime(PermissionRequest r, String[] res, boolean cam, boolean mic) {
        ArrayList<String> need = new ArrayList<String>();
        if (cam && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
        if (mic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
        if (need.isEmpty()) { r.grant(res); return; }
        pendPerm = r;
        pendRes = res;
        requestPermissions(need.toArray(new String[0]), 78);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code == 78 && pendPerm != null) {
            boolean ok = grants.length > 0;
            for (int g : grants) if (g != PackageManager.PERMISSION_GRANTED) ok = false;
            if (ok) pendPerm.grant(pendRes); else pendPerm.deny();
            pendPerm = null;
        }
        if (code == 79 && geoCb != null) {
            boolean ok = false;
            for (int g : grants) if (g == PackageManager.PERMISSION_GRANTED) ok = true;
            geoCb.invoke(geoOrigin, ok, ok);
            geoCb = null; geoOrigin = null;
        }
    }

    private Uri captureUri;

    private boolean showFilePicker(WebChromeClient.FileChooserParams p) {
        try {
            String[] accept = p != null ? p.getAcceptTypes() : null;
            String acc = "";
            if (accept != null) for (String a : accept) if (a != null && !a.isEmpty()) acc += (acc.isEmpty() ? "" : ",") + a;
            boolean wantsImage = acc.contains("image") || acc.isEmpty();
            boolean wantsVideo = acc.contains("video") || acc.isEmpty();

            Intent content = (p != null) ? p.createIntent() : new Intent(Intent.ACTION_GET_CONTENT).setType("*/*");
            try {
                content.addCategory(Intent.CATEGORY_OPENABLE);
                if (content.getType() == null) content.setType("*/*");
                content.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p != null && p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);
            } catch (Exception e) { /* ignore */ }

            ArrayList<Intent> extras = new ArrayList<Intent>();
            captureUri = null;
            if ((wantsImage || wantsVideo) && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                try {
                    java.io.File dir = new java.io.File(getExternalCacheDir(), "shared");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, "cap_" + System.currentTimeMillis() + (wantsVideo && !wantsImage ? ".mp4" : ".jpg"));
                    captureUri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
                    if (wantsImage) { Intent c = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE); c.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, captureUri); if (c.resolveActivity(getPackageManager()) != null) extras.add(c); }
                    if (wantsVideo && !wantsImage) { Intent c = new Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE); c.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, captureUri); if (c.resolveActivity(getPackageManager()) != null) extras.add(c); }
                } catch (Exception e) { captureUri = null; }
            }

            Intent chooser = new Intent(Intent.ACTION_CHOOSER);
            chooser.putExtra(Intent.EXTRA_INTENT, content);
            chooser.putExtra(Intent.EXTRA_TITLE, "Choose file");
            if (!extras.isEmpty()) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toArray(new Intent[0]));
            startActivityForResult(chooser, 77);
            return true;
        } catch (Exception e) {
            try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 77); return true; }
            catch (Exception e2) { fileCb = null; toast("No file picker available"); return false; }
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_TUNNEL) {
            if (res == RESULT_OK) startTunnel(true); else toast("Secure tunnel needs Android's connection permission");
            return;
        }
        if (req == 9001) { lockPrompting = false; if (res == RESULT_OK) { unlocked = true; showLockCover(false); } else finish(); return; }
        if (req == 77 && fileCb != null) {
            Uri[] out = null;
            if (res == RESULT_OK) {
                if (data == null || (data.getData() == null && data.getClipData() == null)) {
                    if (captureUri != null) out = new Uri[]{ captureUri };
                } else {
                    out = WebChromeClient.FileChooserParams.parseResult(res, data);
                }
            }
            fileCb.onReceiveValue(out);
            fileCb = null;
            captureUri = null;
        }
    }

    private void applyDark(WebSettings s) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            try { WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, dark); } catch (Throwable e) { /* ignore */ }
        }
    }

    private void cleanupPrivate() {
        for (Tab t : tabs) if (t.incognito) return;
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try { ProfileStore.getInstance().deleteProfile("incognito"); } catch (Throwable e) { /* still in use */ }
        }
    }

    private boolean longPress(final Tab t) {
        WebView.HitTestResult h = t.wv.getHitTestResult();
        final String ex = h.getExtra();
        int ty = h.getType();
        if (ex == null) return false;
        // Phone number (tel: link or a number WebView detected): offer Call / WhatsApp / SMS / Copy.
        if (ty == WebView.HitTestResult.PHONE_TYPE) {
            final String num = ex.replaceAll("[^+0-9]", "");
            new AlertDialog.Builder(this).setTitle(ex)
                .setItems(new String[]{"Call", "WhatsApp", "Send SMS", "Copy number"}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        try {
                            if (which == 0) startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + num)));
                            else if (which == 1) { String w = num.startsWith("+") ? num.substring(1) : num; startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + w))); }
                            else if (which == 2) startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + num)));
                            else copy(num);
                        } catch (Exception e) { toast("No app available for that"); }
                    }
                }).show();
            return true;
        }
        if (ty == WebView.HitTestResult.EMAIL_TYPE) {
            final String em = ex;
            new AlertDialog.Builder(this).setTitle(ex)
                .setItems(new String[]{"Send email", "Copy address"}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        try { if (which == 0) startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + em))); else copy(em); }
                        catch (Exception e) { toast("No email app"); }
                    }
                }).show();
            return true;
        }
        final boolean link = ty == WebView.HitTestResult.SRC_ANCHOR_TYPE || ty == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        final boolean img = ty == WebView.HitTestResult.IMAGE_TYPE;
        if (!link && !img) return false;
        String[] items = link
            ? new String[]{"Open in new tab", "Open in private tab", "Copy link", "Share link", "Download"}
            : new String[]{"Open image in new tab", "Save image", "Copy image address"};
        new AlertDialog.Builder(this).setTitle(ex.length() > 60 ? ex.substring(0, 60) + "..." : ex)
            .setItems(items, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    if (link) {
                        if (which == 0) newTab(ex);
                        else if (which == 1) newTab(ex, true);
                        else if (which == 2) copy(ex);
                        else if (which == 3) share(ex);
                        else Downloader.direct(MainActivity.this, ex, t.wv.getSettings().getUserAgentString(), t.url, null);
                    } else {
                        if (which == 0) newTab(ex);
                        else if (which == 1) Downloader.direct(MainActivity.this, ex, t.wv.getSettings().getUserAgentString(), t.url, null);
                        else copy(ex);
                    }
                }
            }).show();
        return true;
    }

    private void copy(String s) {
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("url", s));
        toast("Copied");
    }

    private void share(String s) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, s);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void showFind() {
        findBar.setVisibility(View.VISIBLE);
        findBox.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.showSoftInput(findBox, 0);
    }

    private void hideFind() {
        findBar.setVisibility(View.GONE);
        findBox.setText("");
        if (cur != null) cur.wv.clearMatches();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(findBox.getWindowToken(), 0);
    }

    private void showSaved(final String key, final String title) {
        final JSONArray a = Store.get(sp, key);
        final int n = a.length();
        if (n == 0) { toast("Nothing here yet"); return; }
        final String[] items = new String[n];
        final String[] urls = new String[n];
        for (int i = 0; i < n; i++) {
            JSONObject o = a.optJSONObject(n - 1 - i);
            String t = o == null ? "" : o.optString("t", "");
            urls[i] = o == null ? "" : o.optString("u", "");
            items[i] = (t.isEmpty() ? urls[i] : t) + "\n" + urls[i];
        }
        new AlertDialog.Builder(this).setTitle(title)
            .setItems(items, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) { if (cur != null) cur.wv.loadUrl(urls[which]); }
            })
            .setNegativeButton("Clear all", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { sp.edit().putString(key, "[]").apply(); toast("Cleared"); }
            })
            .setPositiveButton("Close", null).show();
    }

    private String searchBase() {
        if ("duck".equals(engine)) return "https://duckduckgo.com/?q=";
        if ("brave".equals(engine)) return "https://search.brave.com/search?q=";
        if ("bing".equals(engine)) return "https://www.bing.com/search?q=";
        return "https://www.google.com/search?q=";
    }

    /* upload bytes to a temp image host from native code (no browser CORS limits) and return the public URL */
    private String catbox(byte[] img) {
        String last = "no response";
        String[] endpoints = {"https://catbox.moe/user/api.php", "https://litterbox.catbox.moe/resources/internals/api.php"};
        for (int k = 0; k < endpoints.length; k++) {
            try {
                String boundary = "----vp" + System.nanoTime();
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(endpoints[k]).openConnection();
                h.setConnectTimeout(15000); h.setReadTimeout(40000);
                h.setDoOutput(true); h.setRequestMethod("POST");
                h.setRequestProperty("User-Agent", "Mozilla/5.0");
                h.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                java.io.OutputStream os = h.getOutputStream();
                java.io.ByteArrayOutputStream pre = new java.io.ByteArrayOutputStream();
                String dash = "--";
                StringBuilder sb = new StringBuilder();
                sb.append(dash).append(boundary).append("\r\n").append("Content-Disposition: form-data; name=\"reqtype\"\r\n\r\nfileupload\r\n");
                if (k == 1) sb.append(dash).append(boundary).append("\r\n").append("Content-Disposition: form-data; name=\"time\"\r\n\r\n72h\r\n");
                sb.append(dash).append(boundary).append("\r\n").append("Content-Disposition: form-data; name=\"fileToUpload\"; filename=\"f.jpg\"\r\n").append("Content-Type: image/jpeg\r\n\r\n");
                os.write(sb.toString().getBytes("UTF-8"));
                os.write(img);
                os.write(("\r\n" + dash + boundary + dash + "\r\n").getBytes("UTF-8"));
                os.flush(); os.close();
                int rc = h.getResponseCode();
                if (rc != 200) { last = "HTTP" + rc; continue; }
                java.io.InputStream in = h.getInputStream();
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                String r = bo.toString("UTF-8").trim();
                if (r.startsWith("http")) return r;
            } catch (Throwable e) { last = e.getClass().getSimpleName(); }
        }
        return "ERR:" + last;
    }

    private WebResourceResponse fetchPdf(String url, String referer, String ua) {
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            h.setInstanceFollowRedirects(true);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            if (ua != null) h.setRequestProperty("User-Agent", ua);
            if (referer != null && referer.startsWith("http")) h.setRequestProperty("Referer", referer);
            String ck = CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) h.setRequestProperty("Cookie", ck);
            java.util.Map<String,String> hd = new java.util.HashMap<String,String>();
            hd.put("Access-Control-Allow-Origin", "*");
            WebResourceResponse resp = new WebResourceResponse("application/pdf", null, h.getInputStream());
            resp.setResponseHeaders(hd);
            return resp;
        } catch (Throwable e) { return null; }
    }

    /* handle intent:// and app-scheme links the way Chrome/Brave/Edge do: open the app, else its web fallback, else the store */
    private boolean openExternal(WebView v, String u, String sc) {
        if ("intent".equals(sc)) {
            try {
                Intent in = Intent.parseUri(u, Intent.URI_INTENT_SCHEME);
                in.addCategory(Intent.CATEGORY_BROWSABLE);
                in.setComponent(null);
                in.setSelector(null);
                try { startActivity(in); return true; } catch (android.content.ActivityNotFoundException nf) { /* app not installed: use the fallback below */ }
                String fb = in.getStringExtra("browser_fallback_url");
                if (fb != null && fb.startsWith("http")) { v.loadUrl(fb); return true; }
                String pkg = in.getPackage();
                if (pkg != null) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg))); } catch (Exception e) { toast("App not installed"); } return true; }
            } catch (Exception e) { /* fall through */ }
            toast("Couldn't open that link");
            return true;
        }
        // Phone / SMS / email: use the right action and do NOT require CATEGORY_BROWSABLE (dialer/SMS apps don't register it).
        try {
            if ("tel".equals(sc)) {
                startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse(u)));   // opens dialer with the number prefilled
                return true;
            }
            if ("sms".equals(sc) || "smsto".equals(sc) || "mailto".equals(sc)) {
                startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse(u)));
                return true;
            }
        } catch (Exception e) { toast("No app available for this"); return true; }
        // magnet, and app schemes like upi://, whatsapp://, tg://, intent fallbacks, etc.
        try {
            Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
            if (in.resolveActivity(getPackageManager()) != null) startActivity(in);
            else { startActivity(in); } // let Android show its own chooser/handler even if resolve is empty
        } catch (Exception e) {
            if (u.startsWith("whatsapp")) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.whatsapp"))); } catch (Exception x) { toast("WhatsApp not installed"); } }
            else toast("No app can open this link");
        }
        return true;
    }

    private static boolean isPdf(String u) {
        if (u == null) return false;
        if (u.startsWith("https://appassets.androidplatform.net/")) return false;
        String p = u.split("[?#]", 2)[0].toLowerCase();
        return p.endsWith(".pdf");
    }

    private String pdfViewer(String u) {
        try {
            String id = Integer.toHexString(u.hashCode()) + Long.toHexString(System.nanoTime());
            String file;
            if (u.startsWith("file://") || u.startsWith("content://") || u.startsWith("https://appassets.androidplatform.net/")) {
                file = u;
            } else {
                pdfProxy.put(id, u);
                file = "https://appassets.androidplatform.net/assets/pdfjs/doc-" + id + ".pdf";
            }
            return "https://appassets.androidplatform.net/assets/pdfjs/view.html?file=" + java.net.URLEncoder.encode(file, "UTF-8");
        } catch (Exception e) { return u; }
    }

    private String uaFor(int m) {
        switch (m) { case 1: return desktopUa; case 2: return UA_EDGE; case 3: return UA_IE; case 4: return UA_FF; default: return defaultUa; }
    }

    /** True for a private LAN address (camera / DVR / router / NAS): 192.168.x, 10.x, 172.16-31.x, or a bare hostname. */
    private boolean isLocalHost(String h) {
        if (h == null) return false;
        if (h.startsWith("192.168.") || h.startsWith("10.") || h.equals("localhost")) return true;
        if (h.startsWith("172.")) { try { int o = Integer.parseInt(h.split("\\.")[1]); if (o >= 16 && o <= 31) return true; } catch (Exception e) {} }
        return false;
    }

    private long lastCustomTab = 0;
    private long lastNeedsChrome = 0;

    /** Refresh the REAL page. If the WebView is currently showing our data: error
     *  page (or anything non-http), reload the real URL we remembered instead, so
     *  refresh retries the site rather than reloading a blank error page. */
    private void doReload(Tab t) {
        if (t == null || t.wv == null) return;
        // A refresh is a user-initiated load: open the nav window so the page's own
        // legitimate cross-site hops (CDN, consent gate, country mirror) aren't
        // mistaken for ad redirects and blocked (which left the page blank/stuck).
        t.navOkUntil = System.currentTimeMillis() + 8000;
        t.firstNav = false;
        String cur = t.wv.getUrl();
        if ((cur == null || cur.startsWith("data:") || !cur.startsWith("http")) && t.url != null && t.url.startsWith("http")) {
            t.wv.loadUrl(t.url);
        } else {
            t.wv.reload();
        }
    }
    /** Identity-provider sign-in hosts that block the default WebView UA. */
    /** Sign-in and payment hops by their address: login., auth., sso., accounts., id., pay. hosts and /login, /oauth, /signin paths. */
    private boolean looksLikeLogin(String host, String url) {
        String h = host == null ? "" : host.toLowerCase(), u = url == null ? "" : url.toLowerCase();
        if (h.matches("^(login|logon|signin|auth|sso|accounts?|id|identity|secure|oauth|passport|myaccount|pay|payments?|checkout)[0-9-]*\\..*")) return true;
        return u.contains("/oauth") || u.contains("/login") || u.contains("/signin") || u.contains("/sign-in") || u.contains("/sso") || u.contains("/saml")
            || u.contains("openid") || u.contains("redirect_uri=") || u.contains("client_id=") || u.contains("/authorize") || u.contains("/callback");
    }

    private boolean isAuthHost(String host) {
        if (host == null) return false;
        return host.equals("accounts.google.com") || host.equals("accounts.youtube.com") || host.endsWith(".google.com") && host.startsWith("accounts") ||
            host.equals("login.microsoftonline.com") || host.equals("login.live.com") || host.equals("login.microsoft.com") ||
            host.equals("appleid.apple.com") || host.endsWith(".okta.com") || host.equals("accounts.spotify.com") ||
            host.equals("dash.cloudflare.com") || host.equals("login.cloudflare.com") || // Cloudflare dashboard login blocks WebViews
            host.equals("github.com") || host.equals("gitlab.com") || host.equals("auth0.com") || host.endsWith(".auth0.com") ||
            host.equals("www.facebook.com") && false; // fb works in-webview; left for clarity
    }
    /** TIER 1 - secure sites (banking, payments, government). Hardest safety:
     *  no script injection, no ad blocking, nothing touched, so a bank page runs
     *  byte-for-byte as the bank served it and no credential flow is disturbed. */
    private boolean isSecureHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase();
        String[] s = {".bank", "netbanking", "onlinesbi", "hdfcbank", "icicibank", "axisbank", "kotak",
            "yesbank", "pnbindia", "bankofbaroda", "unionbankofindia", "idfcfirstbank",
            "paytm", "phonepe", "razorpay", "payu", "billdesk", "npci", "upi", "mobikwik",
            "paypal", "stripe.com", "checkout.", "payment",
            ".gov.in", ".nic.in", "incometax", "gst.gov", "uidai", "digilocker", "irctc", "epfindia"};
        for (String x : s) if (h.contains(x)) return true;
        return false;
    }
    /** Open a URL in a Chrome Custom Tab (a real Chrome surface) so provider sign-in works; returns false if it can't. */
    private boolean openInCustomTab(String url) {
        // avoid loops: don't re-divert within 2s
        if (System.currentTimeMillis() - lastCustomTab < 2000) return false;
        try {
            androidx.browser.customtabs.CustomTabsIntent ci = new androidx.browser.customtabs.CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setUrlBarHidingEnabled(false)
                .build();
            ci.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // prefer Chrome if present so Google accepts it
            if (getPackageManager().getLaunchIntentForPackage("com.android.chrome") != null) ci.intent.setPackage("com.android.chrome");
            ci.launchUrl(this, Uri.parse(url));
            lastCustomTab = System.currentTimeMillis();
            toast("Opening secure sign-in… finish here, then return to the app");
            return true;
        } catch (Throwable e) {
            // No Chrome / custom tabs available: fall back to opening the system browser.
            try { Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse(url)); in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(in); lastCustomTab = System.currentTimeMillis(); return true; } catch (Throwable x) { return false; }
        }
    }

    private void applyUa(Tab t) {
        if (t == null) return;
        WebSettings s = t.wv.getSettings();
        int m = t.uaMode >= 0 ? t.uaMode : uaMode;
        boolean deskLayout = m != 0;
        // IE/camera mode on a LAN device → old Chrome 44 UA (what XMEye/Dahua/Hikvision pages actually want).
        String host = null; try { host = Uri.parse(t.url == null ? "" : t.url).getHost(); } catch (Throwable e) {}
        if (m == 3 && isLocalHost(host)) s.setUserAgentString(camUa);
        else s.setUserAgentString(uaFor(m));
        // Desktop mode needs a wide viewport; phone mode must NOT (that is the
        // blank-strip cause). Keep the two in step with the chosen identity.
        s.setUseWideViewPort(deskLayout);
        s.setLoadWithOverviewMode(true);
    }

    private void pickIdentity() {
        int cur0 = cur != null && cur.uaMode >= 0 ? cur.uaMode : uaMode;
        new AlertDialog.Builder(this).setTitle("Browser identity")
            .setSingleChoiceItems(UA_NAMES, cur0, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    uaMode = which;
                    sp.edit().putInt("uamode", which).apply();
                    if (cur != null) { cur.uaMode = which; applyUa(cur); cur.wv.reload(); }
                    d.dismiss();
                    toast(which == 3 ? "Internet Explorer 11 identity: camera login pages should open now (live video needs the camera app)" : "Identity: " + UA_NAMES[which]);
                }
            }).setNegativeButton("Cancel", null).show();
    }

    // Settings as a compact CARD GRID (icon + short name + ON/off dot), matching the
    // main menu. Each card's state: 1=on (green), 0=off (grey), -1=action (amber ›).
    private void showSettings() {
        boolean applock = sp.getBoolean("applock", false), safeb = sp.getBoolean("safebrowse", true);
        boolean pwsave = sp.getBoolean("pwsave", true), autopl = sp.getBoolean("autoplay", false);
        boolean adHere = curHostAllowsAds();
        // {icon, short name, which-index, state}
        final Object[][] cards = {
            {"🌓", "Dark", 0, dark ? 1 : 0},
            {"🚫", "Block ads", 1, adblock ? 1 : 0},
            {"🔒", "HTTPS", 2, httpsUp ? 1 : 0},
            {"✨", "VP scripts", 3, scripts ? 1 : 0},
            {"🎭", "Identity", 4, -1},
            {"🔤", "Text " + textZoom + "%", 5, -1},
            {"🔎", "Search", 6, -1},
            {"🔐", "App lock", 7, applock ? 1 : 0},
            {"🛡", "Safe web", 8, safeb ? 1 : 0},
            {"🔑", "Save pw", 9, pwsave ? 1 : 0},
            {"🗝", "Passwords", 10, -1},
            {"⭐", "Default", 11, -1},
            {"▶", "Autoplay", 12, autopl ? 1 : 0},
            {"⬇", "Update", 13, -1},
            {"🧹", "Clear data", 14, -1},
            {adHere ? "🚫" : "▶", adHere ? "Ads: off*" : "Allow ads", 15, adHere ? 0 : -1},
            // One "Network" card merges Proxy + VPN + Tunnel (they all route traffic) into a
            // single chooser - was three overlapping cards.
            {"🌐", "Network", 17, (!sp.getString("proxy", "").isEmpty() || vpnActive() || WarpTunnel.isUp(this)) ? 1 : 0},
            {"⤵", "Pull-refresh", 18, pullRef ? 1 : 0},
            {"🧪", "Clean mode", 16, (cur != null && cur.clean) ? 1 : 0}
        };
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(4), dp(8), dp(10));
        final android.app.Dialog dlg = new android.app.Dialog(this);
        final int cols = 4;
        LinearLayout row = null;
        for (int i = 0; i < cards.length; i++) {
            if (i % cols == 0) { row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
                box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)); }
            final int which = (Integer) cards[i][2];
            row.addView(settingCard(dlg, (String) cards[i][0], (String) cards[i][1], (Integer) cards[i][3], new Runnable() {
                public void run() { settingsAction(which); } }));
        }
        if (row != null) { int rem = (cols - (cards.length % cols)) % cols; for (int k = 0; k < rem; k++) { View s2 = new View(this); row.addView(s2, new LinearLayout.LayoutParams(0, 1, 1f)); } }
        sv.addView(box);
        LinearLayout wrap = new LinearLayout(this); wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(0xFF15151C);
        TextView title = new TextView(this); title.setText("Settings"); title.setTextColor(Color.WHITE); title.setTextSize(19);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); title.setPadding(dp(18), dp(16), dp(18), dp(8));
        wrap.addView(title); wrap.addView(sv);
        dlg.setContentView(wrap);
        if (dlg.getWindow() != null) dlg.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.94f), ViewGroup.LayoutParams.WRAP_CONTENT);
        dlg.show();
    }

    /** One settings card: icon, short name, and a state dot (green on / grey off / amber action). */
    private View settingCard(final android.app.Dialog dlg, String icon, String label, int state, final Runnable act) {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER);
        c.setPadding(dp(2), dp(10), dp(2), dp(8));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0x1AFFFFFF); bg.setCornerRadius(dp(14)); bg.setStroke(dp(1), 0x1FFFFFFF); c.setBackground(bg);
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        c.setForeground(getResources().getDrawable(tv.resourceId, getTheme()));
        TextView ic = new TextView(this); ic.setText(icon); ic.setTextSize(19); ic.setGravity(Gravity.CENTER); ic.setTextColor(0xFFFFC233);
        TextView tx = new TextView(this); tx.setText(label); tx.setTextColor(0xFFD2D2DE); tx.setTextSize(10f); tx.setGravity(Gravity.CENTER);
        tx.setSingleLine(true); tx.setPadding(0, dp(3), 0, dp(2));
        TextView st = new TextView(this); st.setTextSize(9f); st.setGravity(Gravity.CENTER);
        if (state == 1) { st.setText("● ON"); st.setTextColor(0xFF4ADE80); }
        else if (state == 0) { st.setText("○ off"); st.setTextColor(0xFF777784); }
        else { st.setText("›"); st.setTextColor(0xFFFFC233); st.setTextSize(13f); }
        c.addView(ic); c.addView(tx); c.addView(st);
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { dlg.dismiss(); act.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3)); c.setLayoutParams(lp);
        return c;
    }

    private void settingsAction(int which) {
                    switch (which) {
                        case 0:
                            dark = !dark;
                            sp.edit().putBoolean("dark", dark).apply();
                            for (Tab t : tabs) applyDark(t.wv.getSettings());
                            cur.wv.reload();
                            break;
                        case 1:
                            adblock = !adblock;
                            sp.edit().putBoolean("adblock", adblock).apply();
                            cur.wv.reload();
                            break;
                        case 2:
                            httpsUp = !httpsUp;
                            sp.edit().putBoolean("https", httpsUp).apply();
                            break;
                        case 3:
                            toggleScripts();
                            break;
                        case 4:
                            pickIdentity();
                            return;
                        case 5: pickZoom(); return;
                        case 6: pickEngine(); return;
                        case 7: {
                            boolean on = !sp.getBoolean("applock", false);
                            sp.edit().putBoolean("applock", on).apply();
                            if (on) { unlocked = false; toast("App lock on: fingerprint/PIN needed to open"); appLockGate(); return; }
                            toast("App lock off");
                            break;
                        }
                        case 8: {
                            boolean on = !sp.getBoolean("safebrowse", true);
                            sp.edit().putBoolean("safebrowse", on).apply();
                            toast(on ? "Safe browsing on" : "Safe browsing off");
                            break;
                        }
                        case 9: {
                            boolean on = !sp.getBoolean("pwsave", true);
                            sp.edit().putBoolean("pwsave", on).apply();
                            toast(on ? "Password saving on" : "Password saving off");
                            break;
                        }
                        case 10: showSavedPasswords(); return;
                        case 11: setAsDefaultBrowser(); return;
                        case 12: {
                            boolean on = !sp.getBoolean("autoplay", false);
                            sp.edit().putBoolean("autoplay", on).apply();
                            for (Tab tb : tabs) tb.wv.getSettings().setMediaPlaybackRequiresUserGesture(!on);
                            toast(on ? "Autoplay on" : "Autoplay off — videos wait for your tap");
                            break;
                        }
                        case 13: Updater.check(MainActivity.this, true); return;
                        case 14:
                            sp.edit().putString("hist", "[]").apply();
                            CookieManager.getInstance().removeAllCookies(null);
                            cur.wv.clearCache(true);
                            toast("History, cookies and cache cleared");
                            break;
                        case 15:
                            toggleAdsThisSite();
                            return;
                        case 16:
                            toggleClean();
                            return;
                        case 17:
                            pickProxy();
                            return;
                        case 19:
                            pickVpn();
                            return;
                        case 20:
                            toggleTunnel(!WarpTunnel.isUp(MainActivity.this));
                            return;
                        case 18:
                            pullRef = !pullRef; sp.edit().putBoolean("pullref", pullRef).apply();
                            toast(pullRef ? "Pull-to-refresh ON" : "Pull-to-refresh off — scroll up freely");
                            break;
                    }
                    showSettings();   // reopen so the user sees the toggled state and can keep adjusting
    }

    private void pickZoom() {
        final int[] v = {80, 100, 120, 150, 200};
        String[] l = {"80%", "100%", "120%", "150%", "200%"};
        new AlertDialog.Builder(this).setTitle("Text size").setItems(l, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                textZoom = v[which];
                sp.edit().putInt("zoom", textZoom).apply();
                for (Tab t : tabs) t.wv.getSettings().setTextZoom(textZoom);
                showSettings();
            }
        }).show();
    }

    private void pickEngine() {
        final String[] k = {"google", "duck", "brave", "bing"};
        String[] l = {"Google", "DuckDuckGo", "Brave Search", "Bing"};
        new AlertDialog.Builder(this).setTitle("Search engine").setItems(l, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                engine = k[which];
                sp.edit().putString("engine", engine).apply();
                showSettings();
            }
        }).show();
    }

    private void toggleScripts() {
        scripts = !scripts;
        sp.edit().putBoolean("scripts", scripts).apply();
        for (Tab tt : tabs) {
            if (!scripts && tt.sh != null) { tt.sh.remove(); tt.sh = null; }
            else if (scripts && tt.sh == null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                tt.sh = WebViewCompat.addDocumentStartJavaScript(tt.wv, injected, Collections.singleton("*"));
            }
        }
        toast(scripts ? "Video Plus scripts on" : "Video Plus scripts off");
        cur.wv.reload();
    }

    /** Clean mode (this tab only): turn OFF all Video Plus injection AND the ad
     *  blocker for the current tab, then reload. A diagnostic: if a page works in
     *  clean mode but not normally, the browser's own scripts are the cause. */
    private void toggleClean() {
        if (cur == null) return;
        cur.clean = !cur.clean;
        if (cur.clean) {
            if (cur.sh != null) { cur.sh.remove(); cur.sh = null; }   // stop injecting the bundle on this tab
            cur.swipeOff = true;                                       // keep pull-to-refresh off (the scroll-intercept layer)
            if (cur.swipe != null) cur.swipe.setEnabled(false);
        } else {
            cur.swipeOff = false;
            if (cur.swipe != null) cur.swipe.setEnabled(true);
            if (scripts && cur.sh == null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                cur.sh = WebViewCompat.addDocumentStartJavaScript(cur.wv, injected, Collections.singleton("*"));
            }
        }
        toast(cur.clean ? "Clean mode ON for this tab (no scripts, no ad blocker) — reloading" : "Clean mode off — reloading");
        cur.wv.reload();
    }

    /** Android System WebView is updated via the Play Store, separately from this
     *  app. An old WebView is the #1 reason modern sites and Cloudflare/Turnstile
     *  fail here while real Chrome works. Warn once per outdated version so the
     *  user can update it. */
    private void checkWebView() {
        try {
            android.content.pm.PackageInfo pi = WebView.getCurrentWebViewPackage();
            if (pi == null) return;
            String ver = pi.versionName == null ? "" : pi.versionName;
            int major = 0;
            try { major = Integer.parseInt(ver.split("\\.")[0]); } catch (Exception e) {}
            // Chrome/WebView majors advance ~monthly; anything below ~120 is quite old.
            if (major > 0 && major < 120 && !ver.equals(sp.getString("wvWarned", ""))) {
                sp.edit().putString("wvWarned", ver).apply();
                new AlertDialog.Builder(this)
                    .setTitle("Update Android System WebView")
                    .setMessage("Your Android System WebView is version " + ver + ", which is old. "
                        + "This is the usual reason modern sites and \"Verify you are human\" checks fail here "
                        + "but work in Chrome.\n\nUpdate \"Android System WebView\" (and Chrome) in the Play Store, "
                        + "then restart this app.")
                    .setPositiveButton("Open Play Store", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.webview"))); }
                            catch (Throwable e) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.webview"))); } catch (Throwable e2) {} }
                        }
                    })
                    .setNegativeButton("Later", null).show();
            }
        } catch (Throwable e) {}
    }

    /** Proxy / unblock. Routes the browser's traffic through an HTTP proxy so the ISP
     *  can't see or throttle the destination and blocked sites load. Per-browser (no
     *  device VPN). Free public proxies are unreliable - a custom/own proxy is best. */
    // 15 Dec: VPN card - Proton VPN (main) and Cloudflare 1.1.1.1 WARP (backup). A browser cannot carry a VPN inside itself,
    // so the card opens the installed VPN app (or its Play Store page to install it) and shows ON while any VPN is active.
    // 15 Dec: built-in Secure tunnel (Cloudflare WARP over WireGuard) - only this browser's traffic, no other app needed
    private static final int REQ_TUNNEL = 7311;

    // Hosts India's ISPs commonly block with a connection-reset. Opening one of these
    // with the tunnel off just fails, so we auto-turn-on the Secure tunnel first.
    private static final String[] GEO_BLOCKED = {
        "pornhub.com", "pornhub.org", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "spankbang.com", "tnaflix.com", "hclips.com", "txxx.com",
        "eporner.com", "qorno.com", "fapnfuck.com", "w1mp.com", "chaturbate.com",
        "1337x.to", "thepiratebay.org", "yts.mx", "rarbg.to"
    };
    // Hosts we LEARNED get reset/blocked on the plain network (persisted). Grows itself.
    private java.util.HashSet<String> blockedLearned;
    private void loadBlockedLearned() {
        blockedLearned = new java.util.HashSet<>();
        try { for (String s : sp.getString("blockedhosts", "").split("\n")) { s = s.trim(); if (!s.isEmpty()) blockedLearned.add(s); } } catch (Throwable e) {}
    }
    private void rememberBlocked(String host) {
        if (host == null) return; host = host.toLowerCase();
        String reg = AdBlock.regDomain(host);
        if (blockedLearned == null) loadBlockedLearned();
        if (blockedLearned.add(reg)) {
            StringBuilder b = new StringBuilder(); for (String s : blockedLearned) b.append(s).append("\n");
            sp.edit().putString("blockedhosts", b.toString()).apply();
        }
    }
    private boolean isGeoBlocked(String url) {
        try {
            String h = Uri.parse(url).getHost(); if (h == null) return false; h = h.toLowerCase();
            for (String b : GEO_BLOCKED) if (h.equals(b) || h.endsWith("." + b)) return true;
            if (blockedLearned == null) loadBlockedLearned();
            String reg = AdBlock.regDomain(h);
            if (blockedLearned.contains(reg)) return true;
        } catch (Throwable e) {}
        return false;
    }
    // Count consecutive resets per host (in-memory) so a one-off reset doesn't brand a site blocked.
    private final java.util.HashMap<String,int[]> resetCount = new java.util.HashMap<>();
    private final java.util.HashMap<String,Long> resetWhen = new java.util.HashMap<>();
    private int noteReset(String host) {
        if (host == null) return 0; String reg = AdBlock.regDomain(host.toLowerCase());
        long now = System.currentTimeMillis();
        Long last = resetWhen.get(reg);
        int c = (last != null && now - last <= 120000 && resetCount.get(reg) != null) ? resetCount.get(reg)[0] : 0;
        c++; resetCount.put(reg, new int[]{c}); resetWhen.put(reg, now);
        return c;
    }
    private long lastAutoTunnel = 0;
    // If the destination is a known ISP-blocked site and the tunnel is off, turn it on
    // automatically, then reload the page once it's up. Returns true if it kicked in.
    private boolean maybeAutoTunnel(final String url) {
        try {
            if (!sp.getBoolean("autotunnel", true)) return false;      // user can disable this
            if (!isGeoBlocked(url)) return false;
            if (WarpTunnel.isUp(this)) return false;                    // already on
            if (System.currentTimeMillis() - lastAutoTunnel < 8000) return false;  // don't loop
            lastAutoTunnel = System.currentTimeMillis();
            toast("This site is blocked on normal networks — turning on the Secure tunnel…");
            toggleTunnel(true);
            // reload the page a moment after the tunnel comes up
            ui.postDelayed(new Runnable() { public void run() {
                if (cur != null && WarpTunnel.isUp(MainActivity.this)) cur.wv.loadUrl(url);
            } }, 3500);
            return true;
        } catch (Throwable e) { return false; }
    }

    // Apply a loading profile's levers to a tab (does NOT reload; caller reloads).
    // 0 Normal | 1 No-adblock | 2 Clean | 3 Clean+Desktop | 4 Clean+Tunnel
    private void applyProfile(Tab t, int p) {
        t.profile = p; t.profTs = System.currentTimeMillis();
        switch (p) {
            case 0: t.adOff = false; t.clean = false; break;                 // full features
            case 1: t.adOff = true;  t.clean = false; break;                 // scripts on, no adblock
            case 2: t.adOff = true;  t.clean = true;  break;                 // clean: nothing injected, no adblock
            case 3: t.adOff = true;  t.clean = true;  t.uaMode = 1; break;   // clean + desktop UA
            case 4: t.adOff = true;  t.clean = true;  if (!WarpTunnel.isUp(this)) toggleTunnel(true); break; // clean + tunnel
        }
    }
    private static final int MAX_PROFILE = 4;
    // Called with the page's health verdict. If the page is unhealthy and we haven't
    // found a working profile yet, climb to the next profile, reload, and re-check.
    // The first profile that reports healthy is locked in and remembered for the site.
    private void onPageHealth(Tab t, boolean ok) {
        try {
            if (t == null || t.url == null || !t.url.startsWith("http")) return;
            if (t.healthLatched) return;                                 // already settled this page; ignore further reports
            if (System.currentTimeMillis() - t.profTs < 2500) return;   // ignore reports right after applying
            if (ok) {
                // this profile works - latch it so no later report can re-trigger a climb,
                // and remember it for the site only if we had to climb above Normal.
                t.healthLatched = true;
                if (t.profile > 0) { AdBlock.setProfile(t.url, t.profile); toastOnce("Tuned this site so it loads right"); }
                t.probing = false;
                return;
            }
            // unhealthy - climb the ladder, but NEVER past Clean (2) from a health check.
            // Profiles 3 (Desktop) and 4 (Tunnel) are too disruptive to apply to an ordinary
            // page that merely looks a bit unhealthy - the tunnel is ONLY for sites that get a
            // hard connection reset (handled in onReceivedError), never here. This was the
            // atovio.in loop: a fine shopping page got force-climbed to Clean+Tunnel, which
            // reloaded, re-probed, and bounced forever.
            final int HEALTH_MAX = 2;   // Normal -> No-adblock -> Clean, then stop
            if (t.profile < HEALTH_MAX) {
                final int next = t.profile + 1;
                t.probing = true;
                applyProfile(t, next);
                final String u = t.url;
                ui.post(new Runnable() { public void run() { if (cur != null && cur == t && cur.url != null && cur.url.equals(u)) safeReload(cur); } });
            } else {
                // reached Clean and still flagged unhealthy: the probe is likely wrong for this
                // site (lazy images, slow widgets). Lock Clean and STOP - do not touch the tunnel.
                AdBlock.setProfile(t.url, HEALTH_MAX); t.probing = false;
            }
        } catch (Throwable e) {}
    }
    private long lastTuneToast = 0;
    private void toastOnce(String m) { long n = System.currentTimeMillis(); if (n - lastTuneToast > 10000) { lastTuneToast = n; toast(m); } }
    /** Reload a tab's page, but never more than 4 times in 30s - a hard rail against any
     *  reload loop freezing the app (ANR). Returns false if the limit was hit. */
    private boolean safeReload(Tab t) {
        if (t == null || t.wv == null) return false;
        long now = System.currentTimeMillis();
        if (now - t.reloadWindowStart > 30000) { t.reloadWindowStart = now; t.reloadCount = 0; }
        if (t.reloadCount >= 4) { t.probing = false; return false; }   // give up; stop looping
        t.reloadCount++;
        t.wv.reload();
        return true;
    }

    private SiteTester tester;
    // Collect hosts from the saved site list (cats pref JSON) for the auto-tester.
    private java.util.List<String> siteListHosts() {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();   // dedup, keep order
        try {
            String raw = sp.getString("kv_cats", "");
            if (raw.isEmpty()) raw = sp.getString("kv_vp_cats", "");
            if (!raw.isEmpty()) {
                org.json.JSONArray cats = new org.json.JSONArray(raw);
                for (int i = 0; i < cats.length(); i++) {
                    org.json.JSONObject cat = cats.optJSONObject(i);
                    // current format: {n:name, s:[{t:title,u:url}]}
                    if (cat != null && cat.has("s")) {
                        org.json.JSONArray s = cat.getJSONArray("s");
                        for (int j = 0; j < s.length(); j++) {
                            String host = s.getJSONObject(j).optString("u", "");
                            if (!host.isEmpty()) set.add(host);
                        }
                    } else {
                        // legacy array format: [name, [[title,url]]]
                        org.json.JSONArray arr = cats.optJSONArray(i);
                        if (arr != null && arr.length() >= 2) {
                            org.json.JSONArray items = arr.getJSONArray(1);
                            for (int j = 0; j < items.length(); j++) {
                                String host = items.getJSONArray(j).optString(1, "");
                                if (!host.isEmpty()) set.add(host);
                            }
                        }
                    }
                }
            }
        } catch (Throwable e) {}
        java.util.ArrayList<String> out = new java.util.ArrayList<>(set);
        java.util.Collections.shuffle(out);   // random order each run, so different sites get tested first
        return out;
    }
    // Start a tuning run (manual, or auto overnight on Wi-Fi).
    private void startTuneRun(final boolean auto) {
        if (auto && !SiteTester.onWifi(this)) return;           // auto runs on Wi-Fi only
        if (TesterService.isRunning()) { if (!auto) toast("A diagnosis is already running"); return; }
        sp.edit().putLong("last_tune", System.currentTimeMillis()).apply();
        // PREFERRED PATH: run as a foreground service with a 1px overlay WebView, so the
        // test keeps rendering even when the phone is LOCKED or the app is closed.
        if (TesterService.canOverlay(this)) {
            TesterService.begin(this);
            if (!auto) toast("Diagnosis started — runs in the background, lock the phone if you like");
            return;
        }
        // Overlay permission not granted yet. Ask for it once (needed for locked-screen runs),
        // and for THIS run fall back to the in-app tester (works while the app stays open).
        if (!auto) requestOverlayPermission();
        if (tester == null) tester = new SiteTester(this);
        tester.attachHost(content);   // attach the hidden tester WebView so it renders
        try { getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } catch (Throwable e) {}
        tester.setOnDone(new Runnable() { public void run() {
            try { getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } catch (Throwable e) {}
        } });
        if (!auto) toast("Testing 100 sites — keep the app open this time (grant 'Display over other apps' to run locked)");
        tester.start(new java.util.ArrayList<String>());
    }
    private void requestOverlayPermission() {
        try {
            toast("Allow 'Display over other apps' so tests can run with the screen locked");
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable e) {}
    }
    // Load sites.html in a throwaway hidden WebView so its JS writes the default site
    // list into the cats pref, then run `after`.
    private void seedSitesThen(final Runnable after) {
        try {
            final WebView seed = new WebView(this);
            seed.getSettings().setJavaScriptEnabled(true);
            seed.getSettings().setDomStorageEnabled(true);
            final Tab seedTab = new Tab();                      // temp tab so the bridge's own() check passes
            seedTab.url = "file:///android_asset/sites.html";
            seed.addJavascriptInterface(new Bridge(seedTab), "VPApp");   // so prefSet('cats') works
            seed.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView v, String u) {
                    // sites.html seeds the pref on load; give it a moment then continue
                    v.postDelayed(new Runnable() { public void run() {
                        try { seed.destroy(); } catch (Throwable e) {}
                        after.run();
                    } }, 1500);
                }
            });
            seed.loadUrl("file:///android_asset/sites.html");
        } catch (Throwable e) { after.run(); }
    }
    // Called on resume: if it's overnight, on Wi-Fi, and 20h+ since the last run, tune.
    private void maybeAutoTune() {
        try {
            if (!sp.getBoolean("autotune_sites", true)) return;
            long last = sp.getLong("last_tune", 0);
            if (System.currentTimeMillis() - last < 20L * 3600 * 1000) return;
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            boolean night = hour >= 1 && hour <= 6;             // 1am-6am
            if (night && SiteTester.onWifi(this)) startTuneRun(true);
        } catch (Throwable e) {}
    }

    private void toggleTunnel(boolean on) {
        // A manual tunnel change must stop any health-probe climb, so it can't immediately
        // reload and fight the user's choice.
        if (cur != null) cur.probing = false;
        if (!on) { startTunnel(false); return; }
        Intent ask = android.net.VpnService.prepare(this);
        if (ask != null) { toast("Allow the connection once - the tunnel is inside this browser"); startActivityForResult(ask, REQ_TUNNEL); }
        else startTunnel(true);
    }

    private void startTunnel(final boolean on) {
        toast(on ? "Connecting secure tunnel…" : "Turning tunnel off…");
        new Thread(new Runnable() { public void run() {
            String msg; boolean ok = false;
            try {
                msg = WarpTunnel.set(MainActivity.this, sp, on);
                sp.edit().putBoolean("tunnel_on", on).apply();
                ok = true;
            } catch (Throwable e) {
                if (on) {
                    // A stale/bad saved WARP device is the usual cause. Forget it and
                    // retry ONCE with a fresh sign-up now, so it self-heals on the spot
                    // instead of just failing and fixing itself only next time.
                    WarpTunnel.reset(sp);
                    try {
                        msg = WarpTunnel.set(MainActivity.this, sp, true);
                        sp.edit().putBoolean("tunnel_on", true).apply();
                        ok = true;
                    } catch (Throwable e2) {
                        msg = "Secure tunnel couldn't connect: " + e2.getMessage()
                            + "\nYour network may be blocking it — try again, or use Network → Off.";
                        Diag.issue(MainActivity.this, "TUNNEL", "", "connect failed: " + e2.getMessage());
                    }
                } else {
                    msg = "Tunnel could not stop: " + e.getMessage();
                }
            }
            final String m = msg; final boolean good = ok;
            if (good) { if (on) TunnelGuard.start(MainActivity.this); else TunnelGuard.stop(MainActivity.this); }
            ui.post(new Runnable() { public void run() { toast(m); if (good && on && cur != null) cur.wv.reload(); } });
        } }).start();
    }

    private boolean forgetTabs = false;   // "Exit+clear": do not save the open tabs on the way out
    private static final String VPN_MAIN = "ch.protonvpn.android", VPN_BACKUP = "com.cloudflare.onedotonedotonedotone";

    private boolean vpnActive() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.Network n = cm.getActiveNetwork();
            android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
        } catch (Throwable e) { return false; }
    }

    private void openVpnApp(String pkg) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) { startActivity(i); return; }
        } catch (Throwable e) { /* not installed: fall through to the Play Store */ }
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg))); }
        catch (Throwable e) { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg))); }
    }

    private void pickVpn() {
        String[] items = {"Proton VPN - main (free, no-logs)", "Cloudflare 1.1.1.1 WARP - backup (free)"};
        new AlertDialog.Builder(this)
            .setTitle(vpnActive() ? "VPN is ON for the whole phone" : "VPN is off - pick one to open")
            .setItems(items, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { openVpnApp(w == 0 ? VPN_MAIN : VPN_BACKUP); }
            })
            .setNegativeButton("Close", null).show();
    }

    private static final String RES_JS = "(function(){var o=[],s={};function a(t,u){if(!u||s[u]||u.indexOf('data:')==0)return;s[u]=1;o.push([t,u]);}"
        + "document.querySelectorAll('video,audio,source').forEach(function(e){a(e.tagName.toLowerCase()=='audio'?'audio':'video',e.currentSrc||e.src)});"
        + "document.querySelectorAll('img').forEach(function(e){a('image',e.currentSrc||e.src)});"
        + "document.querySelectorAll('a[href]').forEach(function(e){if(/\\.(mp4|m3u8|mkv|webm|mp3|m4a|pdf|zip|apk|jpg|jpeg|png|gif)(\\?|$)/i.test(e.href))a('file',e.href)});"
        + "document.querySelectorAll('iframe').forEach(function(e){a('frame',e.src)});"
        + "document.querySelectorAll('script[src]').forEach(function(e){a('script',e.src)});"
        + "document.querySelectorAll('link[rel=stylesheet]').forEach(function(e){a('style',e.href)});"
        + "try{performance.getEntriesByType('resource').forEach(function(r){if(/\\.(m3u8|mp4|mp3|m4a|webm)(\\?|$)/i.test(r.name))a('stream',r.name)});}catch(e){}"
        + "return JSON.stringify(o.slice(0,300));})()";

    private static final String HIDE_JS = "(function(){function h(e){e.preventDefault();e.stopPropagation();var t=e.target;"
        + "if(t&&t!==document.body&&t!==document.documentElement){t.style.setProperty('display','none','important');}"
        + "document.removeEventListener('click',h,true);}document.addEventListener('click',h,true);})()";

    private void showResources(String v) {
        try {
            String js = v;
            if (js.startsWith("\"")) js = new org.json.JSONTokener(js).nextValue().toString();
            final JSONArray arr = new JSONArray(js);
            if (arr.length() == 0) { toast("No resources found on this page"); return; }
            String[] rows = new String[arr.length()];
            for (int i = 0; i < arr.length(); i++) {
                JSONArray r = arr.getJSONArray(i);
                String u = r.getString(1);
                rows[i] = r.getString(0).toUpperCase() + "  " + (u.length() > 70 ? "…" + u.substring(u.length() - 70) : u);
            }
            new AlertDialog.Builder(this).setTitle(arr.length() + " resources on this page")
                .setItems(rows, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        final String u = arr.optJSONArray(w).optString(1);
                        new AlertDialog.Builder(MainActivity.this).setTitle("Resource")
                            .setItems(new String[]{"Open in new tab", "Download", "Copy address"}, new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d2, int k) {
                                    if (k == 0) newTab(u); else if (k == 1) startDownload(u); else copy(u);
                                }
                            }).show();
                    }
                }).setNegativeButton("Close", null).show();
        } catch (Exception e) { toast("Couldn't read this page's resources"); }
    }

    private void importCookies() {
        if (cur == null || !cur.url.startsWith("http")) { toast("Open a website first"); return; }
        final EditText in = new EditText(this);
        in.setHint("name=value; name2=value2");
        int pad = dp(18); in.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this).setTitle("Import cookies for this site")
            .setView(in)
            .setPositiveButton("Import", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    CookieManager cm = CookieManager.getInstance();
                    int n = 0;
                    for (String part : in.getText().toString().split(";")) {
                        String c = part.trim();
                        if (c.contains("=")) { cm.setCookie(cur.url, c); n++; }
                    }
                    cm.flush();
                    toast(n + " cookie(s) imported - reloading");
                    cur.wv.reload();
                }
            }).setNegativeButton("Cancel", null).show();
    }

    // One chooser for all traffic-routing (merged Proxy + VPN + Tunnel).
    private void pickProxy() {
        boolean tun = WarpTunnel.isUp(this);
        final String[] opts = {
            "Off — direct connection",
            (tun ? "✓ " : "") + "Secure tunnel (recommended, one tap)",
            "Proxy (enter host:port)…",
            "How these work / help"
        };
        new AlertDialog.Builder(this).setTitle("Network / unblock")
            .setItems(opts, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    switch (which) {
                        case 0: applyProxy(""); toggleTunnel(false); toast("Network: direct connection"); break;
                        case 1: toggleTunnel(!WarpTunnel.isUp(MainActivity.this)); break;
                        case 2: proxyEntry(); break;
                        default: new AlertDialog.Builder(MainActivity.this).setTitle("Network / unblock")
                            .setMessage("These route this browser's traffic so your ISP can't see or slow the sites you open and region-blocked sites load.\n\n"
                                + "• Secure tunnel — one tap, uses an encrypted tunnel (needs Android's VPN permission once). Easiest; try this first.\n\n"
                                + "• Proxy — enter a proxy as host:port (e.g. 51.158.68.26:8811). HTTP/HTTPS only, not SOCKS. Free public proxies die often; a proxy you control is more reliable.\n\n"
                                + "Only one is used at a time, and only for this browser.")
                            .setPositiveButton("OK", null).show();
                    }
                }
            }).show();
    }

    private void proxyEntry() {
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setHint("host:port  (e.g. 51.158.68.26:8811)");
        in.setText(sp.getString("proxy", ""));
        in.setInputType(android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        in.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this).setTitle("Enter proxy (host:port)")
            .setView(in)
            .setPositiveButton("Use", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    String p = in.getText().toString().trim().replaceAll("^https?://", "");
                    if (p.isEmpty() || !p.matches("[\\w.\\-]+:\\d{2,5}")) { toast("Enter as host:port, e.g. 1.2.3.4:8080"); return; }
                    applyProxy(p);
                }
            })
            .setNegativeButton("Cancel", null).show();
    }

    /** Apply (or clear, when proxy is empty) an HTTP proxy override for the whole app's WebViews. */
    private void applyProxy(final String proxy) {
        sp.edit().putString("proxy", proxy).apply();
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                toast("Proxy not supported on this WebView version");
                return;
            }
            androidx.webkit.ProxyController pc = androidx.webkit.ProxyController.getInstance();
            java.util.concurrent.Executor ex = new java.util.concurrent.Executor() { public void execute(Runnable r) { ui.post(r); } };
            if (proxy.isEmpty()) {
                pc.clearProxyOverride(ex, new Runnable() { public void run() { if (cur != null) cur.wv.reload(); } });
            } else {
                androidx.webkit.ProxyConfig cfg = new androidx.webkit.ProxyConfig.Builder()
                    .addProxyRule("http://" + proxy)
                    .addProxyRule("https://" + proxy)
                    .addDirect()   // if the proxy fails for a request, fall back to direct so the browser isn't dead
                    .build();
                pc.setProxyOverride(cfg, ex, new Runnable() { public void run() {
                    toast("Proxy on: " + proxy + " — reloading");
                    if (cur != null) cur.wv.reload();
                } });
            }
        } catch (Throwable e) { toast("Couldn't set proxy: " + e.getMessage()); }
    }

    private void exitFullscreen() {
        if (customView == null) return;
        fsHost.removeAllViews();   // removes the video view and the app close button
        fsHost.setVisibility(View.GONE);
        customView = null;
        if (customCb != null) { try { customCb.onCustomViewHidden(); } catch (Exception e) { /* ignore */ } }
        customCb = null;
        applyOrient();
        hideBars(false);
        refreshBadge();
        final Tab zt = cur;
        ui.postDelayed(new Runnable() { public void run() { if (zt == cur) fitZoom(zt, 0); } }, 800);
    }

    private void hideBars(boolean hide) {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        if (hide) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            c.show(WindowInsets.Type.systemBars());
        }
    }

    // ---------------- JS bridge (only harmless calls) ----------------
    private class Bridge {
        final Tab t;
        Bridge(Tab t) { this.t = t; }

        @JavascriptInterface public void media(String u) {
            if (u == null || u.length() > 2000) return;
            final String uu = u;
            ui.post(new Runnable() { public void run() { addMedia(t, uu); } });
        }

        @JavascriptInterface public String pre(String host) { return topOrigins(host); }
        @JavascriptInterface public boolean prev() { return autoPrev; }
        @JavascriptInterface public boolean pic() { return picTr; }
        /** True when THIS tab is in desktop mode — vp-core.js then skips the
         *  fit-to-screen width clamp so desktop layout can render wide. */
        @JavascriptInterface public boolean deskMode() { return (t.uaMode >= 0 ? t.uaMode : uaMode) == 1; }
        @JavascriptInterface public void ocr(final int id, final String url) {
            if (!picTr || url == null || url.length() > 3000 || !(url.startsWith("https://") || url.startsWith("http://"))) return;
            final String ref = t.url != null && t.url.startsWith("http") ? t.url : null;
            final String ck = CookieManager.getInstance().getCookie(url);
            final String tl = autoTr.isEmpty() ? "en" : autoTr;
            final int gen = t.gen;
            ocrPool.execute(new Runnable() {
                public void run() {
                    final String res = gen == t.gen || ref == null ? Ocr.run(url, ref, ck, "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36", tl) : "";
                    if (res.isEmpty()) return;
                    ui.post(new Runnable() { public void run() { try { t.wv.evaluateJavascript("window.__vpOcr&&window.__vpOcr(" + id + "," + org.json.JSONObject.quote(res) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            });
        }
        @JavascriptInterface public void chrome(final boolean hide) {
            ui.post(new Runnable() { public void run() { if (t == cur) setReadMode(hide); } });
        }
        /** Reader mode turns pull-to-refresh off (so scrolling up doesn't reload the page) and back on when it closes. */
        @JavascriptInterface public void swipeEnable(final boolean on) {
            ui.post(new Runnable() { public void run() { t.swipeOff = !on; if (t.swipe != null) t.swipe.setEnabled(on && t.wv.getScrollY() == 0); } });
        }
        @JavascriptInterface public void subInit(final String model) {
            ui.post(new Runnable() { public void run() { subTab = t; subCall("init", "'" + model.replaceAll("[^a-z]", "") + "'"); } });
        }
        @JavascriptInterface public void subGo(final double t0, final String b64) {
            ui.post(new Runnable() { public void run() { subTab = t; subCall("go", t0 + ",'" + b64 + "'"); } });
        }
        /** Finder "dialogue search": same speech engine, but writes the words in the clip's own language (no translation). Own pages only. */
        @JavascriptInterface public void subGoT(final double t0, final String b64) {
            if (!own(t.url) || b64 == null || !b64.matches("[A-Za-z0-9+/=]*")) return;
            ui.post(new Runnable() { public void run() { subTab = t; subCall("go", t0 + ",'" + b64 + "','transcribe'"); } });
        }
        /** Hand the finder page the bytes of a shared clip (content:// uri) or a direct video link, so it can read the sound track. Own pages only, max 16 MB. */
        @JavascriptInterface public void clipBytes(final int id, final String src) {
            if (!own(t.url) || src == null) return;
            final WebView wv = t.wv;
            new Thread(new Runnable() { public void run() {
                String out = "";
                java.io.InputStream in = null;
                try {
                    if (src.startsWith("content://")) in = getContentResolver().openInputStream(Uri.parse(src));
                    else if (src.startsWith("https://") || src.startsWith("http://")) {
                        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(src).openConnection();
                        c.setConnectTimeout(10000); c.setReadTimeout(20000); c.setInstanceFollowRedirects(true);
                        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36");
                        if (c.getResponseCode() < 400) in = c.getInputStream();
                    }
                    if (in != null) {
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] b = new byte[65536]; int n; boolean big = false;
                        while ((n = in.read(b)) > 0) { bo.write(b, 0, n); if (bo.size() > 16 * 1024 * 1024) { big = true; break; } }
                        if (!big) out = android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP);
                    }
                } catch (Throwable e) { out = ""; }
                finally { try { if (in != null) in.close(); } catch (Throwable e) {} }
                final String fo = out;
                ui.post(new Runnable() { public void run() { try { wv.evaluateJavascript("window.__vpClip&&window.__vpClip(" + id + ",'" + fo + "')", null); } catch (Throwable e) {} } });
            } }).start();
        }
        @JavascriptInterface public float getVol() {
            try { android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE); return am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / (float) am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC); } catch (Throwable e) { return -1f; }
        }
        @JavascriptInterface public void setVol(float f) {
            try { android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE); int mx = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC); am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.max(0, Math.min(mx, Math.round(f * mx))), 0); } catch (Throwable e) { /* ignore */ }
        }
        /** The player script reports its "Auto landscape" setting so native fullscreen can FORCE landscape (works for sites whose
         *  own player we can't rotate, e.g. Prime) instead of only following the phone's rotation. */
        /** Video quality for every site's HLS stream: 0 auto, 360, 480, 720, 1080, 100000 best. */
        @JavascriptInterface public int qualityGet() { return AutoQuality.manual; }
        @JavascriptInterface public void qualitySet(int q) {
            if (System.currentTimeMillis() - t.lastTap > 5000) return;   // only from a real touch on the player panel
            if (q != 0 && q != 360 && q != 480 && q != 720 && q != 1080 && q != 100000) q = 0;
            AutoQuality.manual = q;
            sp.edit().putInt("vq", q).apply();
        }
        @JavascriptInterface public int orientGet() { return orientLock; }
        @JavascriptInterface public void orientSet(int m) {
            if (System.currentTimeMillis() - t.lastTap > 5000) return;   // only from a real touch on the player panel
            orientLock = (m < 0 || m > 2) ? 0 : m;
            sp.edit().putInt("orientlock", orientLock).apply();
            ui.post(new Runnable() { public void run() { applyOrient(); } });
        }
        @JavascriptInterface public void autoLand(boolean on) {
            wantLand = on;
            sp.edit().putBoolean("autoland", on).apply();
            ui.post(new Runnable() { public void run() {
                applyOrient();
            } });
        }
        @JavascriptInterface public void http(final int id, final String url) {
            if (!own(t.url) || url == null || !url.startsWith("https://api.mangadex.org/")) return;
            new Thread(new Runnable() {
                public void run() {
                    boolean ok = false;
                    String body = "";
                    try {
                        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                        h.setConnectTimeout(12000);
                        h.setReadTimeout(25000);
                        h.setRequestProperty("User-Agent", "PacheriyaBrowser/1.0 (personal reader)");
                        int code = h.getResponseCode();
                        java.io.InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] b = new byte[16384];
                        int n;
                        while (in != null && (n = in.read(b)) > 0) bo.write(b, 0, n);
                        body = bo.toString("UTF-8");
                        ok = code < 400;
                    } catch (Exception e) { ok = false; }
                    final boolean fok = ok;
                    final String fb = body;
                    ui.post(new Runnable() { public void run() { try { t.wv.evaluateJavascript("window.__vpHttp&&window.__vpHttp(" + id + "," + fok + "," + org.json.JSONObject.quote(fb) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            }).start();
        }
        @JavascriptInterface public void img(final int id, final String url) {
            if (!own(t.url) || url == null || !url.startsWith("https://")) return;
            String hh = Uri.parse(url).getHost();
            if (hh == null || !(hh.equals("uploads.mangadex.org") || hh.endsWith(".mangadex.network") || hh.endsWith(".mangadex.org"))) return;
            new Thread(new Runnable() {
                public void run() {
                    String res = "";
                    try {
                        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                        h.setConnectTimeout(12000);
                        h.setReadTimeout(30000);
                        h.setRequestProperty("User-Agent", "PacheriyaBrowser/1.0 (personal reader)");
                        if (h.getResponseCode() < 400) {
                            java.io.InputStream in = h.getInputStream();
                            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                            byte[] b = new byte[16384];
                            int n;
                            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                            String ct = h.getContentType();
                            if (ct == null || !ct.startsWith("image/")) ct = "image/jpeg";
                            res = "data:" + ct + ";base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP);
                        }
                    } catch (Exception e) { res = ""; }
                    final String fr = res;
                    ui.post(new Runnable() { public void run() { try { t.wv.evaluateJavascript("window.__vpImg&&window.__vpImg(" + id + "," + org.json.JSONObject.quote(fr) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            }).start();
        }
        @JavascriptInterface public void toast(final String s) { ui.post(new Runnable() { public void run() { MainActivity.this.toast(s); } }); }
        // Play a CCTV/NVR/DVR/IP-camera stream (rtsp/http/hls) in the native ExoPlayer
        // camera activity - WebView's <video> can't do RTSP, so this is how cameras play.
        @JavascriptInterface public void playCam(final String url) {
            if (url == null || url.isEmpty()) return;
            ui.post(new Runnable() { public void run() {
                try {
                    Intent i = new Intent(MainActivity.this, CameraActivity.class);
                    i.putExtra("url", url);
                    startActivity(i);
                } catch (Throwable e) { toast("Couldn't open camera player"); }
            } });
        }
        // Newline-separated list of candidate stream URLs; the player tries each (TCP
        // then UDP) until one connects - so one tap opens whatever the box speaks.
        @JavascriptInterface public void playCamMulti(final String urls) {
            if (urls == null || urls.isEmpty()) return;
            ui.post(new Runnable() { public void run() {
                try {
                    Intent i = new Intent(MainActivity.this, CameraActivity.class);
                    i.putExtra("candidates", urls);
                    startActivity(i);
                } catch (Throwable e) { toast("Couldn't open camera player"); }
            } });
        }
        // A page asked for a passkey, which Android WebView can't do. Offer to open
        // it in real Chrome (which can), instead of letting the login fail silently.
        @JavascriptInterface public void needsChrome(final String why) {
            ui.post(new Runnable() { public void run() {
                if (System.currentTimeMillis() - lastNeedsChrome < 8000) return;   // don't nag
                lastNeedsChrome = System.currentTimeMillis();
                final String u = (cur != null) ? cur.url : null;
                if (u == null || !u.startsWith("http")) return;
                try {
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("This sign-in needs Chrome")
                        .setMessage("This page uses a passkey / secure sign-in that Android's in-app browser can't do. "
                            + "Open it in Chrome to finish signing in — you'll come back here after.")
                        .setPositiveButton("Open in Chrome", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { openInCustomTab(u); } })
                        .setNegativeButton("Not now", null).show();
                } catch (Throwable e) {}
            } });
        }
        @JavascriptInterface public void askMediaPerm() {
            ui.post(new Runnable() { public void run() {
                try {
                    String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE;
                    if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{ p }, 81);
                } catch (Throwable e) { /* ignore */ }
            }});
        }
        @JavascriptInterface public boolean hasMediaPerm() {
            try { String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE; return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; } catch (Throwable e) { return false; }
        }
        @JavascriptInterface public String scanAllVideos() {
            if (!own(t.url)) return "[]";
            org.json.JSONArray arr = new org.json.JSONArray();
            try {
                String[] proj = { MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.MIME_TYPE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.RELATIVE_PATH };
                android.database.Cursor c2 = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC");
                if (c2 != null) {
                    int n = 0;
                    while (c2.moveToNext() && n < 2000) {
                        long idv = c2.getLong(0);
                        org.json.JSONObject o = new org.json.JSONObject();
                        o.put("name", c2.getString(1));
                        o.put("size", c2.getLong(2));
                        o.put("mime", c2.getString(3) == null ? "video/*" : c2.getString(3));
                        o.put("dur", c2.getLong(4));
                        o.put("path", c2.getString(5));
                        o.put("uri", android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, idv).toString());
                        arr.put(o); n++;
                    }
                    c2.close();
                }
            } catch (Throwable e) { /* ignore */ }
            return arr.toString();
        }
        /** Returns a small base64 JPEG thumbnail for a video uri (data: URI), or "" if none. Called lazily per row so the list stays fast. */
        @JavascriptInterface public String thumb(String uriStr) {
            if (!own(t.url) || uriStr == null) return "";
            android.graphics.Bitmap bm = null;
            try {
                android.net.Uri u = android.net.Uri.parse(uriStr);
                // API 29+: MediaStore.loadThumbnail is fast (uses cached thumbs when available)
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    try { bm = getContentResolver().loadThumbnail(u, new android.util.Size(320, 180), null); } catch (Throwable ig) {}
                }
                if (bm == null) {
                    android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                    try {
                        r.setDataSource(MainActivity.this, u);
                        bm = r.getFrameAtTime(1000000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    } finally { try { r.release(); } catch (Throwable ig) {} }
                }
                if (bm == null) return "";
                // scale down to keep the data URI small
                int tw = 320, th = Math.max(1, (int)(bm.getHeight() * (320.0 / Math.max(1, bm.getWidth()))));
                android.graphics.Bitmap sc = android.graphics.Bitmap.createScaledBitmap(bm, tw, th, true);
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                sc.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, bos);
                if (sc != bm) sc.recycle(); bm.recycle();
                return "data:image/jpeg;base64," + android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
            } catch (Throwable e) { if (bm != null) try { bm.recycle(); } catch (Throwable ig) {} return ""; }
        }
        /** A login form was submitted: offer to save the credential (any page may call this). */
        @JavascriptInterface public void pwOffer(final String user, final String pass) {
            if (t.incognito || user == null || pass == null || pass.isEmpty()) return;
            final String url = t.url;
            if (url == null || !url.startsWith("http")) return;
            if (!sp.getBoolean("pwsave", true)) return; // user turned saving off
            ui.post(new Runnable() { public void run() {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Save password?")
                    .setMessage("Save login for " + Passwords.host(url) + (user.isEmpty() ? "" : " (" + user + ")") + "?")
                    .setPositiveButton("Save", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { Passwords.save(MainActivity.this, url, user, pass); toast("Password saved"); } })
                    .setNegativeButton("Never", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { } })
                    .setNeutralButton("Not now", null)
                    .show();
            } });
        }
        /** "Fill" was tapped on the saved-login bar: put the saved login into the page's own form.
         *  The password is never handed to page scripts or ad frames; it needs a real touch in the last few seconds. */
        @JavascriptInterface public void pwFill() {
            ui.post(new Runnable() { public void run() {
                try {
                    if (t.incognito || t.url == null || !t.url.startsWith("http")) return;
                    if (System.currentTimeMillis() - t.lastTap > 4000) return;
                    org.json.JSONArray cr = Passwords.forUrl(MainActivity.this, t.url);
                    if (cr.length() == 0) return;
                    org.json.JSONObject o = cr.optJSONObject(0);
                    t.wv.evaluateJavascript("window.__vpPwDoFill&&window.__vpPwDoFill(" + org.json.JSONObject.quote(o.optString("u")) + "," + org.json.JSONObject.quote(o.optString("p")) + ")", null);
                } catch (Throwable e) { /* ignore */ }
            } });
        }

        /** Let the app's own asset pages (manga, finder, library) record a readable history entry. Guarded to asset origin. */
        @JavascriptInterface public void histAdd(String title, String url) {
            if (t.incognito || !own(t.url)) return;
            if (title == null || url == null) return;
            Store.addHistory(sp, title, url);
        }

        /** Resolve a social/video page link to a direct video URL (og:video, twitter:player:stream, or a media .mp4 in the HTML). */
        @JavascriptInterface public void resolveVideo(final int id, final String link) {
            if (!own(t.url)) { finderVid(id, ""); return; }
            new Thread(new Runnable() { public void run() {
                String found = "";
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(link).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(9000); c.setReadTimeout(9000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36");
                    c.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream()));
                    StringBuilder sb = new StringBuilder(); String ln; int cap = 0;
                    while ((ln = br.readLine()) != null && cap < 4_000_000) { sb.append(ln).append('\n'); cap += ln.length(); }
                    br.close();
                    String html = sb.toString();
                    found = firstMatch(html,
                        "property=\"og:video\"[^>]*content=\"([^\"]+)\"",
                        "property=\"og:video:url\"[^>]*content=\"([^\"]+)\"",
                        "property=\"og:video:secure_url\"[^>]*content=\"([^\"]+)\"",
                        "name=\"twitter:player:stream\"[^>]*content=\"([^\"]+)\"",
                        "\"video_url\":\"([^\"]+\\.mp4[^\"]*)\"",
                        "\"playbackUrl\":\"([^\"]+)\"",
                        "\"contentUrl\":\"([^\"]+\\.mp4[^\"]*)\"",
                        "(https?:[^\"'\\s]+\\.mp4[^\"'\\s]*)");
                    // The post's own words (caption, account, hashtags) are the best clue to the original video: hand them to the finder page.
                    try {
                        org.json.JSONObject meta = new org.json.JSONObject();
                        meta.put("t", firstMatch(html, "property=\"og:title\"[^>]*content=\"([^\"]*)\"", "content=\"([^\"]*)\"[^>]*property=\"og:title\"", "<title[^>]*>([^<]*)</title>"));
                        meta.put("d", firstMatch(html, "property=\"og:description\"[^>]*content=\"([^\"]*)\"", "content=\"([^\"]*)\"[^>]*property=\"og:description\"", "name=\"description\"[^>]*content=\"([^\"]*)\""));
                        final String mj = meta.toString(); final WebView mw = t.wv;
                        ui.post(new Runnable() { public void run() { try { mw.evaluateJavascript("window.__vpMeta&&window.__vpMeta(" + id + "," + org.json.JSONObject.quote(mj) + ")", null); } catch (Throwable e) {} } });
                    } catch (Throwable e) { /* ignore */ }
                    if (found != null) found = found.replace("\\u0026", "&").replace("\\/", "/");
                } catch (Throwable e) { found = ""; }
                finderVid(id, found == null ? "" : found);
            } }).start();
        }
        private String firstMatch(String html, String... patterns) {
            for (String p : patterns) {
                try { java.util.regex.Matcher m = java.util.regex.Pattern.compile(p).matcher(html); if (m.find()) return m.group(1); } catch (Throwable e) {}
            }
            return "";
        }
        private void finderVid(final int id, final String url) {
            final WebView w = t.wv;
            ui.post(new Runnable() { public void run() { try { w.evaluateJavascript("window.__vpVid&&window.__vpVid(" + id + "," + org.json.JSONObject.quote(url) + ")", null); } catch (Throwable e) {} } });
        }

        /** Active download tasks (for the in-app Downloads screen): [{id,name,done,total,state}]. */
        @JavascriptInterface public String dlTasks() {
            if (!own(t.url)) return "[]";
            return Downloader.tasksJson();
        }
        @JavascriptInterface public void dlPause(String id)  { if (own(t.url)) Downloader.pause(id); }
        @JavascriptInterface public void dlResume(String id) { if (own(t.url)) Downloader.resume(id, MainActivity.this); }
        @JavascriptInterface public void dlCancel(String id) { if (own(t.url)) Downloader.cancel(id, getApplicationContext()); }

        /** Durable key/value store for the app's own asset pages (home site list, manga filters), kept in app prefs so updates never wipe it. */
        /** The page script calls this only when the user taps a real link/button — authorizes a cross-site navigation. */
        @JavascriptInterface public void realTap() { t.lastRealTap = System.currentTimeMillis(); }

        @JavascriptInterface public String prefGet(String key) {
            if (!own(t.url)) return "";
            return sp.getString("kv_" + key, "");
        }
        @JavascriptInterface public void prefSet(String key, String val) {
            if (!own(t.url)) return;
            sp.edit().putString("kv_" + key, val).apply();
        }

        // ---- Per-site ad-pattern learning (on-device, private, no cloud) ----
        // The page JS records the CSS signatures of ad boxes it hides on a host, with
        // a seen-count. sitePre() returns the signatures seen >=2 times so the next
        // visit hides them BEFORE they render (no ad flash). All stored locally.
        @JavascriptInterface public String sitePre(String host) {
            if (host == null || host.isEmpty()) return "";
            return sp.getString("adlrn_" + host, "");   // "sig|count;sig|count;..."
        }
        @JavascriptInterface public void learnSel(String host, String sig) {
            try {
                if (host == null || host.isEmpty() || sig == null || sig.isEmpty()) return;
                if (sig.length() > 120) sig = sig.substring(0, 120);
                String key = "adlrn_" + host;
                String cur = sp.getString(key, "");
                // parse into sig->count, bump this one, cap total entries per host at 40
                java.util.LinkedHashMap<String,Integer> m = new java.util.LinkedHashMap<>();
                if (!cur.isEmpty()) for (String part : cur.split(";")) {
                    int bar = part.lastIndexOf('|'); if (bar <= 0) continue;
                    try { m.put(part.substring(0, bar), Integer.parseInt(part.substring(bar + 1))); } catch (Exception e) {}
                }
                Integer c = m.get(sig);
                m.put(sig, (c == null ? 0 : c) + 1);
                if (m.size() > 40) { java.util.Iterator<String> it = m.keySet().iterator(); if (it.hasNext()) { it.next(); it.remove(); } }
                StringBuilder sb = new StringBuilder();
                for (java.util.Map.Entry<String,Integer> e : m.entrySet()) sb.append(e.getKey()).append('|').append(e.getValue()).append(';');
                sp.edit().putString(key, sb.toString()).apply();
            } catch (Throwable e) { /* ignore */ }
        }

        @JavascriptInterface public String savedList(String key) {
            if (!own(t.url)) return "[]";
            if (!"hist".equals(key) && !"bm".equals(key)) return "[]";
            return Store.get(sp, key).toString();
        }
        @JavascriptInterface public void savedOpen(String url) {
            if (!own(t.url) || url == null) return;
            final String u = url;
            ui.post(new Runnable() { public void run() { if (cur != null) { cur.lastTap = System.currentTimeMillis(); cur.pageHost = null; cur.navOkUntil = System.currentTimeMillis() + 8000; cur.wv.loadUrl(u); } } });
        }
        @JavascriptInterface public void savedClear(String key) {
            if (!own(t.url)) return;
            if ("hist".equals(key) || "bm".equals(key)) sp.edit().putString(key, "[]").apply();
        }
        @JavascriptInterface public String listDownloads() {
            if (!own(t.url)) return "[]";
            org.json.JSONArray arr = new org.json.JSONArray();
            try {
                String[] proj = { MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_ADDED };
                String sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
                android.database.Cursor cur2 = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, new String[]{ "%VideoPlus%" }, MediaStore.MediaColumns.DATE_ADDED + " DESC");
                if (cur2 != null) {
                    while (cur2.moveToNext()) {
                        long idv = cur2.getLong(0);
                        org.json.JSONObject o = new org.json.JSONObject();
                        o.put("id", idv);
                        o.put("name", cur2.getString(1));
                        o.put("size", cur2.getLong(2));
                        o.put("mime", cur2.getString(3) == null ? "video/*" : cur2.getString(3));
                        o.put("uri", android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, idv).toString());
                        arr.put(o);
                    }
                    cur2.close();
                }
                // also scan the file folder for mp4 saved by the parallel downloader
                java.io.File dir = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "VideoPlus");
                java.io.File[] fl = dir.listFiles();
                if (fl != null) for (java.io.File f : fl) {
                    if (!f.isFile()) continue;
                    boolean seen = false;
                    for (int i = 0; i < arr.length(); i++) if (f.getName().equals(arr.getJSONObject(i).optString("name"))) { seen = true; break; }
                    if (seen) continue;
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("name", f.getName()); o.put("size", f.length());
                    o.put("mime", f.getName().endsWith(".mp4") ? "video/mp4" : "video/*");
                    o.put("uri", androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f).toString());
                    arr.put(o);
                }
            } catch (Throwable e) { /* ignore */ }
            return arr.toString();
        }
        @JavascriptInterface public void playDownload(final String uri, final String mime) {
            if (!own(t.url) || uri == null) return;
            ui.post(new Runnable() { public void run() {
                try {
                    Intent in = new Intent(MainActivity.this, PlayerActivity.class);
                    in.setData(Uri.parse(uri));
                    in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(in);
                } catch (Throwable e) {
                    try { Intent x = new Intent(Intent.ACTION_VIEW); x.setDataAndType(Uri.parse(uri), mime == null ? "video/*" : mime); x.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); startActivity(Intent.createChooser(x, "Play with")); } catch (Throwable e2) { toast("No player available"); }
                }
            }});
        }
        @JavascriptInterface public void deleteDownload(String uri) {
            if (!own(t.url) || uri == null) return;
            try { getContentResolver().delete(Uri.parse(uri), null, null); } catch (Throwable e) { try { new java.io.File(Uri.parse(uri).getPath()).delete(); } catch (Throwable x) {} }
        }
        /** Copy text for the app's own pages (finder "Ask AI" prompt). */
        @JavascriptInterface public void copyText(String txt) {
            if (!own(t.url) || txt == null) return;
            try { ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("prompt", txt)); } catch (Throwable e) { /* ignore */ }
        }
        // Auto-scan logger: each page reports {host,path,hidden,slipped,learned}.
        // We accumulate per-site totals into TODAY's bucket; it rolls over by date.
        @JavascriptInterface public void scanLog(String json) {
            try {
                org.json.JSONObject o = new org.json.JSONObject(json);
                String host = o.optString("host", ""); if (host.isEmpty()) return;
                int hidden = o.optInt("hidden", 0), slipped = o.optInt("slipped", 0);
                Diag.scan(MainActivity.this, host, hidden, slipped);
            } catch (Throwable e) { /* ignore */ }
        }
        // A page reports a non-ad problem (slow load, layout black-space, player
        // slow, subtitles failed, etc.) into today's issue log for the daily report.
        // The page detected its OWN content was broken while the blocker was on -> relax
        // the blocker for this site permanently, then reload once so it loads clean.
        @JavascriptInterface public void selfHeal() {
            try {
                if (t == null || t.url == null || !t.url.startsWith("http")) return;
                if (t.clean) return;                            // already full clean here
                if (AdBlock.isRelaxed(t.url)) return;           // already relaxed - give it a chance
                final String u = t.url;
                AdBlock.relaxSite(u);                           // step 1: relax the blocker for this site (persisted)
                ui.post(new Runnable() { public void run() {
                    toast("Fixing site — loading it clean");
                    if (cur != null) cur.wv.reload();
                } });
            } catch (Throwable e) {}
        }
        // Page health verdict from the injected script -> drives the auto-profile ladder.
        @JavascriptInterface public void tuneNow() { ui.post(new Runnable() { public void run() { startTuneRun(false); } }); }
        // Diagnose the CURRENT live site on demand: gather the full picture (ads, video,
        // downloadable media, broken images, speed, profile) and show it.
        @JavascriptInterface public void diagnoseSite() {
            ui.post(new Runnable() { public void run() {
                try {
                    // diagnose the current web tab, or the most recent http tab (diag.html is
                    // an app page, so fall back to the last real site the user was on)
                    Tab web = (cur != null && cur.url != null && cur.url.startsWith("http")) ? cur : null;
                    if (web == null) { for (int i = tabs.size() - 1; i >= 0; i--) { Tab tb = tabs.get(i); if (tb.url != null && tb.url.startsWith("http")) { web = tb; break; } } }
                    if (web == null) { toast("Open a website first, then diagnose"); return; }
                    final Tab wt = web;
                    final String site = wt.url;
                    final int prof = wt.profile < 0 ? 0 : wt.profile;
                    wt.wv.evaluateJavascript(SiteTester.liveHealthJs(), new android.webkit.ValueCallback<String>() {
                        public void onReceiveValue(String v) {
                            String rep = SiteTester.describeSite(site, prof, v, AdBlock.isRelaxed(site), ab(wt));
                            new AlertDialog.Builder(MainActivity.this)
                                .setTitle("Site diagnosis")
                                .setMessage(rep)
                                .setPositiveButton("Copy", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w2) {
                                    try { ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("site diag", rep)); toast("Copied"); } catch (Throwable e) {} } })
                                .setNegativeButton("Close", null).show();
                        }
                    });
                } catch (Throwable e) {}
            } });
        }
        @JavascriptInterface public String tuneReport() { return SiteTester.lastReport(MainActivity.this); }
        @JavascriptInterface public void pageHealth(String json) {
            try {
                final boolean ok = new org.json.JSONObject(json).optBoolean("ok", true);
                final Tab tb = t;
                ui.post(new Runnable() { public void run() { onPageHealth(tb, ok); } });
            } catch (Throwable e) {}
        }
        @JavascriptInterface public void issueLog(String kind, String detail) {
            try {
                String h = "";
                if (t != null && t.url != null) { try { h = Uri.parse(t.url).getHost(); } catch (Exception e) {} }
                Diag.issue(MainActivity.this, kind, h == null ? "" : h, detail);
            } catch (Throwable e) {}
        }
        @JavascriptInterface public String diag() {
            if (!own(t.url)) return "";
            String tune = SiteTester.lastReport(MainActivity.this);
            String tuneBlock = (tune != null && tune.startsWith("===")) ? "\n" + tune + "\n" : "";
            return (lastPageReport.isEmpty() ? "" : lastPageReport + "\n") + Diag.report() + tuneBlock;
        }
        // One-tap share of the report via the Android share sheet (WhatsApp, Gmail, etc.)
        @JavascriptInterface public void diagShare(final String txt) {
            if (!own(t.url) || txt == null) return;
            ui.post(new Runnable() { public void run() { try {
                Intent sh = new Intent(Intent.ACTION_SEND); sh.setType("text/plain");
                sh.putExtra(Intent.EXTRA_SUBJECT, "Pacheriya Browser diagnostics");
                sh.putExtra(Intent.EXTRA_TEXT, txt);
                startActivity(Intent.createChooser(sh, "Share diagnostics"));
            } catch (Throwable e) { toast("Could not share"); } } });
        }
        @JavascriptInterface public void diagClear() { if (own(t.url)) Diag.clear(); }
        @JavascriptInterface public void diagCopy(String txt) { if (!own(t.url)) return; try { android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE); cm.setPrimaryClip(android.content.ClipData.newPlainText("diagnostics", txt)); toast("Diagnostics copied - paste it to Claude"); } catch (Throwable e) { toast("Could not copy"); } }
        @JavascriptInterface public void webfetch(final int id, final String url) { webget(id, url, false); }
        /** Same, but returns the raw HTML: the Assistant needs the links of a search-results page (the cleaned text has none). */
        @JavascriptInterface public void webraw(final int id, final String url) { webget(id, url, true); }
        private void webget(final int id, final String url, final boolean raw) {
            if (!own(t.url) || url == null) return;
            Diag.bump("assistant_searches");
            final WebView wv = t.wv;
            new Thread(new Runnable() {
                public void run() {
                    String out = "";
                    try { out = Assistant.fetch(url, raw); } catch (Throwable e) { out = ""; }
                    final String fo = out == null ? "" : out;
                    ui.post(new Runnable() { public void run() { try { wv.evaluateJavascript("window.__vpWeb&&window.__vpWeb(" + id + "," + org.json.JSONObject.quote(fo) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            }).start();
        }
        @JavascriptInterface public void frameText(final int id, final String b64) {
            if (!own(t.url) || b64 == null) return;
            final WebView wv = t.wv;
            ocrPool.execute(new Runnable() {
                public void run() {
                    String out = "";
                    try { out = Ocr.readText(android.util.Base64.decode(b64, android.util.Base64.DEFAULT)); } catch (Throwable e) { out = ""; }
                    final String fo = out == null ? "" : out;
                    ui.post(new Runnable() { public void run() { try { wv.evaluateJavascript("window.__vpTxt&&window.__vpTxt(" + id + "," + org.json.JSONObject.quote(fo) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            });
        }
        @JavascriptInterface public void upload(final int id, final String b64) {
            if (!own(t.url) || b64 == null) return;
            final WebView wv = t.wv;
            new Thread(new Runnable() {
                public void run() {
                    String out = "";
                    try {
                        byte[] img = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                        out = catbox(img);
                    } catch (Throwable e) { out = "ERR:" + e.getClass().getSimpleName(); }
                    final String fu = out == null ? "" : out;
                    ui.post(new Runnable() { public void run() { try { wv.evaluateJavascript("window.__vpUp&&window.__vpUp(" + id + "," + org.json.JSONObject.quote(fu) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            }).start();
        }
        @JavascriptInterface public void dl(final String u) { if (u == null || u.isEmpty() || t.url == null || !t.url.startsWith("https://appassets.androidplatform.net/")) return; // only the built-in PDF viewer may start a download this way
            ui.post(new Runnable() { public void run() { Downloader.direct(MainActivity.this, u, t.wv.getSettings().getUserAgentString(), t.url, null); toast("Downloading PDF"); } }); }
        /** Download a media URL and save it as a normal file: video→.mp4, audio→.mp3, image→.jpg.
         *  kind is "video" | "audio" | "image"; the page can only ask this from the current page's own context. */
        @JavascriptInterface public void dlAs(final String url, final String kind) {
            if (url == null || url.isEmpty()) return;
            final String ua = t.wv.getSettings().getUserAgentString(), ref = t.url;
            ui.post(new Runnable() { public void run() {
                try {
                    String base = URLUtil.guessFileName(url, null, null);
                    int dot = base.lastIndexOf('.'); if (dot > 0) base = base.substring(0, dot);
                    if (base == null || base.isEmpty() || base.equals("downloadfile")) base = "video_" + System.currentTimeMillis();
                    if ("image".equals(kind)) {
                        new Thread(new Runnable() { public void run() { saveImageAsJpg(url, ua, ref, fnBase(url)); } }).start();
                        toast("Saving image as JPG");
                    } else if (url.contains(".m3u8")) {
                        Downloader.hls(MainActivity.this, url, ua, ref, base);   // HLS → MP4 via MediaMuxer
                        toast("Saving as MP4");
                    } else if ("video".equals(kind) && url.matches("(?i).*\\.(webm|mkv|mov|m4v|ts)(\\?|#|$).*")) {
                        // not already MP4: download, then repackage into a real .mp4 with Android's muxer (true conversion, no rename)
                        Downloader.toMp4(MainActivity.this, url, ua, ref, base);
                        toast("Converting to MP4…");
                    } else if ("audio".equals(kind) && url.matches("(?i).*\\.(m4a|aac|ogg|wav|opus)(\\?|#|$).*")) {
                        Downloader.toMp3(MainActivity.this, url, ua, ref, base);
                        toast("Converting to MP3…");
                    } else {
                        String ext = "audio".equals(kind) ? ".mp3" : ".mp4";
                        Downloader.direct(MainActivity.this, url, ua, ref, base + ext);
                        toast("Saving as " + ext.substring(1).toUpperCase());
                    }
                } catch (Throwable e) { toast("Could not start the download"); }
            } });
        }
        // vp-core.js hands the page's downloadable sources here. We store them on
        // the tab and show the count on the NATIVE toolbar icon — no page/tab space.
        @JavascriptInterface public void dlFound(final String json) {
            if (json == null) return;
            ui.post(new Runnable() { public void run() {
                try {
                    org.json.JSONArray arr = new org.json.JSONArray(json);
                    // MERGE, never clear: the media sniffer (addMedia) also fills
                    // t.entries with the real playing stream, often a blob/HLS the
                    // DOM scan can't see. Drop only the PREVIOUS finder entries, keep
                    // every sniffer entry, then add finder URLs not already present.
                    for (java.util.Iterator<Entry> it = t.entries.iterator(); it.hasNext(); ) {
                        Entry e = it.next();
                        if (e.opts != null && e.opts.size() == 1 && e.opts.get(0).finder) it.remove();
                    }
                    java.util.HashSet<String> have = new java.util.HashSet<String>();
                    for (Entry e : t.entries) if (e.url != null) have.add(e.url);
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject o = arr.getJSONObject(i);
                        String u = o.optString("u", ""); if (u.isEmpty() || have.contains(u)) continue;
                        have.add(u);
                        String k = o.optString("k", "video");
                        String q = o.optString("q", ""), lbl = o.optString("label", "");
                        Opt op = new Opt();
                        op.url = u; op.hls = u.contains(".m3u8"); op.tag = k; op.finder = true;
                        String out = "audio".equals(k) ? "MP3" : "image".equals(k) ? "JPG" : "MP4";
                        op.label = out + (q.isEmpty() ? "" : "  ·  " + q) + (lbl.isEmpty() ? "" : "  ·  " + lbl);
                        Entry e = new Entry(); e.url = u; e.opts = new java.util.ArrayList<Opt>(); e.opts.add(op);
                        t.entries.add(e);
                    }
                    refreshBadge();
                } catch (Throwable e) { /* ignore malformed */ }
            } });
        }
        @JavascriptInterface public void trAsync(final int id, final String text, final String tl) {
            new Thread(new Runnable() {
                public void run() {
                    String res = transMulti(text, tl);
                    final String r = res == null ? "" : res;
                    ui.post(new Runnable() { public void run() { try { t.wv.evaluateJavascript("window.__vpTr&&window.__vpTr(" + id + "," + org.json.JSONObject.quote(r) + ")", null); } catch (Exception e) { /* ignore */ } } });
                }
            }).start();
        }
        @JavascriptInterface public void playing(boolean p) { if (p) lastPlayTs = SystemClock.uptimeMillis(); }
    }

    /** Translate text, trying several endpoints in order so one blocked/unreachable
     *  host on the user's network doesn't kill translation. Returns null on total failure. */
    private String transMulti(String text, String tl) {
        // 1) Google gtx via GET (most reliable; works on most networks)
        String[] googleHosts = { "https://translate.googleapis.com", "https://clients5.google.com", "https://translate.google.com" };
        for (String host : googleHosts) {
            try {
                String url = host + "/translate_a/single?client=gtx&sl=auto&tl=" + Uri.encode(tl) + "&dt=t&q=" + Uri.encode(text);
                String body = httpGet(url, 9000);
                if (body != null && body.startsWith("[")) {
                    org.json.JSONArray segs = new org.json.JSONArray(body).getJSONArray(0);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < segs.length(); i++) sb.append(segs.getJSONArray(i).optString(0, ""));
                    if (sb.length() > 0) return sb.toString();
                }
            } catch (Throwable e) { /* try next */ }
        }
        // 2) MyMemory fallback (different provider, different network path)
        try {
            String url = "https://api.mymemory.translated.net/get?q=" + Uri.encode(text) + "&langpair=" + Uri.encode("auto|" + tl);
            String body = httpGet(url, 9000);
            if (body != null && body.startsWith("{")) {
                org.json.JSONObject o = new org.json.JSONObject(body);
                String t = o.optJSONObject("responseData") != null ? o.getJSONObject("responseData").optString("translatedText", "") : "";
                if (t.length() > 0) return t;
            }
        } catch (Throwable e) { /* give up */ }
        return null;
    }

    private String httpGet(String url, int timeout) {
        java.net.HttpURLConnection h = null;
        try {
            h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            h.setConnectTimeout(timeout);
            h.setReadTimeout(timeout);
            h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36");
            h.setRequestProperty("Accept", "*/*");
            if (h.getResponseCode() != 200) return null;
            java.io.InputStream in = h.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable e) { return null; }
        finally { if (h != null) try { h.disconnect(); } catch (Throwable e) {} }
    }

    private void addMedia(final Tab t, final String u) {
        if (u.startsWith("blob:") || t.media.contains(u) || t.entries.size() >= 12) return;
        if (u.toLowerCase().matches(".*(preview|thumb|sprite|teaser|trailer|storyboard|/gif/|\\.gif).*")) return;
        t.media.add(u);
        if (t.media.size() > 40) t.media.remove(0);
        final Entry en = new Entry();
        en.url = u;
        t.entries.add(en);
        t.pending++;
        final int g = t.gen;
        final String ua = t.wv.getSettings().getUserAgentString();
        final String ref = t.url;
        if (t == cur) rebuildPanel();
        ui.postDelayed(new Runnable() { public void run() { resolver.execute(new Runnable() {
            public void run() {
                final List<Opt> opts = new ArrayList<Opt>();
                final List<String> vurls = new ArrayList<String>();
                boolean master = false;
                String low = u.toLowerCase();
                try {
                    if (low.contains(".m3u8")) {
                        List<Downloader.Variant> vs = Downloader.variants(u, ua, ref);
                        master = vs.size() > 1;
                        for (int i = 0; i < vs.size() && i < 8; i++) {
                            Downloader.Variant v = vs.get(i);
                            v.dur = Downloader.duration(v.url, ua, ref);
                            Opt o = new Opt();
                            o.hls = true; o.url = v.url; o.tag = v.q;
                            String sz = (v.bw > 0 && v.dur > 0) ? "  \u2022  ~" + mb((long) (v.bw / 8.0 * v.dur)) : "";
                            String br = v.bw > 0 ? "  \u2022  " + String.format(java.util.Locale.US, "%.1f", v.bw / 1000000.0) + " Mbps" : "";
                            o.label = ("Original".equals(v.q) ? "Video (best available)" : v.q) + br + sz + "  \u2022  stream";
                            opts.add(o);
                            if (master) vurls.add(v.url);
                        }
                    } else if (low.contains(".mpd")) {
                        // DASH not supported for saving yet: show nothing
                    } else {
                        long sz = Downloader.size(u, ua, ref);
                        if (sz < 0 || sz >= 300 * 1024) {
                            Opt o = new Opt();
                            o.url = u;
                            java.util.regex.Matcher m = Pattern.compile("(?i)(\\d{3,4})p").matcher(u);
                            String q = m.find() ? m.group(1) + "p" : "video";
                            o.tag = q;
                            String ext = "FILE";
                            java.util.regex.Matcher m2 = Pattern.compile("(?i)\\.([a-z0-9]{2,4})(\\?|#|$)").matcher(Uri.parse(u).getPath() == null ? "" : Uri.parse(u).getPath());
                            if (m2.find()) ext = m2.group(1).toUpperCase();
                            o.label = ext + ("video".equals(q) ? "" : "  \u2022  " + q) + (sz > 0 ? "  \u2022  " + mb(sz) : "");
                            opts.add(o);
                        }
                    }
                } catch (Exception ex) {
                    Opt o = new Opt();
                    o.url = u; o.hls = low.contains(".m3u8");
                    o.label = "Video (could not read qualities)";
                    opts.add(o);
                }
                final boolean fm = master;
                ui.post(new Runnable() { public void run() { applyResolved(t, g, en, opts, fm ? vurls : null); } });
            }
        }); } }, 1500);
    }

    private static String mb(long b) {
        if (b >= 1048576L * 1024) return String.format(java.util.Locale.US, "%.1f GB", b / 1073741824.0);
        return String.format(java.util.Locale.US, "%d MB", Math.max(1, b / 1048576L));
    }

    private void applyResolved(Tab t, int g, Entry e, List<Opt> opts, List<String> variantUrls) {
        if (t.gen != g) return;
        if (t.pending > 0) t.pending--;
        e.opts = opts;
        if (variantUrls != null) {
            t.covered.addAll(variantUrls);
            for (Entry x : t.entries) if (x != e && t.covered.contains(x.url)) x.hidden = true;
        } else if (t.covered.contains(e.url)) e.hidden = true;
        // Do NOT auto-open the panel - it took screen space without the user tapping.
        // The toolbar download icon shows the count; the panel opens only on tap.
        if (t == cur) rebuildPanel();
    }

    private int visibleOpts(Tab t) {
        int n = 0;
        for (Entry e : t.entries) if (!e.hidden && e.opts != null) n += e.opts.size();
        return n;
    }

    private void refreshBadge() { rebuildPanel(); }

    private void rebuildPanel() {
        if (dlPanel == null) return;
        final Tab t = cur;
        if (t == null || inPip || immersive || customView != null) { dlPanel.setVisibility(View.GONE); dlIcon.setVisibility(View.GONE); return; }
        int n = visibleOpts(t);
        dlIcon.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        dlBadge.setText(String.valueOf(n));
        if (n == 0 || !t.panelOpen) { dlPanel.setVisibility(View.GONE); return; }
        dlPanel.setVisibility(View.VISIBLE);
        dlHead.setText(n == 0 ? "\u2B07  Finding video qualities..." : "\u2B07  " + n + " download option" + (n > 1 ? "s" : "") + "   " + (t.panelOpen ? "\u25B2" : "\u25BC"));
        dlList.removeAllViews();
        dlScroll.setVisibility(t.panelOpen && n > 0 ? View.VISIBLE : View.GONE);
        if (!t.panelOpen) return;
        for (Entry e : t.entries) {
            if (e.hidden || e.opts == null) continue;
            for (final Opt o : e.opts) {
                TextView r = new TextView(this);
                r.setText(o.label);
                r.setTextColor(Color.WHITE);
                r.setTextSize(15);
                r.setPadding(dp(20), dp(13), dp(16), dp(13));
                r.setBackgroundColor(0xFF262635);
                r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    if (o.finder) { t.panelOpen = false; rebuildPanel(); new Bridge(t).dlAs(o.url, o.tag); }
                    else startOpt(t, o);
                } });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = 1;
                dlList.addView(r, lp);
            }
        }
    }

    private void startOpt(Tab t, Opt o) {
        String ua = t.wv.getSettings().getUserAgentString();
        String nm = safeName(t.title) + "_" + o.tag;
        if (o.hls) Downloader.hls(getApplicationContext(), o.url, ua, t.url, nm);
        else Downloader.direct(this, o.url, ua, t.url, null);
        t.panelOpen = false;
        rebuildPanel();
        toast("Download started - see notification");
    }

    private void setPlaying(boolean p) {
        playing = p;
        if (p) BgService.acquire(this); else BgService.release(this);
        updatePipParams();
    }

    private void updatePipParams() {
        try {
            PictureInPictureParams.Builder pb2 = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9));
            if (Build.VERSION.SDK_INT >= 31) pb2.setAutoEnterEnabled(playing);
            setPictureInPictureParams(pb2.build());
        } catch (Throwable e) { /* ignore */ }
    }

    // ---------------- downloads ----------------
    private static String shortName(String u) {
        try {
            Uri p = Uri.parse(u);
            String last = p.getLastPathSegment();
            return (last == null ? "video" : last) + "  \u2022  " + p.getHost();
        } catch (Exception e) { return u; }
    }

    private void showMediaList() {
        if (cur == null || cur.media.isEmpty()) return;
        final List<String> list = new ArrayList<String>(cur.media);
        String[] items = new String[list.size()];
        for (int i = 0; i < items.length; i++) items[i] = shortName(list.get(i));
        new AlertDialog.Builder(this).setTitle("Videos found on this page")
            .setItems(items, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) { startDownload(list.get(which)); }
            }).show();
    }

    private String safeName(String title) {
        String n = title == null ? "video" : title.replaceAll("[^A-Za-z0-9 _.()-]", "").trim();
        if (n.isEmpty()) n = "video";
        if (n.length() > 60) n = n.substring(0, 60);
        return n + "_" + (System.currentTimeMillis() % 100000);
    }

    private void startDownload(final String u) {
        final String ua = cur.wv.getSettings().getUserAgentString();
        final String ref = cur.url;
        final String name = safeName(cur.title);
        String low = u.toLowerCase();
        if (low.contains(".m3u8")) {
            toast("Reading stream...");
            new Thread(new Runnable() {
                public void run() {
                    try {
                        final List<Downloader.Variant> vs = Downloader.variants(u, ua, ref);
                        ui.post(new Runnable() { public void run() { pickVariant(vs, ua, ref, name); } });
                    } catch (final Exception e) {
                        ui.post(new Runnable() { public void run() { toast("Cannot read stream: " + e.getMessage()); } });
                    }
                }
            }).start();
        } else if (low.contains(".mpd")) {
            toast("DASH (.mpd) streams are not supported yet");
        } else {
            Downloader.direct(this, u, ua, ref, null);
        }
    }

    private void pickVariant(final List<Downloader.Variant> vs, final String ua, final String ref, final String name) {
        if (vs.isEmpty()) { toast("No video found in stream"); return; }
        if (vs.size() == 1) {
            Downloader.hls(getApplicationContext(), vs.get(0).url, ua, ref, name);
            return;
        }
        String[] items = new String[vs.size()];
        for (int i = 0; i < items.length; i++) items[i] = vs.get(i).label;
        new AlertDialog.Builder(this).setTitle("Choose quality")
            .setItems(items, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    Downloader.hls(getApplicationContext(), vs.get(which).url, ua, ref, name);
                }
            }).show();
    }

    // ---------------- navigation / menu ----------------
    private void go(String in) {
        String q = in.trim();
        q = q.contains(" ") ? q.replaceAll("[\\r\\n\\t]+", " ") : q.replaceAll("[\\r\\n\\t]", "");
        if (q.isEmpty() || cur == null) return;
        String url;
        if (q.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) url = q;
        else if (q.startsWith("magnet:")) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(q))); } catch (Exception e) { toast("No torrent app installed"); }
            return;
        }
        else if (!q.contains(" ") && q.contains(".")) {
            /* local network addresses (cameras, routers, NAS) usually speak plain http, not https */
            String hostpart = q.split("[/:?#]", 2)[0];
            boolean local = hostpart.matches("(10|127)\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}")
                || hostpart.matches("192\\.168\\.\\d{1,3}\\.\\d{1,3}")
                || hostpart.matches("172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}")
                || hostpart.endsWith(".local") || hostpart.equals("localhost")
                || hostpart.matches("[0-9.]+");
            url = (local ? "http://" : "https://") + q;
            if (local) cur.altScheme = "https://" + q;
        }
        else url = searchBase() + Uri.encode(q);
        final String hh = hostOf(url);
        if (hh != null) new Thread(new Runnable() { public void run() { try { java.net.InetAddress.getAllByName(hh); } catch (Exception e) { /* ignore */ } } }).start();
        if (sp.getBoolean("safebrowse", true) && Security.isDangerousHost(url)) { warnDanger(url); return; }
        cur.lastTap = System.currentTimeMillis(); cur.pageHost = null; // user-initiated: accept the destination
        cur.navOkUntil = System.currentTimeMillis() + 8000;
        cur.wv.loadUrl(upgrade(cur, url));
    }

    private String fnBase(String url) {
        try { String b = URLUtil.guessFileName(url, null, null); int d = b.lastIndexOf('.'); if (d > 0) b = b.substring(0, d); if (b == null || b.isEmpty()) b = "image"; return b; }
        catch (Throwable e) { return "image_" + System.currentTimeMillis(); }
    }
    /** Fetch any image (webp/png/…) and re-save it as a .jpg in Downloads/VideoPlus. */
    private void saveImageAsJpg(String url, String ua, String ref, String base) {
        java.io.InputStream in = null;
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            h.setConnectTimeout(12000); h.setReadTimeout(20000); h.setInstanceFollowRedirects(true);
            if (ua != null) h.setRequestProperty("User-Agent", ua);
            if (ref != null && ref.startsWith("http")) h.setRequestProperty("Referer", ref);
            if (h.getResponseCode() >= 400) { runOnUiThread(new Runnable(){ public void run(){ toast("Image download failed"); } }); return; }
            in = h.getInputStream();
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
            if (bm == null) { runOnUiThread(new Runnable(){ public void run(){ toast("That image could not be read"); } }); return; }
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, base + ".jpg");
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/VideoPlus");
            android.net.Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return;
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, os); os.close(); bm.recycle();
            runOnUiThread(new Runnable(){ public void run(){ toast("Saved image to Downloads/VideoPlus"); } });
        } catch (Throwable e) {
            runOnUiThread(new Runnable(){ public void run(){ toast("Image download failed"); } });
        } finally { try { if (in != null) in.close(); } catch (Throwable e) {} }
    }

    /** The app's own bundled pages — trusted for the sensitive JS bridge. Both schemes serve the same asset files. */
    private boolean own(String u) { return u != null && (u.startsWith("file:///android_asset/") || u.startsWith("https://appassets.androidplatform.net/assets/")); }

    /** True when the ad blocker should run for this tab (global switch on AND this site is not on the per-site allow list). */
    private boolean ab(Tab t) {
        if (t != null && (t.adOff || t.clean || t.cf)) return false;   // t.cf: a Cloudflare/bot challenge is running — don't block anything
        // TIER 1: never ad-block on secure sites (bank/payment/gov) - leave them untouched.
        if (t != null && (isSecureHost(t.pageHost) || isSecureHost(hostOf(t.url)))) return false;
        return adblock;
    }
    private boolean curHostAllowsAds() { return cur != null && adAllowed(hostOf(cur.url)); }
    /** Toggle the current site on/off the ad-blocker allow list. */
    private void toggleAdsThisSite() {
        if (cur == null || cur.url == null) return;
        String r = reg(hostOf(cur.url));
        if (r == null || r.isEmpty()) { toast("Open a website first"); return; }
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String s : sp.getString("ad_allow", "").split(",")) if (!s.isEmpty()) set.add(s);
        if (set.contains(r)) { set.remove(r); toast("Ad blocker ON again for " + r); }
        else { set.add(r); toast("Ads allowed on " + r + " (so its video plays)"); }
        sp.edit().putString("ad_allow", android.text.TextUtils.join(",", set)).apply();
        if (cur != null) cur.wv.reload();
    }
    /** Is this host on the user's "allow ads on this site" list? */
    private boolean adAllowed(String host) {
        if (host == null) return false;
        String set = sp.getString("ad_allow", "");
        String r = reg(host);
        for (String s : set.split(",")) if (!s.isEmpty() && (s.equals(r) || s.equals(host))) return true;
        return false;
    }

    /** Registrable host (last two labels) so sub.site.com and site.com count as the same site for the redirect guard. */
    private String reg(String host) {
        if (host == null) return "";
        host = host.toLowerCase();
        String[] p = host.split("\\.");
        if (p.length <= 2) return host;
        return p[p.length - 2] + "." + p[p.length - 1];
    }

    private void goBack() {
        if (cur != null && cur.wv.canGoBack()) {
            cur.wv.goBack();
            // If we land on our data: error page, skip it (go back once more, or
            // reload the real URL) so Back never strands the user on a blank page.
            final Tab b = cur;
            ui.postDelayed(new Runnable() { public void run() {
                if (b != cur || b.wv == null) return;
                String u = b.wv.getUrl();
                if (u != null && u.startsWith("data:")) {
                    if (b.wv.canGoBack()) b.wv.goBack();
                    else if (b.url != null && b.url.startsWith("http")) b.wv.loadUrl(b.url);
                }
            } }, 350);
        } else if (tabs.size() > 1) closeTab(cur);
    }

    private View menuItem(final PopupWindow pop, String icon, String label, final int id) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(13), dp(16), dp(13));
        android.util.TypedValue tvv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvv, true);
        row.setBackgroundResource(tvv.resourceId);
        TextView ic = new TextView(this);
        ic.setText(icon); ic.setTextSize(16); ic.setGravity(Gravity.CENTER); ic.setTextColor(0xFFFFC233);
        TextView tx = new TextView(this);
        tx.setText(label); tx.setTextColor(id == 17 ? 0xFFFF8A80 : Color.WHITE); tx.setTextSize(15); tx.setSingleLine(true);
        row.addView(ic, new LinearLayout.LayoutParams(dp(30), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams txp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        txp.leftMargin = dp(12);
        row.addView(tx, txp);
        if (id != 0) row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pop.dismiss(); menuAction(id); } });
        return row;
    }

    /** Round quick-action icon button for the menu's top row (Chrome-style). */
    private TextView quickIcon(final PopupWindow pop, String glyph, int size, boolean enabled, final Runnable act) {
        TextView b = new TextView(this);
        b.setText(glyph); b.setTextSize(size); b.setGravity(Gravity.CENTER);
        b.setTextColor(enabled ? 0xFFFFC233 : 0xFF55555E);
        GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(0xFF26262F);
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(46), dp(46));
        lp.setMargins(dp(10), 0, dp(10), 0);
        b.setLayoutParams(lp);
        if (enabled) b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pop.dismiss(); act.run(); } });
        return b;
    }

    /** Address-bar autocomplete from history + bookmarks; tapping a suggestion loads it. */
    private void setupUrlSuggestions() {
        final android.widget.AutoCompleteTextView ac = (android.widget.AutoCompleteTextView) urlBox;
        final java.util.List<String[]> pool = new java.util.ArrayList<>(); // [display, url]
        final android.widget.ArrayAdapter<String[]> ad = new android.widget.ArrayAdapter<String[]>(this, 0) {
            android.widget.Filter f;
            @Override public int getCount() { return shown.size(); }
            @Override public String[] getItem(int i) { return shown.get(i); }
            java.util.List<String[]> shown = new java.util.ArrayList<>();
            @Override public View getView(int i, View cv, ViewGroup p) {
                LinearLayout row = new LinearLayout(MainActivity.this); row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(14), dp(9), dp(14), dp(9)); row.setBackgroundColor(0xFF1E1E2A);
                String[] it = shown.get(i);
                TextView a = new TextView(MainActivity.this); a.setText(it[0]); a.setTextColor(Color.WHITE); a.setTextSize(14); a.setSingleLine(true); a.setEllipsize(android.text.TextUtils.TruncateAt.END);
                TextView b = new TextView(MainActivity.this); b.setText(it[1]); b.setTextColor(0xFF8A8A96); b.setTextSize(12); b.setSingleLine(true); b.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(a); row.addView(b); return row;
            }
            @Override public android.widget.Filter getFilter() {
                if (f == null) f = new android.widget.Filter() {
                    @Override protected FilterResults performFiltering(CharSequence cs) {
                        java.util.List<String[]> out = new java.util.ArrayList<>();
                        String q = cs == null ? "" : cs.toString().trim().toLowerCase();
                        if (!q.isEmpty()) {
                            java.util.Set<String> seen = new java.util.HashSet<>();
                            for (String[] e : pool) {
                                if (out.size() >= 8) break;
                                if ((e[0].toLowerCase().contains(q) || e[1].toLowerCase().contains(q)) && seen.add(e[1])) out.add(e);
                            }
                            // offer a web-search suggestion as the last row
                            out.add(new String[]{"Search “" + cs + "”", "__search__:" + cs});
                        }
                        FilterResults r = new FilterResults(); r.values = out; r.count = out.size(); return r;
                    }
                    @Override protected void publishResults(CharSequence cs, FilterResults r) {
                        shown = (java.util.List<String[]>) (r.values == null ? new java.util.ArrayList<>() : r.values);
                        notifyDataSetChanged();
                    }
                };
                return f;
            }
        };
        ac.setThreshold(1);
        ac.setAdapter(ad);
        ac.setDropDownBackgroundDrawable(new ColorDrawable(0xFF1E1E2A));
        ac.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> parent, View v, int pos, long id) {
                String[] it = ad.getItem(pos);
                String u = it[1];
                if (u.startsWith("__search__:")) go(u.substring(11)); else go(u);
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                imm.hideSoftInputFromWindow(urlBox.getWindowToken(), 0);
                urlBox.clearFocus();
            }
        });
        // (re)load the suggestion pool from history + bookmarks whenever the box gains focus
        ac.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) {
                if (!has) return;
                pool.clear();
                try {
                    org.json.JSONArray bm = Store.get(sp, "bm");
                    for (int i = 0; i < bm.length(); i++) { org.json.JSONObject o = bm.optJSONObject(i); if (o != null) pool.add(new String[]{"★ " + o.optString("t", o.optString("u")), o.optString("u")}); }
                    org.json.JSONArray h = Store.get(sp, "hist");
                    for (int i = h.length() - 1; i >= 0 && pool.size() < 400; i--) { org.json.JSONObject o = h.optJSONObject(i); if (o != null) pool.add(new String[]{o.optString("t", o.optString("u")), o.optString("u")}); }
                } catch (Throwable e) { /* ignore */ }
            }
        });
    }

    /** Address-bar lock indicator: 🔒 for https, ⚠ for plain http, 🏠 for the home/file pages. */
    private void setLock(String u) {
        if (lockIcon == null) return;
        if (u == null || u.startsWith("file:")) { lockIcon.setText("🏠"); lockIcon.setTextColor(0xFF9AA0AA); }
        else if (u.startsWith("https:")) { lockIcon.setText("🔒"); lockIcon.setTextColor(0xFF7FbF7F); }
        else if (u.startsWith("http:")) { lockIcon.setText("⚠"); lockIcon.setTextColor(0xFFE2A33C); }
        else { lockIcon.setText("🌐"); lockIcon.setTextColor(0xFF9AA0AA); }
    }

    /** Warn before opening a flagged phishing/scam host; let the user back out or proceed. */
    private void warnDanger(final String url) {
        String host = Passwords.host(url);
        new AlertDialog.Builder(this)
            .setTitle("⚠ Dangerous site blocked")
            .setMessage("“" + host + "” looks like a phishing or scam site. Opening it could steal your passwords or money.\n\nGo back to safety?")
            .setPositiveButton("Back to safety", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { /* the dangerous page was never opened: just stay where you are (a blank new tab goes Home) */ if (cur != null && (cur.url == null || cur.url.isEmpty() || cur.url.startsWith("about:"))) cur.wv.loadUrl(HOME); } })
            .setNegativeButton("Open anyway (unsafe)", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { if (cur != null) { cur.lastTap = System.currentTimeMillis(); cur.pageHost = null; cur.navOkUntil = System.currentTimeMillis() + 8000; cur.wv.loadUrl(url); } } })
            .show();
    }

    /** Saved-logins screen: list sites, delete entries, and run a safe breach check. */
    private void showSavedPasswords() {
        final org.json.JSONArray list = Passwords.list(MainActivity.this);
        if (list.length() == 0) { new AlertDialog.Builder(this).setTitle("Saved passwords").setMessage("No saved logins yet. When you sign in to a site, the app will offer to save it (encrypted by your phone's secure chip).").setPositiveButton("OK", null).show(); return; }
        final String[] labels = new String[list.length()];
        for (int i = 0; i < list.length(); i++) { org.json.JSONObject o = list.optJSONObject(i); labels[i] = o.optString("h") + (o.optString("u").isEmpty() ? "" : "  (" + o.optString("u") + ")"); }
        new AlertDialog.Builder(this).setTitle("Saved passwords (" + list.length() + ")")
            .setItems(labels, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, final int i) {
                    final org.json.JSONObject o = list.optJSONObject(i);
                    new AlertDialog.Builder(MainActivity.this).setTitle(o.optString("h"))
                        .setItems(new String[]{"Delete this login", "Check if breached"}, new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dd, int w) {
                                if (w == 0) { Passwords.delete(MainActivity.this, o.optString("h"), o.optString("u")); toast("Login deleted"); }
                                else breachCheck(o.optString("h"), o.optString("u"));
                            }
                        }).show();
                }
            })
            .setNeutralButton("Check all for breaches", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { breachCheckAll(); }
            })
            .setPositiveButton("Close", null).show();
    }

    /** HaveIBeenPwned range API: only the first 5 chars of the password's SHA-1 are sent; the password never leaves the phone. */
    private void breachCheck(final String host, final String user) {
        toast("Checking… (your password is never sent)");
        new Thread(new Runnable() { public void run() {
            final int n = breachCount(host, user);
            ui.post(new Runnable() { public void run() {
                if (n < 0) toast("Couldn't check right now");
                else if (n == 0) new AlertDialog.Builder(MainActivity.this).setTitle("✅ Safe").setMessage("This password for " + host + " was not found in known breaches.").setPositiveButton("OK", null).show();
                else new AlertDialog.Builder(MainActivity.this).setTitle("⚠ Breached").setMessage("This password appeared in " + n + " known data breaches. Change it on " + host + " soon.").setPositiveButton("OK", null).show();
            } });
        } }).start();
    }
    private void breachCheckAll() {
        toast("Checking all logins…");
        new Thread(new Runnable() { public void run() {
            org.json.JSONArray list = Passwords.list(MainActivity.this);
            final java.util.List<String> bad = new java.util.ArrayList<>();
            for (int i = 0; i < list.length(); i++) { org.json.JSONObject o = list.optJSONObject(i); if (breachCount(o.optString("h"), o.optString("u")) > 0) bad.add(o.optString("h")); }
            ui.post(new Runnable() { public void run() {
                if (bad.isEmpty()) new AlertDialog.Builder(MainActivity.this).setTitle("✅ All clear").setMessage("None of your saved passwords were found in known breaches.").setPositiveButton("OK", null).show();
                else new AlertDialog.Builder(MainActivity.this).setTitle("⚠ Breached passwords").setMessage("Change your password on:\n\n" + android.text.TextUtils.join("\n", bad)).setPositiveButton("OK", null).show();
            } });
        } }).start();
    }
    /** Returns breach count for one saved credential, or -1 on error. Uses k-anonymity: sends only a 5-char hash prefix. */
    private int breachCount(String host, String user) {
        try {
            org.json.JSONArray creds = Passwords.forUrl(MainActivity.this, "https://" + host + "/");
            String pass = null;
            for (int i = 0; i < creds.length(); i++) { org.json.JSONObject o = creds.optJSONObject(i); if (user.equals(o.optString("u"))) { pass = o.optString("p"); break; } }
            if (pass == null || pass.isEmpty()) return -1;
            String sha = Security.sha1Upper(pass); if (sha.length() < 5) return -1;
            String prefix = sha.substring(0, 5), suffix = sha.substring(5);
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://api.pwnedpasswords.com/range/" + prefix).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "PacheriyaBrowser");
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream()));
            String line; int count = 0;
            while ((line = br.readLine()) != null) { int co = line.indexOf(':'); if (co > 0 && line.substring(0, co).equalsIgnoreCase(suffix)) { try { count = Integer.parseInt(line.substring(co + 1).trim()); } catch (Exception e) {} break; } }
            br.close();
            return count;
        } catch (Throwable e) { return -1; }
    }

    /** Biometric / device-credential lock shown over the app when app-lock is enabled. */
    private boolean unlocked = false, lockPrompting = false;
    private View lockCover;
    /** Opaque cover over the whole app while it is locked, so nothing can be read or tapped behind the unlock prompt. */
    private void showLockCover(boolean show) {
        try {
            if (root == null) return;
            if (!show) { if (lockCover != null && lockCover.getParent() != null) root.removeView(lockCover); return; }
            if (lockCover == null) {
                LinearLayout l = new LinearLayout(this);
                l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.CENTER);
                l.setBackgroundColor(0xFF0B0B0E); l.setClickable(true); l.setElevation(dp(40));
                TextView a = new TextView(this); a.setText("\uD83D\uDD12"); a.setTextSize(44); a.setGravity(Gravity.CENTER);
                TextView b = new TextView(this); b.setText("Pacheriya Browser is locked"); b.setTextColor(Color.WHITE); b.setTextSize(17); b.setGravity(Gravity.CENTER); b.setPadding(0, dp(14), 0, dp(18));
                TextView u = new TextView(this); u.setText("Unlock"); u.setTextColor(0xFF1A1405); u.setTextSize(16); u.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                GradientDrawable g = new GradientDrawable(); g.setColor(0xFFFFC233); g.setCornerRadius(dp(24)); u.setBackground(g);
                u.setPadding(dp(34), dp(12), dp(34), dp(12));
                u.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { appLockGate(); } });
                l.addView(a); l.addView(b); l.addView(u, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                lockCover = l;
            }
            if (lockCover.getParent() == null) root.addView(lockCover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            lockCover.bringToFront();
        } catch (Throwable e) { /* ignore */ }
    }
    private void appLockGate() {
        if (unlocked || !sp.getBoolean("applock", false)) { unlocked = true; showLockCover(false); return; }
        showLockCover(true);
        if (lockPrompting) return;
        try {
            // Framework BiometricPrompt (API 28+) works with a plain Activity; it falls back to device PIN/pattern.
            android.hardware.biometrics.BiometricPrompt.Builder b = new android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("Unlock Pacheriya Browser")
                .setSubtitle("Verify it's you to continue");
            if (android.os.Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            else b.setDeviceCredentialAllowed(true);
            android.hardware.biometrics.BiometricPrompt bp = b.build();
            lockPrompting = true;
            bp.authenticate(new android.os.CancellationSignal(), getMainExecutor(),
                new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) { lockPrompting = false; unlocked = true; showLockCover(false); }
                    @Override public void onAuthenticationError(int code, CharSequence msg) {
                        lockPrompting = false;
                        // The phone has no fingerprint / PIN / hardware at all (11, 12, 14): app lock cannot work, so don't trap the user out.
                        if (code == 11 || code == 12 || code == 14) { unlocked = true; showLockCover(false); toast("App lock needs a screen lock or fingerprint set up on this phone"); return; }
                        // User pressed back / cancel (10, 13): close the app. Anything else (lockout, timeout, system cancel): stay locked behind the cover.
                        if (code == 10 || code == 13) finish();
                    }
                });
        } catch (Throwable e) {
            lockPrompting = false;
            Diag.log("APPLOCK", String.valueOf(e));
            // Never open the app just because the fingerprint prompt failed: fall back to the phone's own PIN / pattern screen.
            try {
                android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
                Intent ci = km == null ? null : km.createConfirmDeviceCredentialIntent("Unlock Pacheriya Browser", "Verify it's you to continue");
                if (ci != null) { lockPrompting = true; startActivityForResult(ci, 9001); return; }
            } catch (Throwable x) { /* fall through */ }
            unlocked = true; showLockCover(false);
            toast("App lock needs a screen lock or fingerprint set up on this phone");
        }
    }

    private void showMenu(View anchor) {
        boolean bm = cur != null && cur.url != null && Store.isBookmarked(sp, cur.url);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF51E1E26);
        bg.setCornerRadius(dp(16));
        box.setBackground(bg);
        box.setPadding(dp(6), dp(8), dp(6), dp(8));
        sv.addView(box);

        int ph = getResources().getDisplayMetrics().heightPixels;
        int pw = getResources().getDisplayMetrics().widthPixels;
        // Cap the menu's height: with WRAP_CONTENT a long menu (open groups) ran off the bottom of the screen and could not
        // be scrolled, so Settings / Diagnostics / Exit were out of reach.
        final int maxH = ph - dp(110);
        final PopupWindow pop = new PopupWindow(sv, (int) (pw * 0.80f), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        box.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int tp, int r, int b, int ol, int ot, int or2, int ob) {
                int want = Math.min(b - tp, maxH);
                if (want > 0 && pop.isShowing() && pop.getHeight() != want) pop.update(pop.getWidth(), want);
            }
        });
        pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pop.setElevation(dp(14));
        pop.setAnimationStyle(android.R.style.Animation_Dialog);

        // (Removed the top back/forward/bookmark/share icon row: back, forward and reload
        //  are already on the bottom nav bar, and bookmark/share are cards below - the row
        //  was a confusing duplicate.)
        boolean desktop = cur != null && (cur.uaMode >= 0 ? cur.uaMode : uaMode) == 1;
        boolean ieOn = cur != null && cur.uaMode == 3;

        /* Compact CARD GRID: every action is a small card (icon + short name), 4 per row,
           grouped under tiny section headers. Scannable and takes far less space. */
        gridHead(box, "Quick");
        gridGroup(pop, box, new Object[][]{
            {"\u2728", "Assistant", 25}, {"\uFF0B", "New tab", 1}, {"\uD83D\uDD12", "Private", 2}, {"\u27F3", "Reload", 3}
        });
        gridHead(box, "This page");
        gridGroup(pop, box, new Object[][]{
            {"\u21AA", "Share", 14}, {"\uD83D\uDD17", "Copy link", 13}, {"\uD83D\uDD0D", "Find", 5}, {"\uD83D\uDCD6", "Reader", 19},
            {"\uD83C\uDF10", "Translate", 11}, {"\uD83D\uDDA5", desktop ? "Desktop\u2713" : "Desktop", 30}, {"\u2795", "To Home", 31}, {"\uD83D\uDD10", "Chrome", 34},
            {"\uD83D\uDCF9", ieOn ? "IE\u2713" : "IE mode", 33}
        });
        gridHead(box, "Page tools");
        gridGroup(pop, box, new Object[][]{
            {"\uD83D\uDC6F", "Clone tab", 40}, {"\uD83D\uDDC2", "Resources", 41}, {"\uD83D\uDE48", "Hide item", 42}, {"\uD83D\uDCF2", "Open in app", 43},
            {"\uD83C\uDF6A", "Cookies", 44}, {"\uD83D\uDEAA", "Exit+clear", 45}
        });
        gridHead(box, "Library");
        gridGroup(pop, box, new Object[][]{
            {"\uD83C\uDF10", "Sites", 35}, {"\uD83D\uDCD1", "Bookmarks", 7}, {"\uD83D\uDD53", "History", 8}, {"\u2B07", "Downloads", 12}
        });
        gridHead(box, "Video & tools");
        gridGroup(pop, box, new Object[][]{
            {"\u25B6", "Player", 10}, {"\u25A2", "PiP", 9}, {"\uD83D\uDD0E", "Find video", 23}, {"\uD83D\uDCF9", "Camera", 24},
            {"\uD83D\uDDBC", picTr ? "Pic tr\u2713" : "Pic tr", 22}, {"\u25B6", autoPrev ? "Preview\u2713" : "Preview", 21},
            {"\uD83C\uDF10", autoTr.isEmpty() ? "Auto-tr" : "Auto " + autoTr.toUpperCase(), 20}, {saver ? "\uD83D\uDCC9" : "\uD83D\uDCCA", saver ? "Saver\u2713" : "Saver", 18}
        });
        gridHead(box, "More");
        gridGroup(pop, box, new Object[][]{
            {"\u2699", "Settings", 15}, {"\uD83E\uDE7A", "Debug", 26}, {"\u2715", "Exit", 17}
        });

        pop.showAtLocation(root, Gravity.TOP | Gravity.END, dp(4), dp(52));
    }

    /** Tiny dim section label above a card grid. */
    private void gridHead(LinearLayout box, String title) {
        TextView h = new TextView(this);
        h.setText(title.toUpperCase());
        h.setTextColor(0xFF7E8089); h.setTextSize(10.5f); h.setLetterSpacing(0.08f);
        h.setPadding(dp(10), dp(8), dp(10), dp(4));
        box.addView(h);
    }

    /** Lay actions out as a 4-column grid of compact cards (icon on top, short name under). */
    private void gridGroup(final PopupWindow pop, LinearLayout box, Object[][] items) {
        final int cols = 4;
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
                box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            row.addView(menuCard(pop, (String) items[i][0], (String) items[i][1], (Integer) items[i][2]));
        }
        // pad the last row so cards keep their column width
        if (row != null) { int rem = (cols - (items.length % cols)) % cols; for (int k = 0; k < rem; k++) { View sp2 = new View(this); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f); row.addView(sp2, lp); } }
    }

    /** One compact card: icon + short label, fixed to 1/4 width, tap runs the action. */
    private View menuCard(final PopupWindow pop, String icon, String label, final int id) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(2), dp(10), dp(2), dp(10));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(0x1AFFFFFF); cbg.setCornerRadius(dp(14)); cbg.setStroke(dp(1), 0x1FFFFFFF);
        c.setBackground(cbg);
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        c.setForeground(getResources().getDrawable(tv.resourceId, getTheme()));
        TextView ic = new TextView(this); ic.setText(icon); ic.setTextSize(20); ic.setGravity(Gravity.CENTER); ic.setTextColor(0xFFFFC233);
        TextView tx = new TextView(this); tx.setText(label); tx.setTextColor(0xFFD2D2DE); tx.setTextSize(10.5f); tx.setGravity(Gravity.CENTER);
        tx.setSingleLine(true); tx.setMaxLines(1); tx.setPadding(0, dp(4), 0, 0);
        c.addView(ic); c.addView(tx);
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (pop != null) pop.dismiss(); menuAction(id); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        c.setLayoutParams(lp);
        return c;
    }

    private void addGroup(final PopupWindow pop, final LinearLayout box, String icon, String title, final Object[][] items) {
        final LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(13), dp(16), dp(13));
        android.util.TypedValue tvv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvv, true);
        header.setBackgroundResource(tvv.resourceId);
        TextView ic = new TextView(this); ic.setText(icon); ic.setTextSize(16); ic.setGravity(Gravity.CENTER); ic.setTextColor(0xFFFFC233);
        TextView tx = new TextView(this); tx.setText(title); tx.setTextColor(0xFFCFCFE0); tx.setTextSize(15); tx.setSingleLine(true);
        final TextView arrow = new TextView(this); arrow.setText("\u25BE"); arrow.setTextColor(0xFF8A8C93); arrow.setTextSize(13);
        header.addView(ic, new LinearLayout.LayoutParams(dp(30), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams txp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); txp.leftMargin = dp(12);
        header.addView(tx, txp);
        header.addView(arrow);
        box.addView(header);

        final LinearLayout sub = new LinearLayout(this);
        sub.setOrientation(LinearLayout.VERTICAL);
        sub.setVisibility(View.GONE);
        for (Object[] it : items) {
            View row = menuItem(pop, (String) it[0], (String) it[1], (Integer) it[2]);
            row.setPadding(dp(30), dp(12), dp(16), dp(12));
            sub.addView(row);
        }
        box.addView(sub);
        header.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean show = sub.getVisibility() != View.VISIBLE;
                sub.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "\u25B4" : "\u25BE");
            }
        });
    }

    private void menuAction(int id) {
        switch (id) {
            case 1: newTab(HOME); break;
            case 2: newTab(HOME, true); toast("Private tab: no history saved"); break;
            case 3: doReload(cur); break;
            case 4: if (cur.wv.canGoForward()) cur.wv.goForward(); break;
            case 5: showFind(); break;
            case 6:
                if (cur.url.startsWith("http")) toast(Store.toggleBookmark(sp, cur.title, cur.url) ? "Bookmark added" : "Bookmark removed");
                break;
            case 7: if (cur != null) cur.wv.loadUrl("file:///android_asset/history.html#bm"); break;
            case 8: if (cur != null) cur.wv.loadUrl("file:///android_asset/history.html#hist"); break;
            case 9: if (playing) enterPip(); else toast("Start a video first"); break;
            case 10:
                cur.wv.evaluateJavascript("(function(){var r=document.querySelector('#vplus-root');if(r){r.style.display='block';var f=r.querySelector('#vp-fab');if(f)f.click();}})()", null);
                break;
            case 11:
                // Translate the page IN PLACE (via our own translate bridge), not through
                // Google's translate.google.com proxy - that proxy refuses many pages
                // ("Can't translate this page"). This works on any site the user can open.
                if (cur != null && cur.url != null && cur.url.startsWith("http")) {
                    toast("Translating this page to English…");
                    // reader.js (__vpReader) is already injected on every http page. Call its
                    // in-place translator. Re-inject readerJs ONLY if it's somehow missing.
                    final WebView tw = cur.wv;
                    tw.evaluateJavascript("(window.__vpReader&&__vpReader.translateNow)?'have':'miss'",
                        new android.webkit.ValueCallback<String>() { public void onReceiveValue(String s) {
                            boolean have = s != null && s.contains("have");
                            String js = (have ? "" : readerJs + ";")
                                + "(function(){try{__vpReader.translateNow('en');return 'ok';}catch(e){return 'err:'+e;}})();";
                            tw.evaluateJavascript(js, new android.webkit.ValueCallback<String>() { public void onReceiveValue(String r) {
                                if (r != null && r.contains("err")) toast("Translate error on this page");
                            } });
                        } });
                }
                break;
            case 12:
                if (cur != null) cur.wv.loadUrl("file:///android_asset/library.html");
                break;
            case 13: copy(cur.url); break;
            case 14: share(cur.url); break;
            case 15: showSettings(); break;
            case 16: Updater.check(MainActivity.this, true); break;
            case 17: finishAndRemoveTask(); break;
            case 19:
                if (cur.url.startsWith("http")) cur.wv.evaluateJavascript(readerJs + ";window.__vpReader.auto='" + autoTr + "';window.__vpReader.toggle()", null);
                break;
            case 23:
                if (cur != null) cur.wv.loadUrl("file:///android_asset/finder.html");
                break;
            case 25:
                if (cur != null) cur.wv.loadUrl("file:///android_asset/assistant.html");
                break;
            case 26:
                if (cur != null) {
                    // Snapshot the page you're ON before diag.html replaces it, so the
                    // report says exactly what state the problem page was in.
                    try {
                        String u = cur.url == null ? "" : cur.url;
                        String host = ""; try { host = Uri.parse(u).getHost(); } catch (Exception e) {}
                        boolean sec = host != null && isSecureHost(host);
                        int learned = 0;
                        try { String lr = sp.getString("adlrn_" + host, ""); if (!lr.isEmpty()) learned = lr.split(";").length; } catch (Exception e) {}
                        int effUa = cur.uaMode >= 0 ? cur.uaMode : uaMode;
                        lastPageReport = "-- Current page --\n"
                            + "URL: " + u + "\n"
                            + "Mode: " + (sec ? "Secure (no adblock/scripts)" : cur.clean ? "Clean mode (all off)" : cur.adOff ? "Adblock off here" : "Normal (adblock on)") + "\n"
                            + "Desktop site: " + (effUa == 1 ? "on" : "off")
                            + " | Cloudflare challenge seen: " + (cur.cf ? "yes" : "no") + "\n"
                            + "Learned ad patterns for this site: " + learned + "\n"
                            + Diag.blockedListForReport();
                    } catch (Throwable e) { lastPageReport = ""; }
                    cur.wv.loadUrl("file:///android_asset/diag.html");
                }
                break;
            case 24:
                if (cur != null) cur.wv.loadUrl("file:///android_asset/camera.html");
                break;
            case 22:
                picTr = !picTr;
                sp.edit().putBoolean("pictr", picTr).apply();
                if (cur != null) cur.wv.evaluateJavascript(picTr ? ocrJs + ";window.__vpPic&&window.__vpPic.start()" : "window.__vpPic&&window.__vpPic.stop()", null);
                toast(picTr ? "Picture translate ON: words inside comic pages are shown in English" : "Picture translate off");
                break;
            case 21:
                autoPrev = !autoPrev;
                sp.edit().putBoolean("autoprev", autoPrev).apply();
                for (Tab t : tabs) { try { t.wv.evaluateJavascript("window.__vpPrevOn=" + autoPrev, null); } catch (Exception e) { /* ignore */ } }
                toast(autoPrev ? "Video previews ON: the thumbnail in the middle of the screen plays" : "Video previews off");
                break;
            case 20:
                autoTr = autoTr.isEmpty() ? "en" : (autoTr.equals("en") ? "hi" : "");
                sp.edit().putString("autotr", autoTr).apply();
                toast(autoTr.isEmpty() ? "Auto-translate off" : "Pages will auto-translate to " + (autoTr.equals("en") ? "English" : "Hindi") + " (pages already in that language are skipped)");
                if (!autoTr.isEmpty() && cur.url.startsWith("http")) cur.wv.evaluateJavascript(readerJs + ";window.__vpReader.page('" + autoTr + "')", null);
                break;
            case 18:
                saver = !saver;
                sp.edit().putBoolean("saver", saver).apply();
                for (Tab t : tabs) t.wv.getSettings().setCacheMode(saver ? WebSettings.LOAD_CACHE_ELSE_NETWORK : WebSettings.LOAD_DEFAULT);
                toast(saver ? "Data saver ON: cache-first, lower video quality (images still load)" : "Data saver off");
                cur.wv.reload();
                break;
            case 30: { // Desktop site toggle (per current tab)
                if (cur != null) {
                    int now = cur.uaMode >= 0 ? cur.uaMode : uaMode;
                    cur.uaMode = (now == 1) ? 0 : 1; // toggle Desktop Chrome <-> Default mobile
                    applyUa(cur); cur.wv.reload();
                    toast(cur.uaMode == 1 ? "Desktop site ON" : "Mobile site");
                }
                break;
            }
            case 31: addToHomeScreen(); break;
            case 32: setAsDefaultBrowser(); break;
            case 33: { // Toggle IE / camera mode for this tab (for DVR/camera pages that demand an old browser)
                if (cur != null) {
                    cur.uaMode = (cur.uaMode == 3) ? -1 : 3;
                    applyUa(cur); cur.wv.reload();
                    toast(cur.uaMode == 3 ? "IE / camera mode on — old-browser camera pages should work now" : "Normal mode");
                }
                break;
            }
            case 40:   // 15 Dec: clone this tab (same page in a new tab)
                if (cur != null) { newTab(cur.url); toast("Tab cloned"); }
                break;
            case 41:   // page resources / grabber: every image, video, audio, stream, script, style and frame on the page
                if (cur != null) cur.wv.evaluateJavascript(RES_JS, new android.webkit.ValueCallback<String>() {
                    public void onReceiveValue(String v) { showResources(v); } });
                break;
            case 42:   // hide element: the next tap hides what was tapped (until the page reloads)
                if (cur != null) { cur.wv.evaluateJavascript(HIDE_JS, null); toast("Tap the item to hide it (reload brings it back)"); }
                break;
            case 43: { // open this link in its own app (YouTube, Instagram, Amazon...) when one is installed
                if (cur == null) break;
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(cur.url));
                    i.addCategory(Intent.CATEGORY_BROWSABLE);
                    i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (android.os.Build.VERSION.SDK_INT >= 30 ? Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER : 0));
                    startActivity(i);
                } catch (Throwable e) { toast("No app installed for this site"); }
                break;
            }
            case 44:   // import cookies for this site: paste "name=value; name2=value2"
                importCookies();
                break;
            case 45:   // exit and forget the open tabs (normal Exit keeps them for next time)
                forgetTabs = true;
                sp.edit().putString("tabs", "[]").apply();
                finishAndRemoveTask();
                break;
            case 34: { // Open this page in Chrome (real browser) for passkeys / Google / logins the WebView can't do
                if (cur != null && cur.url != null && cur.url.startsWith("http")) {
                    if (!openInCustomTab(cur.url)) toast("Install Google Chrome to use this");
                } else toast("Open a web page first");
                break;
            }
            case 35: // Sites & categories page
                if (cur != null) cur.wv.loadUrl("file:///android_asset/sites.html");
                break;
            case 36: { // Test & Tune sites + show last report (copy / share)
                final String rep = SiteTester.lastReport(this);
                new AlertDialog.Builder(this)
                    .setTitle("Auto-tune sites")
                    .setMessage(rep)
                    .setPositiveButton("Test & tune now", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w2) { startTuneRun(false); } })
                    .setNeutralButton("Copy", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w2) {
                            try { ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(android.content.ClipData.newPlainText("tune report", rep));
                                toast("Report copied — paste it to Claude"); } catch (Throwable e) {}
                        } })
                    .setNegativeButton("Share", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w2) {
                            try { Intent sh = new Intent(Intent.ACTION_SEND); sh.setType("text/plain");
                                sh.putExtra(Intent.EXTRA_SUBJECT, "Pacheriya site auto-tune report");
                                sh.putExtra(Intent.EXTRA_TEXT, rep);
                                startActivity(Intent.createChooser(sh, "Share report")); } catch (Throwable e) {}
                        } })
                    .show();
                break;
            }
        }
    }

    /** Pin the current page to the launcher as a shortcut (like Chrome's "Add to Home screen"). */
    private void addToHomeScreen() {
        if (cur == null || cur.url == null || !cur.url.startsWith("http")) { toast("Open a web page first"); return; }
        try {
            String title = (cur.title == null || cur.title.isEmpty()) ? Passwords.host(cur.url) : cur.title;
            android.content.pm.ShortcutManager sm = getSystemService(android.content.pm.ShortcutManager.class);
            if (sm != null && sm.isRequestPinShortcutSupported()) {
                Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(cur.url)).setPackage(getPackageName());
                android.content.pm.ShortcutInfo si = new android.content.pm.ShortcutInfo.Builder(this, "site_" + cur.url.hashCode())
                    .setShortLabel(title.length() > 20 ? title.substring(0, 20) : title)
                    .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_launcher))
                    .setIntent(open).build();
                sm.requestPinShortcut(si, null);
            } else toast("Your launcher doesn't support adding shortcuts");
        } catch (Throwable e) { toast("Couldn't add shortcut"); }
    }

    /** Open the system prompt to make this the default browser. */
    private void setAsDefaultBrowser() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                android.app.role.RoleManager rm = getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)) {
                    if (rm.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)) { toast("Already your default browser"); return; }
                    startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER), 7788);
                    return;
                }
            }
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (Throwable e) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); toast("Open Apps → Default apps → Browser"); } catch (Throwable x) { toast("Open Settings → Default apps to set the browser"); }
        }
    }

    // ---------------- picture-in-picture ----------------
    private void enterPip() {
        try {
            if (cur != null && customView == null) cur.wv.evaluateJavascript("window.__vpPip&&window.__vpPip(true)", null);
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
        } catch (Throwable e) { toast("Picture-in-picture not available"); }
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (playing && !isInPictureInPictureMode()) enterPip();
    }

    private void fitZoom(final Tab ct, final int tries) {
        if (desktop || ct == null) return;
        try {
            ct.wv.evaluateJavascript("window.innerWidth", new android.webkit.ValueCallback<String>() {
                public void onReceiveValue(String sv) {
                    try {
                        float iw = Float.parseFloat(sv.replace("\"", ""));
                        float vw = ct.wv.getWidth() / getResources().getDisplayMetrics().density;
                        if (vw > 100 && iw > 100 && iw < vw * 0.88f) {
                            ct.wv.zoomBy(Math.max(0.3f, iw / vw));
                        }
                    } catch (Throwable e) { /* ignore */ }
                }
            });
        } catch (Throwable e) { /* ignore */ }
    }

    private void fixZoom(final Tab ct, final float want, final int n) {
        try {
            float now = ct.wv.getScale();
            if (now > 0f && Math.abs(now - want) / want > 0.03f) {
                ct.wv.zoomBy(Math.max(0.01f, Math.min(100f, want / now)));
                if (n < 3) ui.postDelayed(new Runnable() { public void run() { fixZoom(ct, want, n + 1); } }, 400);
            }
        } catch (Throwable e) { /* ignore */ }
    }

    @Override public void onPictureInPictureModeChanged(boolean in, Configuration c) {
        super.onPictureInPictureModeChanged(in, c);
        inPip = in;
        bar.setVisibility(in || immersive ? View.GONE : View.VISIBLE);
        navBar.setVisibility(in || immersive ? View.GONE : View.VISIBLE);
        pb.setVisibility(View.GONE);
        refreshBadge();
        if (!in && !immersive) showChrome();
        if (cur != null && customView == null) cur.wv.evaluateJavascript("window.__vpPip&&window.__vpPip(" + in + ")", null);
        if (!in && cur != null && lastScale > 0f) {
            final Tab ct = cur;
            final float want = lastScale;
            ui.postDelayed(new Runnable() { public void run() { fixZoom(ct, want, 0); fitZoom(ct, 0); } }, 450);
        }
    }

    // ---------------- lifecycle ----------------
    /** Returns a shared video URI string or a shared text link from a SEND intent, or null. */
    private String sharedFromIntent(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return null;
        try {
            String type = i.getType();
            if (type != null && type.startsWith("video/")) {
                Uri u = (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) return "vid:" + u.toString();
            }
            if (type != null && type.startsWith("image/")) {   // a photo / screenshot shared in: search it like a frame
                Uri u = (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) return "img:" + u.toString();
            }
            String txt = i.getStringExtra(Intent.EXTRA_TEXT);
            if (txt != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://\\S+").matcher(txt);
                if (m.find()) return "lnk:" + m.group();
            }
        } catch (Throwable e) {}
        return null;
    }

    /** Open the Find-full-video page seeded with a shared video or link. */
    private void openFinderWith(String payload) {
        if (cur == null) return;
        String frag;
        if (payload.startsWith("img:")) {
            frag = "#img=" + Uri.encode(payload.substring(4));
        } else if (payload.startsWith("vid:")) {
            // grant the WebView read access to the shared video and hand it the content URI
            Uri u = Uri.parse(payload.substring(4));
            try { grantUriPermission(getPackageName(), u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Throwable e) {}
            frag = "#vid=" + Uri.encode(u.toString());
        } else { // link
            frag = "#lnk=" + Uri.encode(payload.substring(4));
        }
        cur.wv.loadUrl("file:///android_asset/finder.html" + frag);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String share = sharedFromIntent(i);
        if (share != null) { final String sp2 = share; ui.postDelayed(new Runnable() { public void run() { openFinderWith(sp2); } }, 300); return; }
        Uri d = i.getData();
        if (d != null) newTab(d.toString());
    }

    @Override public void onBackPressed() {
        if (customView != null) { exitFullscreen(); return; }
        if (immersive && cur != null) { cur.wv.evaluateJavascript("(function(){if(window.__vpReader&&window.__vpReader.on){window.__vpReader.toggle();return 1}return 0})()", new android.webkit.ValueCallback<String>() { public void onReceiveValue(String r) { setReadMode(false); if (!"1".equals(r) && cur != null && cur.wv.canGoBack()) cur.wv.goBack(); } }); return; }
        if (cur != null && cur.wv.canGoBack()) { cur.wv.goBack(); return; }
        if (tabs.size() > 1) { closeTab(cur); return; }
        moveTaskToBack(true);
    }

    @Override protected void onPause() {
        super.onPause();
        // NOTE: do NOT stop the tester here - onPause fires on brief focus changes
        // (dialogs, the nav bar), which was killing the test at 0 sites. Stop only in
        // onStop (truly backgrounded).
        try { if (sensors != null) sensors.unregisterListener(luxListener); } catch (Exception e) { /* ignore */ }
        CookieManager.getInstance().flush();
        JSONArray saved = new JSONArray();
        if (!forgetTabs) for (Tab t : tabs) if (!t.incognito && t.url != null && t.url.startsWith("http") && saved.length() < 8) saved.put(t.url);
        sp.edit().putString("tabs", saved.toString()).apply();
        /* the page is deliberately NOT paused, so audio keeps playing in the background */
        setBg(true);
        // re-lock when the app goes to background (but not when a Custom Tab sign-in is in progress)
        if (sp.getBoolean("applock", false) && System.currentTimeMillis() - lastCustomTab > 5000 && !isInPictureInPictureMode() && !lockPrompting) { unlocked = false; showLockCover(true); /* also hides the page in the recent-apps preview */ }
    }

    @Override protected void onResume() {
        super.onResume();
        try { if (tester != null && tester.isRunning()) tester.resume(); } catch (Throwable e) {}   // resume a paused test
        // First run after this update: kick off one tuning pass now (any network/time),
        // so the user gets results today. After that it's overnight-on-Wi-Fi.
        ui.postDelayed(new Runnable() { public void run() {
            try {
                if (!sp.getBoolean("first_tune_done", false)) {
                    sp.edit().putBoolean("first_tune_done", true).apply();
                    startTuneRun(false);
                } else maybeAutoTune();
            } catch (Throwable e) {}
        } }, 5000);
        try {
            if (sensors == null) sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            Sensor ls = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (ls != null) sensors.registerListener(luxListener, ls, SensorManager.SENSOR_DELAY_NORMAL);
        } catch (Exception e) { /* no light sensor: the Auto picture uses the video alone */ }
        setBg(false);
        // Coming back from another app / the home screen: the video's drawing surface was torn down while we were away,
        // which left a black picture with sound. Rebuild the surface and make the video draw a frame again.
        ui.postDelayed(new Runnable() { public void run() {
            try {
                if (cur == null) return;
                cur.wv.onResume();
                View sv = customView != null ? customView : cur.wv;
                sv.setVisibility(View.INVISIBLE); sv.setVisibility(View.VISIBLE);
                sv.requestLayout();
                cur.wv.evaluateJavascript("window.__vpRepaint&&window.__vpRepaint()", null);
            } catch (Throwable e) { /* ignore */ }
        } }, 300);
        // Returning from a Custom Tab sign-in: sync cookies and reload so the now-authenticated session shows.
        if (lastCustomTab > 0 && System.currentTimeMillis() - lastCustomTab < 5 * 60 * 1000) {
            lastCustomTab = 0;
            try { android.webkit.CookieManager.getInstance().flush(); } catch (Throwable e) {}
            if (cur != null && cur.url != null && cur.url.startsWith("http")) { try { cur.wv.reload(); } catch (Throwable e) {} }
        }
        Updater.resume(this);
        Updater.check(this, false);
        appLockGate();
    }

    private void setBg(boolean on) {
        for (Tab t : tabs) { try { t.wv.evaluateJavascript("window.__vpBg=" + on, null); } catch (Exception e) { /* ignore */ } }
    }

    /** "@version 3.4" -> 3004 (major * 1000 + minor), 0 when missing. */
    static int scriptVer(String js) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("@version\\s+(\\d+)\\.(\\d+)").matcher(js);
            if (m.find()) return Integer.parseInt(m.group(1)) * 1000 + Integer.parseInt(m.group(2));
        } catch (Exception e) { /* ignore */ }
        return 0;
    }

    // Rotation / screen-size change: we keep the activity alive (configChanges), but the
    // WebView needs a nudge to re-fit the new width, or black bands appear. Re-apply the
    // viewport in each tab and force a re-layout.
    @Override public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        try {
            for (final Tab tb : tabs) {
                if (tb.wv == null) continue;
                tb.wv.requestLayout();
                tb.wv.postDelayed(new Runnable() { public void run() {
                    try { tb.wv.evaluateJavascript(
                        // Only fire a resize event + call our own fixer if present. Do NOT rewrite
                        // the site's viewport meta on rotate - that blanked React sites like wtr-lab.
                        "(function(){try{window.dispatchEvent(new Event('resize'));" +
                        "if(window.__vpFixViewport)window.__vpFixViewport();}catch(e){}})();", null);
                    } catch (Throwable e) {}
                } }, 180);
            }
        } catch (Throwable e) {}
    }

    @Override protected void onStop() {
        super.onStop();
        // App backgrounded: PAUSE the test (don't abort). Offscreen WebViews can't render,
        // so we hold and resume when the app returns - the run is preserved.
        try { if (tester != null && tester.isRunning()) tester.pause(); } catch (Throwable e) {}
    }

    @Override protected void onDestroy() {
        if (playing) { playing = false; BgService.release(this); }
        try { if (tester != null) tester.stop(); } catch (Throwable e) {}
        stopTunnelOnExit();
        for (Tab t : tabs) { try { t.wv.destroy(); } catch (Exception e) { /* ignore */ } }
        super.onDestroy();
    }

    private void stopTunnelOnExit() {
        try {
            if (WarpTunnel.isUp(this)) {
                // leave the saved pref ON so it auto-reconnects next launch, but drop
                // the live tunnel now
                new Thread(new Runnable() { public void run() {
                    try { WarpTunnel.set(MainActivity.this, sp, false); } catch (Throwable e) { /* ignore */ }
                } }).start();
            }
        } catch (Throwable e) { /* ignore */ }
    }
}
