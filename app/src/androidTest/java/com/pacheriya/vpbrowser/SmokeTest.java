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
}
