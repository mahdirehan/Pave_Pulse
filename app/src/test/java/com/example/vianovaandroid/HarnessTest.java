package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Application;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Proves the Robolectric harness can start the application and inflate a project layout.
 * If this fails, no other test in the suite can be trusted.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HarnessTest {

    @Test
    public void applicationContextIsPaveagent() {
        Application app = ApplicationProvider.getApplicationContext();
        assertEquals("com.example.vianovaandroid", app.getPackageName());
    }

    /**
     * Material components (AppBarLayout, MaterialToolbar) refuse to inflate against a context
     * whose theme is not a Theme.AppCompat descendant, and the bare Application context has no
     * theme at all. Every layout in this app is Material, so tests that inflate one must supply
     * the app theme explicitly.
     */
    @Test
    public void projectLayoutsInflate() {
        Application app = ApplicationProvider.getApplicationContext();
        Context themed = new ContextThemeWrapper(app, R.style.Theme_VIANOVAANDROID);
        View view = View.inflate(themed, R.layout.fragment_home, null);
        assertNotNull(view.findViewById(R.id.buttonStartSurvey));
    }
}
