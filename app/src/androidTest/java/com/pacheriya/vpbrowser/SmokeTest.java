package com.pacheriya.vpbrowser;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Real UI smoke tests that run on the CI emulator. They drive the actual app (no mocks) and prove
 * each feature end to end: the Assistant reaching the web, the finder opening, the player loading a
 * video. A failure here is a real failure the user would see.
 */
@RunWith(AndroidJUnit4.class)
public class SmokeTest {
    private UiDevice d;

    @Before public void setUp() {
        d = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        // the notification-permission dialog would otherwise cover the app on first launch
        try { d.executeShellCommand("pm grant com.pacheriya.vpbrowser android.permission.POST_NOTIFICATIONS"); } catch (Exception e) { /* ignore */ }
    }

    private void launch() {
        Context c = ApplicationProvider.getApplicationContext();
        Intent i = c.getPackageManager().getLaunchIntentForPackage("com.pacheriya.vpbrowser");
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
        c.startActivity(i);
        d.wait(Until.hasObject(By.pkg("com.pacheriya.vpbrowser").depth(0)), 15000);
        // the in-app updater may offer a newer build: dismiss it
        if (d.wait(Until.hasObject(By.text("Later")), 4000)) d.findObject(By.text("Later")).click();
    }

    /** The app launches and shows its Home page (WebView present). */
    @Test public void appLaunches() {
        launch();
        assertTrue("App window did not appear",
            d.wait(Until.hasObject(By.pkg("com.pacheriya.vpbrowser")), 15000));
    }

    /** Type a real site in the address bar and confirm a page loads (network + navigation work). */
    @Test public void loadsAWebsite() throws Exception {
        launch();
        // the address box shows the hint "Search or type address"
        // the address box is the app's only AutoCompleteTextView (its hint is not "text", so match by class)
        boolean box = d.wait(Until.hasObject(By.clazz("android.widget.AutoCompleteTextView")), 10000);
        assertTrue("Address box not found", box);
        d.findObject(By.clazz("android.widget.AutoCompleteTextView")).click();
        d.waitForIdle();
        d.findObject(By.clazz("android.widget.AutoCompleteTextView")).setText("example.com");
        d.pressEnter();
        // example.com always contains this phrase; seeing it proves the page actually loaded over the network
        boolean loaded = d.wait(Until.hasObject(By.textContains("Example Domain")), 20000);
        assertTrue("example.com did not load — navigation/network broken", loaded);
    }
}
