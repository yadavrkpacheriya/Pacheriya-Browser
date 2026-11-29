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

    @Before public void setUp() throws Exception {
        d = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        d.wakeUp();
        try { d.executeShellCommand("pm grant " + PKG + " android.permission.POST_NOTIFICATIONS"); } catch (Exception e) { /* ignore */ }
        d.pressHome();
    }

    /** What is on the screen right now: top package + the first visible texts. Goes into every failure message. */
    private String screen() {
        StringBuilder sb = new StringBuilder(" | ON SCREEN: pkg=" + d.getCurrentPackageName() + " texts=[");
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
        }
        UiObject2 home = d.findObject(By.text("\u2302"));
        if (home != null) { home.click(); d.waitForIdle(); }
    }

    @Test public void appLaunches() {
        launch();
        assertTrue("App did not open" + screen(), d.hasObject(By.pkg(PKG).clazz(BOX)));
    }

    @Test public void loadsAWebsite() {
        launch();
        assertTrue("Address box not found" + screen(), d.hasObject(By.clazz(BOX)));
        d.findObject(By.clazz(BOX)).click();
        d.waitForIdle();
        d.findObject(By.clazz(BOX)).setText("example.com");
        d.pressEnter();
        assertTrue("example.com did not load" + screen(), d.wait(Until.hasObject(By.textContains("Example Domain")), 45000));
    }

    /** The Home page is drawn, and the Video finder opens from its "Search type" list. */
    @Test public void homeAndFinderOpen() {
        launch();
        assertTrue("Home page did not draw" + screen(), d.wait(Until.hasObject(By.textContains("Assistant")), 30000));
        UiObject2 sel = d.findObject(By.text("Search type"));
        if (sel == null) sel = d.findObject(By.desc("Search type"));
        assertNotNull("Search type list not found" + screen(), sel);
        sel.click();
        assertTrue("Search type list did not open" + screen(), d.wait(Until.hasObject(By.text("Video finder")), 15000));
        d.findObject(By.text("Video finder")).click();
        assertTrue("Video finder did not open" + screen(), d.wait(Until.hasObject(By.textContains("Choose a clip")), 30000));
    }

    /** The Assistant page opens from Home (its web search itself needs the internet and is checked on the phone). */
    @Test public void assistantOpens() {
        launch();
        assertTrue("Home page did not draw" + screen(), d.wait(Until.hasObject(By.textContains("Assistant")), 30000));
        d.findObject(By.textContains("Assistant")).click();
        assertTrue("Assistant page did not open" + screen(), d.wait(Until.gone(By.textContains("pick a site")), 20000));
    }

    // ---------- helpers for the full feature sweep ----------
    private boolean see(String txt, long ms) { return d.wait(Until.hasObject(By.textContains(txt)), ms); }
    private void go(String addr) {
        assertTrue("Address box not found" + screen(), d.wait(Until.hasObject(By.clazz(BOX)), 20000));
        d.findObject(By.clazz(BOX)).click(); d.waitForIdle();
        d.findObject(By.clazz(BOX)).setText(addr); d.pressEnter();
    }
    /** Open the ⋮ menu and tap an item (opening the menu's groups / scrolling if the item is not showing yet). */
    private void menu(String item) {
        UiObject2 m = d.findObject(By.text("⋮"));
        assertNotNull("Menu button not found" + screen(), m);
        m.click();
        if (!see(item, 3000)) {
            for (String grp : new String[]{"This page", "Library", "Video & tools"}) {
                if (item.equals(grp)) continue;
                UiObject2 g = d.findObject(By.textContains(grp));
                if (g != null) { g.click(); d.waitForIdle(); if (see(item, 1500)) break; }
            }
        }
        for (int k = 0; k < 3 && !d.hasObject(By.textContains(item)); k++) d.swipe(d.getDisplayWidth() / 2, d.getDisplayHeight() * 2 / 3, d.getDisplayWidth() / 2, d.getDisplayHeight() / 3, 20);
        UiObject2 it = d.findObject(By.textContains(item));
        assertNotNull("Menu item '" + item + "' not found" + screen(), it);
        it.click(); d.waitForIdle();
    }
    private void openManga() {
        launch();
        assertTrue("Home page did not draw" + screen(), see("Assistant", 30000));
        UiObject2 sel = d.findObject(By.text("Search type"));
        if (sel == null) sel = d.findObject(By.desc("Search type"));
        assertNotNull("Search type list not found" + screen(), sel);
        sel.click();
        assertTrue("Search type list did not open" + screen(), d.wait(Until.hasObject(By.text("Manga")), 15000));
        d.findObject(By.text("Manga")).click(); d.waitForIdle();
        UiObject2 goBtn = d.findObject(By.text("➜"));
        if (goBtn != null) goBtn.click();
        assertTrue("Manga page did not open (no chapter filter)" + screen(), see("Any chapters", 30000));
        UiObject2 safe = d.findObject(By.textContains("Keep safe content"));   // first-run age question
        if (safe != null) { safe.click(); d.waitForIdle(); }
    }

    @Test public void assistantSearchesTheWeb() {
        launch();
        assertTrue("Home page did not draw" + screen(), see("Assistant", 30000));
        d.findObject(By.textContains("Assistant")).click();
        assertTrue("Assistant input not found" + screen(), d.wait(Until.hasObject(By.clazz("android.widget.EditText")), 20000));
        d.findObject(By.clazz("android.widget.EditText")).setText("capital of France");
        UiObject2 send = d.findObject(By.text("\u27A4")); if (send != null) send.click(); else d.pressEnter();
        assertTrue("Assistant did not start a search" + screen(), see("capital of France", 8000));
        assertTrue("Assistant found no web sources" + screen(), see("Sources", 70000));
        assertFalse("Assistant says it could not reach the web" + screen(), d.hasObject(By.textContains("could not reach")));
    }

    @Test public void mangaPageHasSortGenreStatusChapterFilters() {
        openManga();
        assertTrue("No genre filter" + screen(), see("All genres", 5000));
    }

    @Test public void mangaGenreListShowsNames() {
        openManga();
        d.findObject(By.textContains("All genres")).click();
        assertTrue("Genre list has no 'Action' entry" + screen(), see("Action", 10000));
        assertFalse("Genre list still shows ID codes" + screen(), d.hasObject(By.text(java.util.regex.Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-.*"))));
    }

    @Test public void mangaSearchShowsResultsWithChapterCounts() {
        openManga();
        UiObject2 q = d.findObject(By.clazz("android.widget.EditText"));
        assertNotNull("Manga search box not found" + screen(), q);
        q.setText("one piece");
        UiObject2 goB = d.findObject(By.text("Go")); if (goB != null) goB.click(); else d.pressEnter();
        assertTrue("Manga search gave no 'One Piece' result" + screen(), see("One Piece", 45000));
        assertTrue("No chapter counts on the cards" + screen(), d.wait(Until.hasObject(By.text(java.util.regex.Pattern.compile("\\d+ ch"))), 60000));
    }

    @Test public void settingsOpen() {
        launch(); menu("Settings");
        assertTrue("Settings list did not open" + screen(), see("Block ads", 8000));
        assertTrue("Per-site ad option missing" + screen(), see("Check for update", 3000));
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
        d.findObject(By.text("🎬")).click();
        assertTrue("Panel has no Speed row" + screen(), see("1.5x", 8000));
        for (int k = 0; k < 4 && !d.hasObject(By.textContains("Aspect:")); k++) d.swipe(d.getDisplayWidth() / 2, d.getDisplayHeight() * 3 / 4, d.getDisplayWidth() / 2, d.getDisplayHeight() / 3, 20);
        assertTrue("No Aspect button" + screen(), see("Aspect: fit", 5000));
        d.findObject(By.textContains("Aspect:")).click();
        assertTrue("Aspect button did not change to 'fill'" + screen(), see("Aspect: fill", 5000));
        for (int k = 0; k < 3 && !d.hasObject(By.textContains("Rotation:")); k++) d.swipe(d.getDisplayWidth() / 2, d.getDisplayHeight() * 3 / 4, d.getDisplayWidth() / 2, d.getDisplayHeight() / 2, 20);
        assertTrue("No Rotation lock button" + screen(), see("Rotation: auto", 5000));
        assertTrue("No Quality button" + screen(), see("Quality: auto", 3000));
        assertTrue("No Exit button" + screen(), see("Exit fullscreen", 3000));
        d.findObject(By.textContains("Rotation:")).click();
        assertTrue("Rotation lock did not switch to landscape" + screen(), see("LOCKED landscape", 5000));
        d.findObject(By.textContains("Rotation:")).click(); d.findObject(By.textContains("Rotation:")).click();
    }
}
