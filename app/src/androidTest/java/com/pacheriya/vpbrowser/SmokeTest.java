package com.pacheriya.vpbrowser;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Real UI tests that run on the CI emulator. They drive the actual app (no mocks).
 * Every failure message says what was really on the screen, so a failure can be diagnosed from the log.
 */
@RunWith(AndroidJUnit4.class)
public class SmokeTest {
    private static final String PKG = "com.pacheriya.vpbrowser";
    private static final String BOX = "android.widget.AutoCompleteTextView";
    private UiDevice d;

    /** Live websites and the shared CI emulator are sometimes slow: a test gets up to 3 tries, and fails only if every try fails. */
    @Rule public TestRule retry = new TestRule() {
        public Statement apply(final Statement base, final Description desc) {
            return new Statement() {
                public void evaluate() throws Throwable {
                    Throwable last = null;
                    for (int i = 1; i <= 3; i++) {
                        try { base.evaluate(); return; }
                        catch (Throwable t) { last = t; System.out.println("RETRY " + desc.getMethodName() + " try " + i + " failed: " + t); setUp(); }
                    }
                    throw last;
                }
            };
        }
    };

    @Before public void setUp() throws Exception {
        d = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        d.wakeUp();
        try { d.executeShellCommand("pm grant " + PKG + " android.permission.POST_NOTIFICATIONS"); } catch (Exception e) { /* ignore */ }
        d.pressHome();
    }

    /** What is on the screen right now: top package + the first visible texts. Goes into every failure message. */
    private String screen() {
        String shot = "";
        try {
            java.io.File dir = new java.io.File(InstrumentationRegistry.getInstrumentation().getTargetContext().getExternalFilesDir(null), "shots");
            dir.mkdirs();
            java.io.File f = new java.io.File(dir, (System.currentTimeMillis() % 1000000) + ".png");
            if (d.takeScreenshot(f, 0.5f, 60)) shot = " shot=" + f.getName();
        } catch (Throwable e) { /* ignore */ }
        try {   // is the page area really drawn? count colours and note the most common one
            android.graphics.Bitmap b = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            java.util.HashMap<Integer, Integer> cnt = new java.util.HashMap<Integer, Integer>();
            int top = b.getHeight() / 5, bot = b.getHeight() * 4 / 5;
            for (int y = top; y < bot; y += 12) for (int x = 0; x < b.getWidth(); x += 12) { int c = b.getPixel(x, y) & 0xF0F0F0; Integer n = cnt.get(c); cnt.put(c, n == null ? 1 : n + 1); }
            int best = 0, bc = 0; for (java.util.Map.Entry<Integer, Integer> e : cnt.entrySet()) if (e.getValue() > best) { best = e.getValue(); bc = e.getKey(); }
            shot += " colours=" + cnt.size() + " main=#" + Integer.toHexString(bc);
        } catch (Throwable e) { /* ignore */ }
        StringBuilder sb = new StringBuilder(" | ON SCREEN: pkg=" + d.getCurrentPackageName() + shot + " texts=[");
        try {
            int n = 0;
            for (UiObject2 o : d.findObjects(By.textContains(""))) {
                String t = o.getText();
                if (t == null || t.trim().isEmpty()) continue;
                sb.append(t.length() > 40 ? t.substring(0, 40) : t).append(" ; ");
                if (++n >= 14) break;
            }
        } catch (Throwable e) { sb.append("?"); }
        return sb.append("]").toString();
    }

    /** Emulators on shared CI machines throw "isn't responding" dialogs for system apps: wave them away. */
    private void dismissSystemDialogs() {
        for (String b : new String[]{"Wait", "Close app", "OK", "Later", "Allow"}) {
            try { UiObject2 o = d.findObject(By.text(b)); if (o != null) { o.click(); d.waitForIdle(); } } catch (Throwable e) { /* ignore */ }
        }
    }

    private void launch() {
        Context c = ApplicationProvider.getApplicationContext();
        Intent i = c.getPackageManager().getLaunchIntentForPackage(PKG);
        assertNotNull("No launch intent for the app", i);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        c.startActivity(i);
        for (int k = 0; k < 6 && !d.hasObject(By.pkg(PKG).clazz(BOX)); k++) {
            d.wait(Until.hasObject(By.pkg(PKG).clazz(BOX)), 10000);
            dismissSystemDialogs();
            if (k >= 1 && !PKG.equals(d.getCurrentPackageName())) c.startActivity(i);   // the emulator dropped the launch: start it again
        }
        for (int k = 0; k < 2; k++) {
            UiObject2 home = d.findObject(By.text("\u2302"));
            if (home != null) { home.click(); d.waitForIdle(); }
            if (see("pick a site", 20000)) break;
        }
    }

    /** WebView shows a page's text either as text or as a content description (it differs by Android version), so look for both. */
    private UiObject2 find(String txt) {
        UiObject2 o = d.findObject(By.textContains(txt));
        return o != null ? o : d.findObject(By.descContains(txt));
    }
    private boolean see(String txt, long ms) {
        long end = System.currentTimeMillis() + ms;
        do {
            if (find(txt) != null) return true;
            d.wait(Until.hasObject(By.textContains(txt)), 1000);
        } while (System.currentTimeMillis() < end);
        return find(txt) != null;
    }
    /** Scroll a native list (menu, dialog) - not the web page - until the text shows. */
    private boolean scrollTo(String txt) {
        for (int k = 0; k < 6 && find(txt) == null; k++) {
            UiObject2 list = d.findObject(By.scrollable(true).pkg(PKG).clazz(java.util.regex.Pattern.compile(".*(ListView|ScrollView|RecyclerView).*")));
            if (list == null) list = d.findObject(By.scrollable(true).pkg(PKG));
            if (list == null) break;
            try { list.scroll(androidx.test.uiautomator.Direction.DOWN, 0.6f); } catch (Throwable e) { /* list was re-drawn: look again */ }
            d.waitForIdle();
        }
        return find(txt) != null;
    }
    /** A web page's drop-down list (select) shows its chosen value in a child view on some Android versions: look inside each one. */
    private UiObject2 dropDown(String txt) {
        try {
            for (UiObject2 s : d.findObjects(By.pkg(PKG).clazz(java.util.regex.Pattern.compile(".*(Spinner|ComboBox).*")))) {
                if (hasText(s, txt)) return s;
                for (UiObject2 ch : s.getChildren()) if (hasText(ch, txt)) return s;
            }
        } catch (Throwable e) { /* list re-drew */ }
        return null;
    }
    private static boolean hasText(UiObject2 o, String txt) {
        String t = o.getText(), c = o.getContentDescription();
        return (t != null && t.contains(txt)) || (c != null && c.contains(txt));
    }
    private int dropDowns() {
        try { return d.findObjects(By.pkg(PKG).clazz(java.util.regex.Pattern.compile(".*(Spinner|ComboBox).*"))).size(); } catch (Throwable e) { return 0; }
    }
    private void tap(String txt) {
        see(txt, 5000);
        UiObject2 o = find(txt);
        for (int k = 0; o == null && "Search type".equals(txt) && k < 10; k++) {   // newer WebView may show the list late, or as a Spinner named after the chosen engine
            o = d.findObject(By.clazz("android.widget.Spinner").pkg(PKG));
            if (o == null) o = d.findObject(By.text("Google"));
            if (o == null) { d.wait(Until.hasObject(By.descContains("Search type")), 1000); o = find(txt); }
        }
        if (o == null) o = dropDown(txt);
        assertNotNull("'" + txt + "' not found" + screen(), o);
        try { o.click(); } catch (androidx.test.uiautomator.StaleObjectException e) { o = find(txt); assertNotNull("'" + txt + "' went away" + screen(), o); o.click(); }
        d.waitForIdle();
    }

    @Test public void appLaunches() {
        launch();
        assertTrue("App did not open" + screen(), d.hasObject(By.pkg(PKG).clazz(BOX)));
    }

    /** The address box: by its class, or (Android 15 reports it differently while it has the keyboard) as the app's text field. */
    private UiObject2 addrBox(long ms) {
        long end = System.currentTimeMillis() + ms;
        do {
            UiObject2 b = d.findObject(By.clazz(BOX));
            if (b == null) b = d.findObject(By.pkg(PKG).clazz("android.widget.EditText").focused(true));
            if (b == null) b = d.findObject(By.pkg(PKG).text("Search or type address"));
            if (b == null) b = d.findObject(By.pkg(PKG).hint("Search or type address"));
            if (b != null) return b;
            d.wait(Until.hasObject(By.clazz(BOX)), 1000);
        } while (System.currentTimeMillis() < end);
        return null;
    }
    /** Type into the address box; the box can be re-created while it takes focus, so look it up again each time. */
    private void typeAddress(String addr) {
        for (int k = 0; k < 4; k++) {
            UiObject2 b = addrBox(20000);
            assertNotNull("Address box not found" + screen(), b);
            try { b.click(); d.waitForIdle(); b = addrBox(5000); if (b == null) continue; b.setText(addr); }
            catch (androidx.test.uiautomator.StaleObjectException e) { continue; }
            UiObject2 chk = addrBox(1000);
            if (chk != null && addr.equals(chk.getText())) break;
        }
        d.pressEnter();
    }

    @Test public void loadsAWebsite() {
        launch();
        typeAddress("example.com");
        assertTrue("example.com did not load" + screen(), d.wait(Until.hasObject(By.textContains("Example Domain")), 45000));
    }

    /** The Home page is drawn, and the Video finder opens from its "Search type" list. */
    @Test public void homeAndFinderOpen() {
        launch();
        assertTrue("Home page did not draw" + screen(), see("Assistant", 30000));
        tap("Search type");
        assertTrue("Search type list did not open" + screen(), see("Video finder", 15000));
        tap("Video finder");
        assertTrue("Video finder did not open" + screen(), see("Choose a clip", 30000));
    }

    /** The Assistant page opens from Home (its web search itself needs the internet and is checked on the phone). */
    @Test public void assistantOpens() {
        launch();
        assertTrue("Home page did not draw" + screen(), see("Assistant", 30000));
        tap("Assistant");
        assertTrue("Assistant page did not open" + screen(), d.wait(Until.gone(By.textContains("pick a site")), 20000));
    }

    // ---------- helpers for the full feature sweep ----------
    private void go(String addr) {
        typeAddress(addr);
    }
    /** Open the ⋮ menu and tap an item (opening the menu's groups / scrolling if the item is not showing yet). */
    private void menu(String item) {
        UiObject2 m = d.findObject(By.text("⋮"));
        assertNotNull("Menu button not found" + screen(), m);
        m.click();
        if (!see(item, 2500)) {
            for (String grp : new String[]{"This page", "Library", "Video & tools"}) {
                if (item.equals(grp)) continue;
                if (scrollTo(grp)) { UiObject2 g = find(grp); if (g != null) { g.click(); d.waitForIdle(); } }
                if (scrollTo(item)) break;
            }
        }
        assertTrue("Menu item '" + item + "' not found" + screen(), scrollTo(item));
        tap(item);
    }
    private void openManga() {
        launch();
        assertTrue("Home page did not draw" + screen(), see("Assistant", 30000));
        tap("Search type");
        assertTrue("Search type list did not open" + screen(), see("Video finder", 15000));
        UiObject2 mg = d.findObject(By.text("Manga"));
        if (mg == null) mg = d.findObject(By.desc("Manga"));
        assertNotNull("Manga choice not found" + screen(), mg);
        mg.click(); d.waitForIdle();
        UiObject2 goBtn = d.findObject(By.text("➜"));
        if (goBtn != null && find("Any chapters") == null) goBtn.click();
        long end = System.currentTimeMillis() + 40000;
        while (System.currentTimeMillis() < end && find("Any chapters") == null && find("All genres") == null && dropDown("All genres") == null) {
            UiObject2 safe = find("Keep safe content");   // first-run age question
            if (safe != null) { safe.click(); d.waitForIdle(); }
            d.wait(Until.hasObject(By.textContains("Any chapters")), 2000);
        }
        UiObject2 safe = find("Keep safe content");
        if (safe != null) { safe.click(); d.waitForIdle(); }
        assertTrue("Manga page did not open (no filters)" + screen(), see("All genres", 5000) || see("Any chapters", 1000) || dropDown("All genres") != null || dropDowns() >= 3);
    }

    @Test public void assistantSearchesTheWeb() {
        launch();
        assertTrue("Home page did not draw" + screen(), see("Assistant", 30000));
        tap("Assistant");
        assertTrue("Assistant input not found" + screen(), d.wait(Until.hasObject(By.clazz("android.widget.EditText")), 30000));
        d.findObject(By.clazz("android.widget.EditText")).setText("capital of France");
        UiObject2 send = d.findObject(By.text("\u27A4")); if (send != null) send.click(); else d.pressEnter();
        assertTrue("Assistant found no web sources" + screen(), see("Sources", 70000));
        assertFalse("Assistant answer shows a site's donation banner" + screen(), d.hasObject(By.textContains("please gi")) || d.hasObject(By.descContains("please gi")));
        assertFalse("Assistant says it could not reach the web" + screen(), d.hasObject(By.textContains("could not reach")));
    }

    @Test public void mangaPageHasSortGenreStatusChapterFilters() {
        openManga();
        assertTrue("No genre filter" + screen(), see("All genres", 5000) || dropDown("All genres") != null || dropDowns() >= 3);
    }

    @Test public void mangaGenreListShowsNames() {
        openManga();
        tap("All genres");
        assertTrue("Genre list has no 'Action' entry" + screen(), see("Action", 10000));
        assertFalse("Genre list still shows ID codes" + screen(), d.hasObject(By.text(java.util.regex.Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-.*"))));
    }

    @Test public void mangaSearchShowsResultsWithChapterCounts() {
        openManga();
        UiObject2 q = d.findObject(By.clazz("android.widget.EditText"));
        assertNotNull("Manga search box not found" + screen(), q);
        q.setText("one piece");
        UiObject2 goB = d.findObject(By.text("Go")); if (goB != null) goB.click(); else d.pressEnter();
        assertTrue("Manga search gave no results" + screen(), see("Results for", 45000));
        java.util.regex.Pattern chN = java.util.regex.Pattern.compile(".*\\d+ ch.*");
        long end = System.currentTimeMillis() + 60000;
        boolean counts = false;
        while (!counts && System.currentTimeMillis() < end) {
            counts = d.hasObject(By.text(chN)) || d.hasObject(By.desc(chN));
            if (!counts) d.wait(Until.hasObject(By.text(chN)), 2000);
        }
        assertTrue("No chapter counts on the cards" + screen(), counts);
    }

    @Test public void settingsOpen() {
        launch(); menu("Settings");
        assertTrue("Settings list did not open" + screen(), see("Block ads", 8000));
        assertTrue("Check for update missing from Settings" + screen(), scrollTo("Check for update"));
    }

    @Test public void historyRecordsVisitedPage() {
        launch(); go("example.com");
        assertTrue("example.com did not load" + screen(), see("Example Domain", 45000));
        menu("History");
        assertTrue("History page did not open" + screen(), see("History", 15000));
        assertTrue("Visited page is not in History" + screen(), see("xample", 15000));
    }

    @Test public void tabSwitcherOpensAndAddsTab() {
        launch();
        UiObject2 tb = d.findObject(By.text("1"));
        assertNotNull("Tab button not found" + screen(), tb);
        tb.click();
        assertTrue("Tab switcher did not open" + screen(), see("+  New tab", 8000));
        d.findObject(By.textContains("+  New tab")).click();
        assertTrue("Tab count did not become 2" + screen(), d.wait(Until.hasObject(By.text("2")), 10000));
        assertFalse("Keyboard/address box grabbed focus after tab change" + screen(), d.findObject(By.clazz(BOX)).isFocused());
    }

    @Test public void findInPageOpens() {
        launch(); go("example.com");
        assertTrue("example.com did not load" + screen(), see("Example Domain", 45000));
        menu("Find in page");
        assertTrue("Find bar did not open" + screen(), d.wait(Until.hasObject(By.text("▼")), 8000));
    }

    @Test public void readingModeOpensOnAnArticle() {
        launch(); go("en.m.wikipedia.org/wiki/Jaipur");
        assertTrue("Wikipedia article did not load" + screen(), see("Jaipur", 60000));
        menu("Reading mode");
        d.waitForIdle();
        assertFalse("Reading mode says no article text" + screen(), see("No article", 6000));
        assertTrue("Article text missing in reading mode" + screen(), see("Jaipur", 10000));
    }

    @Test public void diagnosticsOpen() {
        launch(); menu("Diagnostics");
        assertTrue("Diagnostics page did not open" + screen(), see("Diagnostics", 15000));
    }

    @Test public void downloadsLibraryOpens() {
        launch(); menu("Downloads & videos");
        assertTrue("Downloads / videos page did not open" + screen(), see("Videos", 15000));
    }

    @Test public void safeBrowsingWarnsOnScamAddress() {
        launch(); go("secure-login-verify-account.com");
        assertTrue("No warning for a scam-pattern address" + screen(), see("anyway", 10000));
    }

    @Test public void videoPanelHasWorkingControls() {
        launch(); go("commons.m.wikimedia.org/wiki/File:Big_Buck_Bunny_4K.webm");
        assertTrue("Video test page did not load" + screen(), see("Big Buck Bunny", 60000));
        assertTrue("Video Plus button (clapper) did not appear on a page with a video" + screen(), d.wait(Until.hasObject(By.text("🎬")), 20000));
        tap("🎬");
        assertTrue("Panel has no Speed row" + screen(), see("1.5x", 8000));
        panelTo("Aspect:");
        assertTrue("No Aspect button" + screen(), see("Aspect: fit", 5000));
        tap("Aspect:");
        assertTrue("Aspect button did not change to 'fill'" + screen(), see("Aspect: fill", 5000));
        tap("Aspect:"); tap("Aspect:"); tap("Aspect:"); tap("Aspect:"); tap("Aspect:"); tap("Aspect:"); tap("Aspect:");   // back to 'fit' for the next run
        panelTo("Rotation:");
        assertTrue("No Rotation lock button" + screen(), see("Rotation: auto", 5000));
        assertTrue("No Quality button" + screen(), see("Quality: auto", 3000));
        assertTrue("No Exit button" + screen(), see("Exit fullscreen", 3000));
        tap("Rotation:");
        d.waitForIdle(); panelTo("Rotation:");   // the screen turns to landscape, so the panel moves
        assertTrue("Rotation lock did not switch to landscape" + screen(), see("LOCKED landscape", 8000));
        // back to 'auto' for the next tests (the panel may close while the screen turns, so look again each time)
        for (int k = 0; k < 4; k++) {
            panelTo("Rotation:");
            UiObject2 r = find("Rotation:");
            if (r == null) continue;
            try {
                String tx = r.getText() != null ? r.getText() : String.valueOf(r.getContentDescription());
                if (tx.contains("auto")) break;
                r.click(); d.waitForIdle();
            } catch (androidx.test.uiautomator.StaleObjectException e) { /* the panel re-drew: look again */ }
        }
    }

    /** Scroll the player panel (touching only the panel, so it stays open) until a button shows; re-open the panel if it closed. */
    private void panelTo(String txt) {
        for (int k = 0; k < 6 && find(txt) == null; k++) {
            // swipe from the LOWEST visible panel row: starting near the panel's top left almost no room to move
            android.graphics.Rect r = null;
            for (String anchor : new String[]{"1.5x", "Contrast", "Original", "Cinema", "Vivid", "HD boost", "Punchy"}) {
                UiObject2 o = find(anchor); if (o == null) continue;
                try { android.graphics.Rect b = o.getVisibleBounds(); if (r == null || b.centerY() > r.centerY()) r = b; } catch (androidx.test.uiautomator.StaleObjectException e) { /* re-drew */ }
            }
            if (r == null) { tap("🎬"); see("Original", 5000); continue; }   // the panel closed: open it again
            int h = d.getDisplayHeight(), y0 = Math.min(r.centerY(), h * 4 / 5), y1 = Math.max(y0 - h / 3, h / 8);
            if (y0 - y1 < h / 10) y1 = Math.max(y0 - h / 10, 1);
            d.swipe(r.centerX(), y0, r.centerX(), y1, 25);
            d.waitForIdle();
        }
    }
}
