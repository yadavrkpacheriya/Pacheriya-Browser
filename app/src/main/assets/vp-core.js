(function () {
  if (window.__vpCore) return; window.__vpCore = 1;
  /* ---- NEVER touch sign-in / identity pages ----
     The native side sets window.__vpSkip on Google/MS/Apple/OAuth/SSO hosts.
     Injecting anything (viewport rewrite, anti-adblock shim, player) breaks the
     fragile iframe + postMessage + redirect handshake and leaves a blank stuck
     page (e.g. accounts.google.com/gsi/transform). So we do nothing there. */
  if (window.__vpSkip) return;
  /* ---- Cloudflare / bot-check challenge pages: do NOTHING ----
     A Cloudflare "Performing security verification" (Turnstile) challenge can appear
     at a site's NORMAL url (e.g. wtr-lab.com/en/novel/...), so __vpSkip (host/path
     based) misses it. Injecting our scripts or rewriting the DOM breaks the challenge
     and it loops forever ("Stuck looping?"). Detect it by its own markers and bail,
     now and whenever it appears, so Turnstile runs untouched. */
  function vpIsChallenge() {
    try {
      if (/\/cdn-cgi\/(challenge|chl)/.test(location.pathname)) return true;
      if (document.getElementById('challenge-running') || document.getElementById('challenge-form')
          || document.getElementById('cf-challenge-running') || document.querySelector('.cf-turnstile, #challenge-stage, [id^="cf-chl"]')) return true;
      // the challenge script tag
      if (document.querySelector('script[src*="/cdn-cgi/challenge-platform/"]')) return true;
      var t = (document.title || '');
      if (/just a moment|attention required|performing security|security verification/i.test(t)) return true;
    } catch (e) {}
    return false;
  }
  if (vpIsChallenge()) { window.__vpSkip = 1; return; }
  // Re-check for a few seconds in case the challenge markup arrives after us; if it does,
  // stop everything we might have started.
  try {
    var cc = 0, cci = setInterval(function () {
      if (vpIsChallenge()) { window.__vpSkip = 1; try { var s = document.getElementById('__vpClamp'); if (s) s.remove(); } catch (e) {} clearInterval(cci); }
      if (++cc > 12) clearInterval(cci);
    }, 500);
  } catch (e) {}
  /* when the page last scrolled: the timed checks below wait until scrolling stops, so they never make it stutter */
  window.__vpScrollAt = 0;
  try { window.addEventListener('scroll', function () { window.__vpScrollAt = Date.now(); }, { passive: true, capture: true }); } catch (e) {}
  function vpScrolling() { return Date.now() - (window.__vpScrollAt || 0) < 700; }
  /* Shared: is there a real, sized <video> on this page right now? Everything
     heavy (viewport clamp, anti-adblock shim) stays dormant until this is true,
     so plain pages behave exactly like a clean browser. */
  function vpHasVideo() {
    try {
      var vs = document.getElementsByTagName('video');
      for (var i = 0; i < vs.length; i++) {
        var v = vs[i], r = v.getBoundingClientRect();
        if (v.__vpNoCore || (v.closest && v.closest('a[href]'))) continue;   // a thumbnail preview is not a player
        if ((v.currentSrc || v.src || v.querySelector('source')) && r.width >= 120 && r.height >= 80) return true;
      }
    } catch (e) {}
    return false;
  }
  /* ---- don't let pull-to-refresh reload a page mid-verification ----
     If the page embeds a Cloudflare Turnstile / reCAPTCHA / hCaptcha widget, a
     stray downward swipe that triggers pull-to-refresh reloads the page and the
     verification fails ("Verification failed / try again"). Turn pull-to-refresh
     off while such a widget is present, and back on when it is gone. */
  try {
    var capSel = 'iframe[src*="challenges.cloudflare.com"],iframe[src*="recaptcha"],iframe[src*="hcaptcha"],.cf-turnstile,.g-recaptcha,.h-captcha,div[class*="turnstile"]';
    var capOff = false;
    function capCheck() {
      try {
        var has = !!document.querySelector(capSel);
        if (has === capOff) return;
        capOff = has;
        if (window.VPApp && VPApp.swipeEnable) VPApp.swipeEnable(!has);
      } catch (e) {}
    }
    document.addEventListener('DOMContentLoaded', capCheck);
    var cn = 0, ci = setInterval(function () { capCheck(); if (++cn > 20) clearInterval(ci); }, 1000);
  } catch (e) {}
  /* ---- fit page to screen width (kills the blank strip on one side) ----
     Some sites declare a viewport wider than the phone (width=1024) or set a
     fixed min-width on <html>/<body>, so WebView renders a dead strip on one
     edge. Chrome ignores that; we force the page's own width to the real
     device width and strip any horizontal overflow, at document start and
     again whenever the layout changes. */
  try {
    // skip entirely in desktop mode — there a wide layout is intended
    var deskMode = false;
    try { deskMode = !!(window.VPApp && VPApp.deskMode && VPApp.deskMode()); } catch (e) {}
    if (deskMode) throw 'desktop';   // jumps to the catch, leaves the page wide
    // Skip the viewport/overflow clamp on pages with a captcha. Rewriting the
    // viewport meta and forcing overflow-x:hidden can break the page's own
    // scrolling and trip Cloudflare Turnstile's tamper check -> "Verification
    // failed". Leave these pages exactly as the site built them.
    function hasCaptcha() { try { return !!document.querySelector(capSel); } catch (e) { return false; } }
    // Gentle fit: cap the page to the screen width and hide horizontal overflow so
    // a slightly-wide layout can't show a black band or pan sideways. Do NOT force
    // child widths (that broke image loading / the player on some sites).
    // Clamp the page itself (html + body) to the screen width and hide horizontal
    // overflow, so a body/wrapper set wider than the phone can't show a black band
    // or pan sideways. Body-only (never body>*, which broke images/player).
    var clampCss = 'html{overflow-x:hidden!important}' +
      'body{max-width:100vw!important;width:auto!important;overflow-x:hidden!important;box-sizing:border-box!important}';
    window.__vpFixViewport = function () { try { fixViewport(); if (clampOn) syncClamp(); } catch (e) {} };
    function fixViewport() {
      try {
        if (hasCaptcha()) return;   // leave captcha pages untouched
        var want = 'width=device-width, initial-scale=1, maximum-scale=5, user-scalable=yes, shrink-to-fit=no';
        // Remove any extra viewport metas the page added, then force ours. Always
        // in phone mode (not only when a wide one is seen) - that is what keeps
        // the layout exactly screen-wide with no blank strip.
        var all = document.querySelectorAll('meta[name="viewport" i]');
        for (var i = 1; i < all.length; i++) { try { all[i].parentNode.removeChild(all[i]); } catch (e) {} }
        var mvp = all[0];
        if (!mvp) { mvp = document.createElement('meta'); mvp.setAttribute('name', 'viewport'); (document.head || document.documentElement).appendChild(mvp); }
        if (mvp.getAttribute('content') !== want) mvp.setAttribute('content', want);
      } catch (e) {}
    }
    function addClamp() {
      try {
        var old = document.getElementById('__vpClamp');
        if (hasCaptcha()) { if (old) old.parentNode.removeChild(old); return; }  // never clamp a captcha page
        if (old) return;
        var s = document.createElement('style'); s.id = '__vpClamp'; s.textContent = clampCss;
        (document.head || document.documentElement).appendChild(s);
      } catch (e) {}
    }
    // The clamp's overflow-x:hidden would CLIP the player's force-rotated video
    // (it is sized 100vh x 100vw and shifted off-box) and is pointless in
    // fullscreen. Disable it whenever we are fullscreen or landscape-rotated.
    function syncClamp() {
      try {
        var s = document.getElementById('__vpClamp');
        var off = !!document.fullscreenElement || innerWidth > innerHeight;
        if (off) { if (s) s.disabled = true; }
        else { if (!s) addClamp(); s = document.getElementById('__vpClamp'); if (s) s.disabled = false; }
      } catch (e) {}
    }
    // QUIET BY DEFAULT: only fit-to-screen on pages that actually have a video.
    // On a plain page (forms, sign-in, banking, Cloudflare, search results) we
    // touch NOTHING - no viewport rewrite, no overflow clamp - so the browser
    // behaves exactly like Chrome and can't break the page's scroll or trip a
    // captcha. The clamp activates only once a real <video> appears.
    var clampOn = false;
    function activate() {
      // Fit to screen width on every (non-captcha/non-desktop) page: the viewport
      // meta AND the overflow clamp. Both are needed to stop the black side band
      // and left/right pan on a page laid out wider than the phone. These are safe
      // (only width + overflow-x), so they no longer wait for a video.
      fixViewport();
      clampOn = true;
      addClamp(); syncClamp();
    }
    document.addEventListener('DOMContentLoaded', activate);
    document.addEventListener('fullscreenchange', function () { if (clampOn) syncClamp(); }, true);
    // On ANY resize (rotation portrait<->landscape, window change) re-fit the page so
    // it fills the new width - this is what stops the black bands after rotating.
    var rzT = null;
    window.addEventListener('resize', function () {
      if (clampOn) syncClamp();
      clearTimeout(rzT);
      rzT = setTimeout(function () { try { fixViewport(); if (clampOn) syncClamp(); } catch (e) {} }, 120);
    });
    if (window.matchMedia) { try { window.matchMedia('(orientation:portrait)').addEventListener('change', function () { setTimeout(function () { try { fixViewport(); if (clampOn) syncClamp(); } catch (e) {} }, 150); }); } catch (e) {} }
    // Apply a few times after load (sites rewrite the viewport meta during startup),
    // then STOP - running forever every 1.2s was slowing pages down. resize/
    // fullscreen events keep it correct afterwards.
    activate();
    document.addEventListener('DOMContentLoaded', activate);
    var fn = 0, fi = setInterval(function () { if (!vpScrolling()) { activate(); if (++fn >= 5) clearInterval(fi); } }, 1500);
  } catch (e) {}
  /* ---- anti "disable your ad blocker" wall ----
     Keep blocking the real ads, but make the detector think ads loaded, so the video still plays.
     This fakes the signals sites test (bait element size, detector flags, FuckAdBlock/BlockAdBlock) and
     hides the common "please disable your ad blocker" overlay — it does NOT let ads through. */
  try {
    window.canRunAds = true; window.canShowAds = true; window.isAdBlockActive = false;
    window.adsBlocked = false; window.adblock = false; window.adblockDetected = false;
    window.google_ad_status = 1;
    function FakeAB(){}
    FakeAB.prototype.onDetected=function(){return this};
    FakeAB.prototype.onNotDetected=function(c){try{if(typeof c==='function')c()}catch(e){}return this};
    FakeAB.prototype.on=function(d,c){if(!d){try{if(typeof c==='function')c()}catch(e){}}return this};
    FakeAB.prototype.check=function(){return this};
    FakeAB.prototype.setOption=function(){return this};
    try { window.FuckAdBlock = window.BlockAdBlock = FakeAB; window.fuckAdBlock = window.blockAdBlock = new FakeAB(); } catch(e){}
    /* Bait elements (class/id with "ad", "sponsor"...) are measured by detectors; give them a real size so they look "shown". */
    var patch = function () {
      try {
        if (!vpHasVideo()) return;   // quiet by default: only fight ad-walls on video pages
        var sel = '.adsbox,.ad-banner,ins.adsbygoogle,[class~="ad"],[id="ad"],[class*="sponsor"]';
        document.querySelectorAll(sel).forEach(function (el) {
          try {
            var r = el.getBoundingClientRect();
            if (r.width === 0 || r.height === 0) {
              Object.defineProperty(el, 'offsetHeight', { get: function () { return 20; }, configurable: true });
              Object.defineProperty(el, 'offsetWidth',  { get: function () { return 100; }, configurable: true });
              Object.defineProperty(el, 'clientHeight', { get: function () { return 20; }, configurable: true });
            }
          } catch (e) {}
        });
      } catch (e) {}
    };
    document.addEventListener('DOMContentLoaded', patch);
    var pt = setInterval(patch, 1500); setTimeout(function(){ clearInterval(pt); }, 20000);
  } catch (e) {}
  /* Text-based empty-ad-box remover. Many sites (novel/manga readers) keep a
     reserved ad slot that stays as a big grey box even when the ad is blocked -
     marked only by an "AD" badge or an "Advertisement / Problematic ad? /
     disable popup ads by becoming a contributor" notice, with no useful class.
     We find those by TEXT, climb to the box, and collapse it. A few passes then
     stop (no permanent observer) so it can't cause a hang. */
  try {
    var adWords = /^(ad|ads|advertisement|advertised|sponsored|promoted)$/i;
    var adNote = /(problematic ad\b|report (this )?ad\b|disable (pop ?up|popup) ads|become a contributor|advertis(e|ement)|your ad blocker|whitelist (us|this))/i;
    // Per-page scan tally for the daily report (hidden = ads we removed,
    // slipped = ad-network iframes still visible that we could NOT remove).
    var __vpScan = { hidden: 0, slipped: 0, reported: false };
    function countSlipped() {
      try {
        var adHostRe = /(doubleclick|googlesyndication|adservice|adnxs|adsystem|taboola|outbrain|popads|propellerads|adsterra|exoclick|juicyads|trafficjunky|mgid|revcontent|hilltopads|popcash|clickadu)/i;
        var frames = document.querySelectorAll('iframe[src],ins[data-ad-client],ins.adsbygoogle'), s = 0;
        for (var i = 0; i < frames.length; i++) {
          var f = frames[i]; var src = f.getAttribute('src') || '';
          var r = f.getBoundingClientRect();
          if (r.height < 20 || r.width < 20) continue;        // invisible/collapsed = not a shown ad
          if (f.style.display === 'none' || f.style.visibility === 'hidden') continue;
          if (adHostRe.test(src) || f.className.indexOf('adsbygoogle') >= 0 || f.hasAttribute('data-ad-client')) s++;
        }
        return s;
      } catch (e) { return 0; }
    }
    // Send this page's findings to the native daily log (once per page, after it settles).
    function reportScan() {
      try {
        if (__vpScan.reported || !window.VPApp || !VPApp.scanLog) return;
        __vpScan.slipped = countSlipped();
        if (__vpScan.hidden === 0 && __vpScan.slipped === 0) return;   // nothing worth logging
        __vpScan.reported = true;
        var learned = 0;
        try { var lr = (VPApp.sitePre ? VPApp.sitePre(location.hostname) : ''); if (lr) learned = lr.split(';').length; } catch (e) {}
        VPApp.scanLog(JSON.stringify({
          host: location.hostname, path: location.pathname,
          hidden: __vpScan.hidden, slipped: __vpScan.slipped, learned: learned
        }));
      } catch (e) {}
    }
    // Report non-ad problems into the daily issue log (once each per page).
    var __vpIssued = {};
    function issue(kind, detail) {
      try { if (__vpIssued[kind]) return; __vpIssued[kind] = 1; if (window.VPApp && VPApp.issueLog) VPApp.issueLog(kind, detail || ''); } catch (e) {}
    }
    // Black-space / page-width problem: content wider than the screen (sideways
    // scroll, black band). Check after layout settles.
    function checkLayout() {
      try {
        var de = document.documentElement, b = document.body; if (!de || !b) return;
        var vw = window.innerWidth || de.clientWidth;
        var sw = Math.max(de.scrollWidth, b.scrollWidth);
        if (vw > 0 && sw > vw + 24) issue('LAYOUT', 'page ' + sw + 'px wider than screen ' + vw + 'px (black side / sideways scroll)');
      } catch (e) {}
    }
    // Player problems: a <video> that stalls (slow response) or has no subtitles.
    function checkPlayer() {
      try {
        var vids = document.getElementsByTagName('video'); if (!vids.length) return;
        for (var i = 0; i < vids.length; i++) {
          var v = vids[i];
          if (v.readyState < 2 && v.currentTime === 0 && !v.paused) issue('PLAYER-SLOW', 'video not responding / buffering');
        }
      } catch (e) {}
    }
    function killAdBoxes() {
      try {
        if (window.__vpSkip) return;   // relaxed/clean site: do not touch the DOM
        var all = document.querySelectorAll('div,section,aside,ins,span,p,a');
        for (var i = 0; i < all.length; i++) {
          var el = all[i];
          if (el.__vpAdChk) continue; el.__vpAdChk = 1;
          var t = (el.textContent || '').trim();
          if (t.length > 120) continue;                 // only short labels/notices
          var isBadge = adWords.test(t) && t.length <= 16;
          var isNote = adNote.test(t) && t.length <= 110;
          if (!isBadge && !isNote) continue;
          // Climb up to 8 hops to the whole ad CARD: the nearest big block
          // (>=150px tall) that is almost all ad chrome (no real article text,
          // no real media). On wtr-lab the "AD" badge, the empty grey slot and
          // the "Problematic ad / become a contributor" notice are all in one
          // wrapper, so hide that wrapper, not just the little badge.
          var box = el, pick = null, hops = 0;
          while (box && box !== document.body && box !== document.documentElement && hops < 8) {
            var r = box.getBoundingClientRect();
            if (r.height >= 150) {
              // real content inside? (an <img>/<video>, or lots of text that is
              // not just the ad notice) → do not hide, stop climbing
              var bt = (box.textContent || '').replace(/\s+/g, ' ').trim();
              var noteOnly = bt.length < 160 || adNote.test(bt);
              var realMedia = box.querySelector('img[src],video,canvas');
              if (!realMedia && noteOnly) pick = box;      // an ad card - remember the biggest so far
              else break;                                   // hit real content - stop
            }
            box = box.parentElement; hops++;
          }
          var target = pick || el;
          target.style.setProperty('display', 'none', 'important');
          __vpScan.hidden++;                                 // count for the daily report
          // Also hide a big empty reserved slot sitting right next to it.
          hideEmptySibling(target.previousElementSibling);
          hideEmptySibling(target.nextElementSibling);
          // Learn this ad box's CSS signature for THIS site, so next visit hides it
          // before it renders (no flash). On-device only.
          try {
            var sig = adSig(target);
            if (sig && window.VPApp && VPApp.learnSel) VPApp.learnSel(location.hostname, sig);
          } catch (e2) {}
        }
      } catch (e) {}
    }
    // A stable, safe CSS signature for an element: tag + up to 2 class tokens that
    // look ad-ish or structural. Never ids (often random), never inline styles.
    function adSig(el) {
      try {
        var tag = (el.tagName || '').toLowerCase();
        if (!tag || tag === 'body' || tag === 'html' || tag === 'main' || tag === 'article') return '';
        var toks = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)
          .filter(function (c) { return c && c.length <= 30 && !/\d{3,}/.test(c); });   // skip random/number-heavy
        // Require at least one clearly ad-related class token, so we never learn a
        // generic layout class (e.g. 'container') that also wraps real content.
        // ad-related stems: exact 'ad'/'ads' need a boundary, the rest match as prefixes
        // (sponsor→sponsored, advert→advertisement, promo→promoted, etc.)
        var adish = /(^|[-_])(ad|ads)([-_]|$)|(advert|sponsor|promo|banner|popunder|interstitial|dfp|adslot|adbox|adunit|adwrap|ad-)/i;
        var hasAd = toks.some(function (c) { return adish.test(c); });
        if (!hasAd) return '';
        var cls = toks.slice(0, 2);
        return tag + '.' + cls.join('.');
      } catch (e) { return ''; }
    }
    function hideEmptySibling(s) {
      if (!s || s.nodeType !== 1) return;
      try {
        var r = s.getBoundingClientRect();
        if (r.height < 120) return;                       // only big reserved slots
        var txt = (s.textContent || '').trim();
        var hasImg = s.querySelector('img,video,canvas');
        var isFrame = /^(iframe|ins)$/i.test(s.tagName) || s.querySelector('iframe,ins');
        // empty-ish (no real text, no real media) OR an obvious ad frame → hide it
        if (isFrame || (txt.length < 24 && !hasImg)) s.style.setProperty('display', 'none', 'important');
      } catch (e) {}
    }
    // Apply what we LEARNED on past visits to this site: hide known ad-box
    // signatures (seen >=2 times) before they render, so no ad flash. On-device.
    function applyLearned() {
      try {
        if (!window.VPApp || !VPApp.sitePre) return;
        var raw = VPApp.sitePre(location.hostname); if (!raw) return;
        var sels = [];
        raw.split(';').forEach(function (p) {
          var bar = p.lastIndexOf('|'); if (bar <= 0) return;
          var sig = p.substring(0, bar), cnt = parseInt(p.substring(bar + 1), 10);
          if (sig && cnt >= 2 && /^[a-z]+\.[A-Za-z0-9_.\-]+$/.test(sig)) sels.push(sig);
        });
        if (!sels.length) return;
        // Hide matches ONE BY ONE, and NEVER hide an element that holds real article text
        // or media - a learned selector can share a class with the content container, and a
        // blanket CSS 'display:none' would blank the whole page (this blanked wtr-lab).
        function sweep() {
          sels.forEach(function (sel) {
            try {
              document.querySelectorAll(sel).forEach(function (el) {
                if (el.__vpKept) return;
                var txt = (el.textContent || '').replace(/\s+/g, ' ').trim();
                var hasMedia = el.querySelector && el.querySelector('img[src],video,canvas,p,article');
                // real content => leave it alone, permanently
                if (txt.length > 140 || hasMedia) { el.__vpKept = 1; return; }
                el.style.setProperty('display', 'none', 'important');
              });
            } catch (e) {}
          });
        }
        sweep();
        document.addEventListener('DOMContentLoaded', sweep, { once: true });
      } catch (e) {}
    }
    applyLearned();
    document.addEventListener('DOMContentLoaded', function () { applyLearned(); killAdBoxes(); });
    // Timed passes for the first load, then keep catching lazy-loaded ads on
    // scroll (wtr-lab and most novel/news sites inject ads as you scroll down).
    var an = 0, ai = setInterval(function () { killAdBoxes(); if (++an > 10) { clearInterval(ai); reportScan(); } }, 1500);
    // also report when leaving the page, so a quick visit still gets logged
    window.addEventListener('pagehide', reportScan, { once: true });
    setTimeout(reportScan, 6000);   // and after it settles, for long-lived pages
    // Rescue lazy-loaded images (Shopify stores, galleries, feeds). Some sites set
    // data-src/data-srcset and rely on a script that WebView may run late or not at
    // all - leaving broken-image icons. Promote the real URL ourselves.
    // ---- Universal lazy-image engine (works on ANY site, any attribute) ----
    var IMG_URL = /\.(jpe?g|png|gif|webp|avif|bmp|svg)(\?|#|$)/i;   // looks like an image url
    var PLACE = /^data:|^about:|blank|spacer|placeholder|1x1|pixel|loading|lazy|grey|gray|transparent|\/noscript/i;
    function urlLike(v) { return v && typeof v === 'string' && (/^https?:\/\//i.test(v) || v.indexOf('//') === 0 || v.charAt(0) === '/') && (IMG_URL.test(v) || /image|img|cdn|photo|media|upload/i.test(v)); }
    function firstFromSrcset(ss) {
      try { var p = ss.split(','), best = ''; for (var i = 0; i < p.length; i++) { var u = p[i].trim().split(/\s+/)[0]; if (u) best = u; } return best; } catch (e) { return ''; }
    }
    // Find the real image URL in ANY data-* / attribute on an element, not a fixed list.
    function realUrlOf(el) {
      try {
        var at = el.attributes;
        var set = '', src = '';
        for (var i = 0; i < at.length; i++) {
          var name = at[i].name, val = at[i].value;
          if (!val) continue;
          if (/srcset$/i.test(name) && name !== 'srcset') { if (!set) set = val; }
          else if (/^data-|^lazy|src$/i.test(name) && name !== 'src' && urlLike(val)) { if (!src) src = val; }
        }
        if (!src && set) src = firstFromSrcset(set);
        return { src: src, set: set };
      } catch (e) { return { src: '', set: '' }; }
    }
    function fixOne(im) {
      try {
        var r = realUrlOf(im);
        var curSrc = im.getAttribute('src') || '';
        var placeholder = !curSrc || PLACE.test(curSrc) || im.naturalWidth === 1;
        var brokenNow = im.complete && im.naturalWidth === 0 && curSrc;
        if (r.set && !im.getAttribute('srcset')) im.setAttribute('srcset', r.set);
        if (r.src && (placeholder || brokenNow) && r.src !== curSrc) { im.setAttribute('src', r.src); return true; }
        if (im.getAttribute('loading') === 'lazy') im.setAttribute('loading', 'eager');
        // an image that failed with no data-* fallback: force one reload (transient network/CDN)
        if (brokenNow && !r.src && !im.__vpReload) { im.__vpReload = 1; var u = curSrc; im.setAttribute('src', ''); im.setAttribute('src', u); }
        return false;
      } catch (e) { return false; }
    }
    function fixLazyImages() {
      try {
        var fixed = 0, broken = 0;
        // <source> inside <picture>
        var srcs = document.getElementsByTagName('source');
        for (var k = 0; k < srcs.length; k++) {
          var s = srcs[k];
          if (s.getAttribute('srcset')) continue;
          var r = realUrlOf(s); if (r.set) s.setAttribute('srcset', r.set); else if (r.src) s.setAttribute('srcset', r.src);
        }
        // every <img>
        var imgs = document.getElementsByTagName('img');
        for (var i = 0; i < imgs.length; i++) {
          if (fixOne(imgs[i])) fixed++;
          if (imgs[i].complete && imgs[i].naturalWidth === 0 && imgs[i].getAttribute('src') && !PLACE.test(imgs[i].getAttribute('src'))) broken++;
        }
        // lazy background-images: any data-* that looks like an image url
        var all = document.querySelectorAll('[data-bg],[data-background],[data-background-image],[data-bg-src]');
        for (var j = 0; j < all.length; j++) {
          var el = all[j];
          if (/url\(/i.test(el.style.backgroundImage || '')) continue;
          var r2 = realUrlOf(el); if (r2.src) el.style.backgroundImage = "url('" + r2.src + "')";
        }
        if (broken >= 3) issue('IMAGES', broken + ' images still not loading on this page');
        return fixed;
      } catch (e) { return 0; }
    }
    var __vpHealed = false;
    // ---- Page health check for the auto-profile system ----
    // Count how healthy the page is: loaded images vs broken, and whether it has real
    // text. The native side uses this verdict to pick the loading profile per site.
    function pageHealth() {
      try {
        var vh = window.innerHeight || 800, vw = window.innerWidth || 400;
        var imgs = document.getElementsByTagName('img'), loaded = 0, broken = 0, pending = 0;
        for (var i = 0; i < imgs.length; i++) {
          var im = imgs[i], s = im.getAttribute('src') || '';
          if (!s || /^data:/.test(s)) continue;
          var r = im.getBoundingClientRect();
          if (r.width < 8 || r.height < 8) continue;          // ignore tiny pixels/icons
          // A lazy image that hasn't entered view yet is NOT broken - it just hasn't loaded.
          var lazy = im.loading === 'lazy' || im.hasAttribute('data-src') || im.hasAttribute('data-lazy-src') || im.hasAttribute('data-original');
          var below = r.top > vh * 1.5;                        // well below the fold
          if (im.complete && im.naturalWidth === 0) {
            if (lazy || below) pending++;                      // give it the benefit of the doubt
            else broken++;
          } else if (im.naturalWidth > 0) loaded++;
          else pending++;                                      // still loading
        }
        var textLen = (document.body ? (document.body.innerText || '').trim().length : 0);
        // Does the page have real structure/content? (links, forms, media, headings, articles)
        var structure = 0;
        try {
          structure = document.querySelectorAll('a[href],button,input,video,form,article,h1,h2,[role=main],main,nav').length;
        } catch (e) {}
        var hasVideo = false;
        try { var vs = document.getElementsByTagName('video'); for (var k = 0; k < vs.length; k++) { if (vs[k].currentSrc || vs[k].querySelector('source')) { hasVideo = true; break; } } } catch (e) {}
        // UNHEALTHY only if the page is genuinely dead: almost no text, nothing loaded,
        // little structure, AND a real majority of in-view images are broken. A content page
        // (text, links, video) is HEALTHY even with some broken decorative/lazy images.
        var aboveFoldBroken = broken;                          // broken already excludes lazy/below-fold
        var dead = textLen < 40 && loaded === 0 && !hasVideo && structure < 5;
        var imgWall = aboveFoldBroken >= 6 && aboveFoldBroken > (loaded + 2) && textLen < 200 && !hasVideo;
        var ok = !dead && !imgWall;
        return { loaded: loaded, broken: broken, pending: pending, text: textLen, structure: structure, video: hasVideo, ok: ok };
      } catch (e) { return { ok: true }; }
    }
    function reportHealth() {
      try {
        if (window.__vpSkip && !window.__vpProbe) return;   // skip unless we're probing
        var h = pageHealth();
        if (window.VPApp && VPApp.pageHealth) VPApp.pageHealth(JSON.stringify(h));
      } catch (e) {}
    }
    // Report health as the page settles. We send an OK the moment the page looks healthy
    // (so a good page is locked in fast and never climbed), but we only send an UNHEALTHY
    // verdict at the LATER checks, after lazy content has had time to load - so a slow page
    // is never wrongly judged broken. The native side ignores reports <2.5s after a profile
    // change, so these are safe.
    function reportHealthGated(allowBad) {
      try {
        if (window.__vpSkip && !window.__vpProbe) return;
        var h = pageHealth();
        if (!h.ok && !allowBad) return;        // early pass: only report good news
        if (window.VPApp && VPApp.pageHealth) VPApp.pageHealth(JSON.stringify(h));
      } catch (e) {}
    }
    setTimeout(function () { reportHealthGated(false); }, 2500);  // fast lock-in for good pages
    setTimeout(function () { reportHealthGated(false); }, 5000);  // still only good news
    setTimeout(function () { reportHealthGated(true);  }, 9000);  // now a bad verdict is allowed
    setTimeout(function () { reportHealthGated(true);  }, 14000); // final word on slow sites
    // Catch images the moment they fail OR are added later, on any site (SPA, infinite
    // scroll, dynamic galleries). One attached handler per image.
    function armImg(im) {
      try {
        if (im.__vpArm) return; im.__vpArm = 1;
        im.addEventListener('error', function () { fixOne(im); }, { once: false });
      } catch (e) {}
    }
    function armAll() { try { var g = document.getElementsByTagName('img'); for (var i = 0; i < g.length; i++) armImg(g[i]); } catch (e) {} }
    try {
      var moImgCount = 0;
      var moImg = new MutationObserver(function (muts) {
        if (window.__vpSkip) { try { moImg.disconnect(); } catch (e) {} return; }
        for (var m = 0; m < muts.length; m++) {
          var ns = muts[m].addedNodes;
          for (var n = 0; n < ns.length; n++) {
            var nd = ns[n]; if (nd.nodeType !== 1) continue;
            if (nd.tagName === 'IMG') { armImg(nd); fixOne(nd); moImgCount++; }
            else if (nd.getElementsByTagName) { var sub = nd.getElementsByTagName('img'); for (var q = 0; q < sub.length && q < 40; q++) { armImg(sub[q]); fixOne(sub[q]); moImgCount++; } }
          }
        }
        // safety cap: on an infinite-scroll page, stop observing after a lot of images
        // so the observer can never grow memory without bound (a crash risk).
        if (moImgCount > 4000) { try { moImg.disconnect(); } catch (e) {} }
      });
      moImg.observe(document.documentElement, { childList: true, subtree: true });
      // also stop watching once the page has clearly settled, to free resources
      setTimeout(function () { try { moImg.disconnect(); } catch (e) {} }, 120000);
    } catch (e) {}
    armAll();
    // Non-ad issue checks + lazy-image rescue, after the page settles.
    setTimeout(function () { fixLazyImages(); checkLayout(); checkPlayer(); }, 1200);
    setTimeout(function () { fixLazyImages(); checkLayout(); checkPlayer(); }, 4000);
    setTimeout(function () { fixLazyImages(); checkLayout(); checkPlayer(); }, 9000);
    var sct = 0; window.addEventListener('scroll', function () {
      if (sct) return; sct = setTimeout(function () { sct = 0; killAdBoxes(); fixLazyImages(); }, 400);
    }, { passive: true });
  } catch (e) {}
  /* 0. speed: warm connections to the sites this page used last time, and prefetch a link when it is touched */
  try {
    if (window === window.top) {
      var pre = (window.VPApp && VPApp.pre) ? VPApp.pre(location.hostname) : '';
      if (pre) pre.split(',').forEach(function (x, i) {
        var l = document.createElement('link'); l.rel = i < 4 ? 'preconnect' : 'dns-prefetch'; l.href = x;
        (document.head || document.documentElement).appendChild(l);
      });
    }
    /* preconnect to the hosts this page's own resources use, so images/scripts start without a fresh handshake */
    function warm(h){ if(!h||warm.s[h])return; warm.s[h]=1; var l=document.createElement('link'); l.rel='preconnect'; l.href=h; (document.head||document.documentElement).appendChild(l); }
    warm.s={};
    if (window === window.top) {
      try {
        var seen=0;
        document.querySelectorAll('script[src],link[href],img[src]').forEach(function(n){ if(seen>12)return; var u=n.src||n.href; try{ var o=new URL(u,location.href); if(o.origin!==location.origin){ warm(o.origin); seen++; } }catch(e){} });
      } catch(e){}
    }
    /* touch or hover a link: start fetching it before the tap completes */
    /* only the CONNECTION is warmed (never the page itself): fetching a link you merely touched could trigger log-out / delete / add-to-cart links */
    function pf(a){ if(!a||a.__vpPf)return; var h=a.href; if(!/^https?:/.test(h))return; a.__vpPf=1; try{ var o=new URL(h,location.href); if(o.origin!==location.origin) warm(o.origin); }catch(e){} }
    document.addEventListener('touchstart', function (e) { var a=e.target&&e.target.closest?e.target.closest('a[href]'):null; pf(a); }, { passive: true, capture: true });
    document.addEventListener('mouseover', function (e) { var a=e.target&&e.target.closest?e.target.closest('a[href]'):null; pf(a); }, { passive: true, capture: true });
  } catch (e) {}
  /* 0b. video previews on touch screens: the thumbnail nearest the middle of the screen plays its preview, like a mouse hover would */
  try {
    var pvOn = function () { if (typeof window.__vpPrevOn === 'boolean') return window.__vpPrevOn; try { return !!(window.VPApp && VPApp.prev && VPApp.prev()); } catch (e) { return false; } };
    var DUR = /(^|\s)\d{1,2}:\d{2}(:\d{2})?(\s|$)/;
    var cur = null, ov = null, cands = [], busy = 0;
    var fire = function (el, types) {
      var r = el.getBoundingClientRect();
      types.forEach(function (t) {
        try {
          var bub = !(t === 'mouseenter' || t === 'mouseleave' || t === 'pointerenter' || t === 'pointerleave');
          var o = { bubbles: bub, cancelable: true, view: window, clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, pointerType: 'mouse' };
          el.dispatchEvent(t.indexOf('pointer') === 0 && window.PointerEvent ? new PointerEvent(t, o) : new MouseEvent(t, o));
        } catch (e) {}
      });
    };
    var isCard = function (a) {
      if (!a || a.__vpNo) return false;
      var img = a.querySelector('img'); if (!img) return false;
      var r = img.getBoundingClientRect(); if (r.width < 110 || r.height < 70 || r.width / r.height < 1.1 || r.width / r.height > 2.3) return false;
      var box = a.parentElement && a.parentElement.parentElement ? a.parentElement.parentElement : a;
      return DUR.test(a.innerText || '') || DUR.test(box.innerText || '') || !!a.querySelector('video') || /preview|webm|mp4|thumbs/i.test(a.outerHTML.slice(0, 600));
    };
    var previewUrl = function (a) {
      var img = a.querySelector('img'), els = [img, a, a.parentElement, a.parentElement && a.parentElement.parentElement];
      for (var i = 0; i < els.length; i++) {
        var e = els[i]; if (!e || !e.attributes) continue;
        for (var j = 0; j < e.attributes.length; j++) {
          var v = e.attributes[j].value;
          if (v && v.length < 600 && /\.(mp4|webm)(\?|#|$)/i.test(v) && !/^javascript/i.test(v)) { try { return new URL(v, location.href).href; } catch (x) {} }
        }
      }
      return '';
    };
    var stop = function () {
      if (!cur) return;
      var a = cur; cur = null;
      if (ov && ov.parentNode) ov.parentNode.removeChild(ov); ov = null;
      Array.prototype.forEach.call(a.querySelectorAll('video'), function (v) { try { v.pause(); } catch (e) {} });
      var img = a.querySelector('img');
      [img, a, a.parentElement].forEach(function (el) { if (el) fire(el, ['pointerout', 'pointerleave', 'mouseout', 'mouseleave']); });
    };
    var start = function (a) {
      stop(); cur = a;
      var img = a.querySelector('img');
      // sites swap the thumbnail for an animated preview picture on hover; if that picture fails, put the thumbnail back
      if (img && !img.__vpErrHook && img.complete && img.naturalWidth) {
        img.__vpErrHook = 1; var good = img.currentSrc || img.src;
        img.addEventListener('error', function () { try { if (img.src !== good) { img.removeAttribute('srcset'); img.src = good; } } catch (e) {} });
      }
      [img, a, a.parentElement].forEach(function (el) { if (el) fire(el, ['pointerover', 'pointerenter', 'mouseover', 'mouseenter', 'mousemove']); });
      var vids = a.querySelectorAll('video');
      // a preview clip that fails shows Android's grey "broken video" box over the thumbnail: hide it so the picture stays
      var hideBroken = function (v) { try { v.style.visibility = 'hidden'; } catch (e) {} };
      Array.prototype.forEach.call(vids, function (v) {
        try {
          if (!v.__vpErrHook) { v.__vpErrHook = 1; v.addEventListener('error', function () { hideBroken(v); }, true); v.addEventListener('playing', function () { v.style.visibility = ''; }); }
          if (v.error || v.networkState === 3) { hideBroken(v); return; }
          v.muted = true; v.loop = true; v.playsInline = true; v.__vpUserOk = 1; var p = v.play(); if (p && p.catch) p.catch(function () {});
        } catch (e) {}
      });
      var url = a.__vpNoPrev ? '' : previewUrl(a);
      if (url && !vids.length) {
        var host = img.parentElement || a;
        if (getComputedStyle(host).position === 'static') host.style.position = 'relative';
        var v = document.createElement('video');
        v.src = url; v.muted = true; v.loop = true; v.autoplay = true; v.playsInline = true; v.setAttribute('playsinline', '');
        // stay invisible until the clip really plays; drop it if it fails, so a broken clip never covers the thumbnail
        v.style.cssText = 'position:absolute;left:0;top:0;width:100%;height:100%;object-fit:cover;z-index:5;pointer-events:none;opacity:0;transition:opacity .2s';
        v.__vpNoCore = 1; host.appendChild(v); ov = v;
        var card = a, drop = function () { card.__vpNoPrev = 1; if (v.parentNode) v.parentNode.removeChild(v); if (ov === v) ov = null; };
        v.addEventListener('playing', function () { v.style.opacity = '1'; });
        v.addEventListener('error', drop, true);
        setTimeout(function () { if (v.parentNode && (v.readyState < 2 || v.error)) drop(); }, 6000);
        try { var p = v.play(); if (p && p.catch) p.catch(function () {}); } catch (e) {}
      }
    };
    var scan = function () {
      // a 'no' is only kept for a few seconds: cards added later (next page, load more) often have no picture size yet when first seen
      var now = Date.now();
      cands = Array.prototype.filter.call(document.querySelectorAll('a[href]'), function (a) {
        if (a.__vpCard === true) return true;
        if (a.__vpCard === false && now - (a.__vpCardAt || 0) < 4000) return false;
        a.__vpCard = isCard(a); a.__vpCardAt = now; return a.__vpCard;
      });
    };
    var pick = function () {
      if (!pvOn() || document.hidden) { stop(); return; }
      var vh = window.innerHeight, best = null, bd = 1e9;
      for (var i = 0; i < cands.length; i++) {
        var r = cands[i].getBoundingClientRect();
        if (r.bottom < vh * 0.2 || r.top > vh * 0.8 || r.height < 40) continue;
        var d = Math.abs((r.top + r.bottom) / 2 - vh / 2);
        if (d < bd) { bd = d; best = cands[i]; }
      }
      if (best !== cur) { if (best) start(best); else stop(); }
    };
    // pick the preview only once scrolling has stopped (it measures every card, which made fast scrolling stutter)
    var sched = function () { if (busy) clearTimeout(busy); busy = setTimeout(function () { busy = 0; pick(); }, 300); };
    var rescan = function () { cands.forEach(function (a) { a.__vpCard = undefined; }); scan(); sched(); };
    // the site swapped the page in place (next page without a reload): look again
    var lastHref = location.href;
    var spaCheck = function () { if (location.href !== lastHref) { lastHref = location.href; stop(); setTimeout(rescan, 700); } };
    if (window === window.top) {
      window.addEventListener('scroll', sched, { passive: true });
      document.addEventListener('touchend', sched, { passive: true, capture: true });
      document.addEventListener('DOMContentLoaded', function () { setTimeout(rescan, 600); });
      window.addEventListener('load', function () { setTimeout(rescan, 800); });
      window.addEventListener('popstate', spaCheck);
      setInterval(function () { spaCheck(); if (pvOn() && !vpScrolling()) { scan(); pick(); } }, 2500);
    }
  } catch (e) {}
  /* 1. background play: only while the app is in the background, pages are told they are still visible */
  window.__vpBg = false;
  var bg = function () { try { return window.__vpBg || window.top.__vpBg; } catch (e) { return window.__vpBg; } };
  try {
    var dh = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden'), dv = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
    Object.defineProperty(document, 'hidden', { get: function () { return bg() ? false : (dh && dh.get ? dh.get.call(document) : false); }, configurable: true });
    Object.defineProperty(document, 'visibilityState', { get: function () { return bg() ? 'visible' : (dv && dv.get ? dv.get.call(document) : 'visible'); }, configurable: true });
    ['visibilitychange', 'webkitvisibilitychange'].forEach(function (e) { document.addEventListener(e, function (ev) { if (bg()) ev.stopImmediatePropagation(); }, true); });
    window.addEventListener('blur', function (ev) { if (bg() && (ev.target === window || ev.target === document)) ev.stopImmediatePropagation(); }, true);
    window.addEventListener('pagehide', function (ev) { if (bg()) ev.stopImmediatePropagation(); }, true);
  } catch (e) {}
  /* 2. tell the app what is playing and which video files the page uses */
  setInterval(function () {
    try {
      if (!window.VPApp) return;
      var vs = document.getElementsByTagName('video'), pl = false;
      for (var i = 0; i < vs.length; i++) {
        var v = vs[i];
        if (!v.paused && !v.ended && v.readyState > 2 && !v.loop && !(v.muted && !(v.duration > 90))) pl = true;
        var s = v.currentSrc;
        if (s && s.indexOf('http') === 0 && !/googlevideo\.com/.test(s)) VPApp.media(s);
      }
      var as = document.getElementsByTagName('audio');
      for (var j = 0; j < as.length; j++) { if (!as[j].paused && !as[j].ended && as[j].readyState > 2) pl = true; }
      VPApp.playing(pl);
    } catch (e) {}
  }, 1500);
  ['play','playing'].forEach(function (ev) { document.addEventListener(ev, function (e) { try { var v = e.target; if (window.VPApp && v && v.tagName === 'VIDEO' && !v.loop && !(v.muted && !(v.duration > 90))) VPApp.playing(true); } catch (x) {} }, true); });
  /* 3. picture-in-picture: make the playing video fill the small window */
  var PIPC = '__vpPipV', PIPA = '__vpPipA', PIPH = '__vpPipH';
  function pipClear() {
    var old = document.getElementById('__vpPipStyle'); if (old) old.remove();
    [PIPC, PIPA, PIPH].forEach(function (c) { var m = document.querySelectorAll('.' + c); for (var k = 0; k < m.length; k++) m[k].classList.remove(c); });
  }
  function pipFor(el) {
    pipClear();
    el.classList.add(PIPC);
    for (var p = el; p && p !== document.documentElement; p = p.parentElement) {
      if (p !== el) p.classList.add(PIPA);
      var par = p.parentElement; if (!par) break;
      for (var q = par.firstElementChild; q; q = q.nextElementSibling) if (q !== p && !/^(SCRIPT|STYLE|LINK|META)$/.test(q.tagName)) q.classList.add(PIPH);
    }
    // Also hide every direct child of <body> that is NOT on the video's own branch — this catches fixed/sticky
    // page headers and overlays that sit outside the ancestor chain and would otherwise show in the PiP window.
    for (var bc = document.body.firstElementChild; bc; bc = bc.nextElementSibling) {
      if (/^(SCRIPT|STYLE|LINK|META)$/.test(bc.tagName)) continue;
      if (bc.classList.contains(PIPA) || bc.contains(el) || bc.id === '__vpPipStyle' || /^vp(lus)?-/.test(bc.id || '')) continue;
      bc.classList.add(PIPH);
    }
    var st = document.createElement('style'); st.id = '__vpPipStyle';
    st.textContent = 'html,body{overflow:hidden!important;background:#000!important}.' + PIPH + '{display:none!important}.' + PIPA + '{transform:none!important;filter:none!important;contain:none!important;perspective:none!important;will-change:auto!important;overflow:visible!important;clip-path:none!important;margin:0!important;padding:0!important;border:0!important;opacity:1!important;visibility:visible!important}.' + PIPC + '{position:fixed!important;top:0!important;left:0!important;right:0!important;bottom:0!important;width:100vw!important;height:100vh!important;margin:0!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important;max-width:none!important;max-height:none!important;transform:none!important;border:0!important;display:block!important;visibility:visible!important}';
    document.documentElement.appendChild(st);
  }
  function pipSelf() {
    var best = null, ba = 0, vs = document.getElementsByTagName('video');
    // prefer a real playing video; fall back to the largest video on the page so PiP never shows the page chrome
    for (var i = 0; i < vs.length; i++) { var v = vs[i], r = v.getBoundingClientRect(), a = r.width * r.height; if (!v.paused && !v.loop && !(v.muted && !(v.duration > 90)) && a >= ba) { best = v; ba = a; } }
    if (!best) { for (var j = 0; j < vs.length; j++) { var v2 = vs[j], r2 = v2.getBoundingClientRect(), a2 = r2.width * r2.height; if (a2 >= ba && (isFinite(v2.duration) ? v2.duration > 20 : a2 > 40000)) { best = v2; ba = a2; } } }
    if (!best) return false;
    pipFor(best);
    try { if (window.parent !== window) window.parent.postMessage({ __vpPipUp: 1 }, '*'); } catch (e) {}
    return true;
  }
  window.__vpPip = function (on) {
    if (!on) pipClear(); else pipSelf();
    try { var fr = document.getElementsByTagName('iframe'); for (var i = 0; i < fr.length; i++) { try { fr[i].contentWindow.postMessage({ __vpPipSet: on ? 1 : 0 }, '*'); } catch (e) {} } } catch (e) {}
  };
  window.addEventListener('message', function (e) {
    var d = e.data; if (!d || typeof d !== 'object') return;
    if (d.__vpPipSet !== undefined) { window.__vpPip(!!d.__vpPipSet); }
    else if (d.__vpPipUp) {
      var fr = document.getElementsByTagName('iframe');
      for (var i = 0; i < fr.length; i++) if (fr[i].contentWindow === e.source) { pipFor(fr[i]); try { if (window.parent !== window) window.parent.postMessage({ __vpPipUp: 1 }, '*'); } catch (x) {} break; }
    }
  });
  /* 3b. in-player video ads: skip them the moment they appear ("Visit advertiser" / "Skip ad" overlays).
     Runs only while the page has a short video, so ordinary pages pay nothing. */
  setInterval(function () {
    try {
      var vs = document.getElementsByTagName('video'), sv = [];
      for (var a = 0; a < vs.length; a++) { var d = vs[a].duration; if (isFinite(d) && d > 0 && d < 130 && !vs[a].loop && !vs[a].paused) sv.push(vs[a]); }
      if (!sv.length) return;
      var els = document.querySelectorAll('a,button,span,div'), hit = null;
      for (var i = 0; i < els.length && !hit; i++) {
        var e = els[i]; if (e.childElementCount > 2) continue;
        var tx = (e.textContent || '').trim();
        if (tx.length > 22 || tx.length < 6) continue;
        if (/^(skip ads?( ?[\u203a>\u00bb])?|close ad)$/i.test(tx)) { var r0 = e.getBoundingClientRect(); if (r0.width > 0 && r0.height > 0) { try { e.click(); } catch (x) {} } }
        else if (/^(visit advertiser|ad \d+ of \d+)$/i.test(tx)) { var r1 = e.getBoundingClientRect(); if (r1.width > 0 && r1.height > 0) hit = e; }
      }
      if (!hit) return;
      var p = hit, vid = null;
      for (var k = 0; k < 7 && p && !vid; k++) { p = p.parentElement; if (p) { for (var j = 0; j < sv.length; j++) if (p.contains(sv[j])) { vid = sv[j]; break; } } }
      if (vid) { vid.muted = true; if (vid.duration - vid.currentTime > 0.3) { try { vid.currentTime = vid.duration - 0.1; } catch (x) {} } }
    } catch (e) {}
  }, 500);
  /* 5. remove common page restrictions: forced no-zoom, blocked copy / select */
  try {
    ['copy', 'contextmenu', 'selectstart'].forEach(function (e) { document.addEventListener(e, function (ev) { ev.stopImmediatePropagation(); }, true); });
    /* page zoom is left exactly as each site sets it: forcing zoom on made pages shrink or overflow */
  } catch (e) {}
  /* 4. YouTube: strip ad data and skip whatever still shows (best effort - YouTube changes often) */
  if (/(^|\.)youtube\.com$/.test(location.hostname)) {
    var strip = function (o) {
      try {
        if (!o || typeof o !== 'object') return o;
        if (o.adPlacements) o.adPlacements = [];
        if (o.playerAds) o.playerAds = [];
        if (o.adSlots) o.adSlots = [];
        if (o.playerResponse) strip(o.playerResponse);
        if (o.auxiliaryUi && o.auxiliaryUi.messageRenderers) { /* keep */ }
      } catch (e) {}
      return o;
    };
    try {
      var _p = JSON.parse;
      JSON.parse = function (t, r) { var o = _p.call(this, t, r); try { if (o && typeof o === 'object' && (o.adPlacements || o.playerAds || o.adSlots || o.playerResponse)) strip(o); } catch (e) {} return o; };
    } catch (e) {}
    try {
      var _f = window.fetch;
      window.fetch = function () {
        var a = arguments, u = a[0] && a[0].url ? a[0].url : a[0], p = _f.apply(this, a);
        if (typeof u === 'string' && u.indexOf('/youtubei/v1/player') > -1) {
          return p.then(function (r) {
            return r.clone().text().then(function (t) {
              try { var o = _p.call(JSON, t); strip(o); t = JSON.stringify(o); } catch (e) {}
              return new Response(t, { status: r.status, statusText: r.statusText, headers: r.headers });
            });
          });
        }
        return p;
      };
    } catch (e) {}
    try {
      var val;
      Object.defineProperty(window, 'ytInitialPlayerResponse', { configurable: true, get: function () { return val; }, set: function (v) { val = strip(v); } });
    } catch (e) {}
    setInterval(function () {
      try {
        var pl = document.querySelector('.html5-video-player');
        if (pl && pl.classList.contains('ad-showing')) {
          var sk = document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button');
          if (sk) sk.click();
          var v = document.querySelector('video.html5-main-video');
          if (v && isFinite(v.duration) && v.duration > 0) { v.muted = true; v.playbackRate = 16; v.currentTime = Math.max(0, v.duration - 0.05); }
        }
      } catch (e) {}
    }, 400);
  }
})();

/* ---- Google Lens results: "Videos only" filter (with a switch to show everything) ----
   Lens has no videos-only tab, so on its results page the browser hides the result cards that do not look like a
   video page (video sites, or a title that says video / watch / episode / a running time). One tap shows everything. */
(function () {
  try {
    if (window !== window.top || window.__vpLensF) return;
    if (!/(^|\.)google\.[a-z.]+$/.test(location.hostname) || location.pathname.indexOf('/search') !== 0) return;
    window.__vpLensF = 1;
    var only = true; try { only = localStorage.getItem('vpLensAll') !== '1'; } catch (e) {}
    var VHOST = /(youtube\.|youtu\.be|dailymotion|vimeo|tiktok|instagram|facebook\.com|fb\.watch|twitter\.com|(^|\.)x\.com|bilibili|twitch|rumble|odysee|hotstar|netflix|primevideo|mxplayer|zee5|sonyliv|jiocinema|imdb\.com|tube|video|vid|porn|xnxx|xhamster|spankbang|stream|watch|movie|film|cinema|anime|drama|serial|episode|(^|\.)tv\.|\.tv$)/i;
    var VTEXT = /(video|watch|episode|full movie|movie|trailer|clip|scene|season|\bep\.? ?\d|\b\d{1,2}:\d{2}\b|\bHD\b|1080p|720p)/i;
    var chip, timer, busy = false;
    function isLens() {
      var t = document.body ? document.body.innerText.slice(0, 4000) : '';
      return /Visual matches|Exact matches/i.test(t);
    }
    function ext(a) { try { var h = new URL(a.href, location.href).hostname; return /^https?:/.test(a.href) && !/(^|\.)google\.|gstatic|googleusercontent/.test(h) ? h : ''; } catch (e) { return ''; } }
    function run() {
      if (busy || !document.body) return; busy = true;
      try {
        if (!isLens()) { if (chip) chip.style.display = 'none'; return; }
        var as = [].filter.call(document.querySelectorAll('a[href]'), function (a) { return !!ext(a); });
        var cards = [], seen = [];
        as.forEach(function (a) {
          var el = a;
          while (el.parentElement && el.parentElement !== document.body) {
            var p = el.parentElement, hrefs = {}, n = 0;
            for (var i = 0; i < as.length; i++) if (p.contains(as[i]) && !hrefs[as[i].href]) { hrefs[as[i].href] = 1; n++; }
            if (n > 1) break; el = p;
          }
          if (seen.indexOf(el) >= 0) return; seen.push(el);
          var vid = VHOST.test(ext(a)) || VTEXT.test((el.innerText || '') + ' ' + a.href);
          cards.push([el, vid]);
        });
        var nv = cards.filter(function (c) { return c[1]; }).length;
        cards.forEach(function (c) { c[0].style.display = (only && nv > 0 && !c[1]) ? 'none' : ''; });
        if (!chip) {
          chip = document.createElement('button');
          chip.style.cssText = 'position:fixed;left:50%;transform:translateX(-50%);bottom:74px;z-index:2147483646;background:#E2B33C;color:#1a1405;border:0;border-radius:22px;padding:11px 18px;font:600 14px system-ui,sans-serif;box-shadow:0 4px 14px rgba(0,0,0,.5)';
          chip.onclick = function () { only = !only; try { localStorage.setItem('vpLensAll', only ? '0' : '1'); } catch (e) {} run(); };
          document.body.appendChild(chip);
        }
        chip.style.display = cards.length ? '' : 'none';
        chip.textContent = only ? (nv > 0 ? '🎬 Videos only (' + nv + ') · tap to show everything' : 'No video results here · showing everything')
                                : 'Showing everything · tap for videos only';
      } catch (e) {} finally { busy = false; }
    }
    function later() { clearTimeout(timer); timer = setTimeout(run, 700); }
    var start = function () { later(); try { new MutationObserver(function (m) { if (chip && m.length === 1 && m[0].target === chip) return; later(); }).observe(document.body, { childList: true, subtree: true }); } catch (e) {} };
    if (document.body) start(); else document.addEventListener('DOMContentLoaded', start);
  } catch (e) {}
})();

/* ---- download finder (reports to the NATIVE toolbar icon) ----
   Scans the page for downloadable video/audio/image sources and hands the list
   to the native side via VPApp.dlFound(json). The count shows on the toolbar
   download icon (dlIcon/dlBadge); tapping it opens the native list. This script
   draws NOTHING on the page, so it never takes page or tab space — like Chrome. */
(function () {
  try {
    if (window !== window.top || window.__vpDlF) return; window.__vpDlF = 1;
    var found = [], seen = {};
    function human(b) { return b >= 1048576 ? (b / 1048576).toFixed(0) + ' MB' : b >= 1024 ? (b / 1024).toFixed(0) + ' KB' : ''; }
    function qual(u) { var m = /(\d{3,4})p/.exec(u) || /[_\-\/](\d{3,4})[_\-\.]/.exec(u); return m ? m[1] + 'p' : ''; }
    function kindOf(u) {
      if (/\.(mp4|m3u8|webm|mkv|mov|m4v|ts)(\?|#|$)/i.test(u)) return 'video';
      if (/\.(mp3|m4a|aac|ogg|wav|opus)(\?|#|$)/i.test(u)) return 'audio';
      if (/\.(jpe?g|png|webp|gif|bmp|heic|avif)(\?|#|$)/i.test(u)) return 'image';
      return '';
    }
    // Dedup by the file's basename (ignore ?token=... and host), so the same clip
    // served via two tokened URLs isn't listed twice.
    function keyOf(u) { try { var p = u.split('#')[0].split('?')[0]; var b = p.substring(p.lastIndexOf('/') + 1); return b || p; } catch (e) { return u; } }
    function add(u, label) {
      if (!u || !/^https?:/.test(u)) return;
      var k = keyOf(u); if (seen[u] || seen['k:' + k]) return;
      var kind = kindOf(u); if (!kind) return;
      seen[u] = 1; seen['k:' + k] = 1;
      found.push({ u: u, k: kind, q: qual(u), label: label || '' }); render();
    }
    function scanDom() {
      try {
        [].forEach.call(document.querySelectorAll('video,source'), function (el) {
          // Skip hover/preview clips inside a thumbnail link on a feed page - they are
          // tiny 360p previews, not the real downloadable video. Only offer a video
          // element that is NOT inside an <a href> (i.e. the real player on a watch page).
          var vid = el.tagName === 'SOURCE' ? el.parentElement : el;
          if (vid && vid.closest && vid.closest('a[href]')) return;
          if (el.src) add(el.src);
          if (el.currentSrc) add(el.currentSrc);
        });
        // mediaDefinition / sources arrays some players put in inline scripts
        var html = document.documentElement.innerHTML, re = /(https?:[^"'\\\s]+\.(?:mp4|m3u8|mp3|m4a|jpe?g|png|webp)[^"'\\\s]*)/gi, m;
        while ((m = re.exec(html)) && found.length < 40) add(m[1].replace(/\\\//g, '/'));
        // big images on the page (posters, gallery) — skip tiny icons
        [].forEach.call(document.querySelectorAll('img'), function (im) { try { if (im.naturalWidth >= 400 && im.naturalHeight >= 400) add(im.currentSrc || im.src); } catch (e) {} });
      } catch (e) {}
    }
    // No floating pill. We hand the found sources to the NATIVE toolbar icon
    // (dlIcon/dlBadge in MainActivity) so it never takes any page/tab space —
    // exactly like Chrome's own download counter in the toolbar.
    var lastSent = '';
    function render() {
      if (!found.length) return;
      try {
        var out = found.map(function (f) {
          return { u: f.u, k: f.k, q: f.q || '', label: f.label || '' };
        });
        var json = JSON.stringify(out);
        if (json === lastSent) return;      // nothing new, don't spam the bridge
        lastSent = json;
        if (window.VPApp && VPApp.dlFound) VPApp.dlFound(json);
      } catch (e) {}
    }
    var n = 0, iv = setInterval(function () { scanDom(); if (++n > 20) clearInterval(iv); }, 1500);
    document.addEventListener('DOMContentLoaded', scanDom);
    setTimeout(scanDom, 1200);
  } catch (e) {}
})();
