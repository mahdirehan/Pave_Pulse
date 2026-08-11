# Phase 1: Navigation Skeleton — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Paveagent's bottom navigation real — a persistent three-tab bar owned by `MainActivity` — by porting `SurveyHistoryActivity` and `SettingsActivity` into Fragments, reconnecting the two unreachable screens, and deleting the dead template scaffolding.

**Architecture:** `MainActivity` gains a `CoordinatorLayout` host with a `FragmentContainerView` and a persistent `BottomNavigationView`. Three fragments are created once and swapped with `show`/`hide`, so tab state and scroll position survive switching. `SurveyHistoryActivity` becomes `HistoryFragment` largely verbatim. `SettingsActivity` is split into an index plus six sub-screen fragments along the boundaries its existing `setup*()` methods already mark. `ActiveSurveyFragment` is untouched and stays full-screen with the bar hidden.

**Tech Stack:** Java 17, Android compileSdk 34 / minSdk 24, AndroidX Fragments 1.6.2, Material Components 1.10.0, Room 2.6.1, Robolectric 4.12.2 (new), JUnit 4.13.2.

## Global Constraints

- **Language:** Java only. No Kotlin. Match the existing `com.example.vianovaandroid` package layout.
- **Java level:** 17 (`sourceCompatibility`/`targetCompatibility` in `app/build.gradle:45-46`).
- **minSdk 24** — no API above 24 without a `Build.VERSION.SDK_INT` guard.
- **No survey behaviour changes.** `SurveyManager`, `SurveyForegroundService`, `ActiveSurveyFragment`, and the eIRI pipeline are out of scope, with one sanctioned exception: Task 1b changes `import` lines and `SettingsActivity.KEY_*` → `SettingsKeys.KEY_*` references in them. No logic in those files may change. If a task appears to require anything more, stop and flag it.
- **`SharedPreferences` keys must not change.** Existing user settings must survive the upgrade. Every key string moved during the Settings split is copied verbatim.
- **No `@color/purple_500` in any new or modified layout.** Use `@color/primary` as the interim token; Phase 3 re-points it. This is the phase that retires all 55 references.
- **Copy rule:** an action keeps its name through the flow. A control labelled `Upload` produces the state `Sent`. Sentence case for messages, no terminal period on button labels.
- **Tab labels:** `Survey`, `History`, `Settings`. Not "Home", not "Uploads".
- **Build command:** `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug` — Java is not on this machine's PATH.
- **Test command:** `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test`
- **Commit granularity:** one commit per task, on branch `feat/phase-1-navigation-skeleton`.

## Reference

Spec: `docs/superpowers/specs/2026-08-09-paveagent-ux-flow-design.md` — Phase 1 section.

## File Structure

**Created**

| File | Responsibility |
|---|---|
| `ui/history/HistoryFragment.java` | Survey list, swipe-delete, upload, all export paths. Ported from `SurveyHistoryActivity`. |
| `ui/settings/SettingsFragment.java` | Settings index — a list of six rows that navigate to sub-screens. |
| `ui/settings/CaptureSettingsFragment.java` | Image capture, PCI, capture interval, video. |
| `ui/settings/RoughnessSettingsFragment.java` | eIRI interval, speed range, sensitivity, calibration factors, vehicle type. |
| `ui/settings/DetectionSettingsFragment.java` | Sign detection toggles. |
| `ui/settings/AutoPauseSettingsFragment.java` | Auto-pause thresholds. |
| `ui/settings/StorageSettingsFragment.java` | Usage, storage tips, clear data. |
| `res/layout/fragment_history.xml` | History list layout. |
| `res/layout/fragment_settings_index.xml` | Settings index layout. |
| `res/layout/fragment_settings_capture.xml` | Extracted from `activity_settings.xml`. |
| `res/layout/fragment_settings_roughness.xml` | Extracted from `activity_settings.xml`. |
| `res/layout/fragment_settings_detection.xml` | Extracted from `activity_settings.xml`. |
| `res/layout/fragment_settings_autopause.xml` | Extracted from `activity_settings.xml`. |
| `res/layout/fragment_settings_storage.xml` | New — usage readout, tips, clear data. |
| `test/.../MainActivityNavigationTest.java` | Tab selection and fragment hosting. |
| `test/.../SettingsNavigationTest.java` | Index → sub-screen navigation and back. |

**Modified**

| File | Change |
|---|---|
| `app/build.gradle` | Robolectric + test deps, `unitTests.includeAndroidResources`. |
| `MainActivity.java` | Bottom nav host, three-fragment swap, remove `PopupMenu` routing. |
| `res/layout/activity_main.xml` | `CoordinatorLayout` + `FragmentContainerView` + `BottomNavigationView`; drop `globalCameraPreview`. |
| `res/layout/fragment_home.xml` | Remove `BottomNavigationView` and the toolbar hamburger. |
| `ui/home/HomeFragment.java` | Drop nav listener and overflow menu; rename to `SurveyFragment`. |
| `res/menu/bottom_navigation.xml` | Item ids/labels → `nav_survey`, `nav_history`, `nav_settings`. |
| `AndroidManifest.xml` | Remove `SurveyHistoryActivity` and `SettingsActivity`; re-parent `CalibrationActivity` and `SurveyDetailActivity` to `MainActivity`. |
| `res/layout/activity_calibration.xml`, `res/layout/survey_list_item.xml` | `purple_500` → `primary`. |

**Deleted** — see Task 10.

---

### Task 1: Robolectric test harness

Nothing in this repo has ever been tested. This task exists to prove the harness runs before any behaviour depends on it.

**Files:**
- Modify: `app/build.gradle:33`, `app/build.gradle:116-119`
- Create: `app/src/test/java/com/example/vianovaandroid/HarnessTest.java`
- Delete: `app/src/test/java/com/example/vianovaandroid/ExampleUnitTest.java`

**Interfaces:**
- Consumes: nothing.
- Produces: a working `./gradlew test` target. All later tasks depend on `@RunWith(RobolectricTestRunner.class)` and `@Config(sdk = 34)` being available.

- [ ] **Step 1: Add the test dependencies**

In `app/build.gradle`, replace the `// Testing` block at lines 116-119 with:

```groovy
    // Testing
    testImplementation 'junit:junit:4.13.2'
    testImplementation 'org.robolectric:robolectric:4.12.2'
    testImplementation 'androidx.test:core:1.5.0'
    testImplementation 'androidx.test.ext:junit:1.1.5'
    androidTestImplementation 'androidx.test.ext:junit:1.1.5'
    androidTestImplementation 'androidx.test.espresso:espresso-core:3.5.1'
```

- [ ] **Step 2: Enable Android resources in unit tests**

Robolectric cannot inflate layouts without this. Add inside the `android { }` block in `app/build.gradle`, immediately after the `androidResources { }` block that ends at line 63:

```groovy
    testOptions {
        unitTests {
            includeAndroidResources = true
        }
    }
```

- [ ] **Step 3: Write the failing test**

Create `app/src/test/java/com/example/vianovaandroid/HarnessTest.java`:

```java
package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Application;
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

    @Test
    public void projectLayoutsInflate() {
        Application app = ApplicationProvider.getApplicationContext();
        View view = View.inflate(app, R.layout.fragment_home, null);
        assertNotNull(view.findViewById(R.id.buttonStartSurvey));
    }
}
```

- [ ] **Step 4: Run and watch it fail**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test
```

Expected before Steps 1-2 are applied: compilation failure, `package org.robolectric does not exist`. If you applied the build changes first, this step confirms the harness instead — that is acceptable, note it and continue.

**If `projectLayoutsInflate` fails inside `ViaNovaApp`:** the application class starts a recovery executor at `ViaNovaApp:38`. Add `application = android.app.Application.class` to the `@Config` annotation to bypass it, and record that deviation in the commit message — it means later tests exercise a stand-in application class.

- [ ] **Step 5: Delete the template test**

```bash
git rm app/src/test/java/com/example/vianovaandroid/ExampleUnitTest.java
```

`assertEquals(4, 2 + 2)` tests the JVM, not this app. `ExampleInstrumentedTest.java` stays — it is the only androidTest source and removing it breaks that source set's configuration.

- [ ] **Step 6: Run and watch it pass**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test
```

Expected: `BUILD SUCCESSFUL`, 2 tests passed. The first run downloads Robolectric's SDK 34 jar and may take several minutes.

- [ ] **Step 7: Commit**

```bash
git add app/build.gradle app/src/test/java/com/example/vianovaandroid/HarnessTest.java
git commit -m "test: add Robolectric harness

First real tests in the project. Robolectric 4.12.2 runs fragment and
navigation assertions on the JVM, no emulator required.

Removes the Android Studio template unit test."
```

---

### Task 1b: Extract settings keys

**`SettingsActivity` is the app's constants registry, not just a screen.** Task 10 deletes it, which would break four files that read its `public static final` fields:

| Consumer | Reads |
|---|---|
| `survey/SurveyManager.java` | `KEY_AUTO_PAUSE_*`, `KEY_PCI_*`, `DEFAULT_AUTO_PAUSE_*`, `DEFAULT_PCI_*` |
| `ui/survey/ActiveSurveyFragment.java` | `KEY_ENABLE_*`, `KEY_PCI_*`, `KEY_VIDEO_QUALITY`, `KEY_MIN_CONFIDENCE`, `KEY_SHOW_CONFIDENCE`, `DEFAULT_VIDEO_QUALITY`, `DEFAULT_PCI_CAPTURE_INTERVAL` |
| `survey/SurveyStorageTips.java` | `KEY_CAPTURE_INTERVAL`, `KEY_ENABLE_IMAGE_CAPTURE`, `KEY_ENABLE_VIDEO`, `KEY_ENABLE_DETECTION` |
| `worker/VideoOverlayWorker.java` | `KEY_SHOW_CONFIDENCE` |

Two of those are out-of-scope files. This task moves the constants somewhere neutral so the deletion is safe and the out-of-scope files need import-only edits.

Do this before anything touches Settings.

**Files:**
- Create: `app/src/main/java/com/example/vianovaandroid/settings/SettingsKeys.java`
- Modify: `SettingsActivity.java:27-82`, `survey/SurveyManager.java`, `ui/survey/ActiveSurveyFragment.java`, `survey/SurveyStorageTips.java`, `worker/VideoOverlayWorker.java`
- Create: `app/src/test/java/com/example/vianovaandroid/SettingsKeysTest.java`

**Interfaces:**
- Produces: `SettingsKeys` — a `final` class of `public static final` constants. Every later task reads keys from here, never from `SettingsActivity`.

- [ ] **Step 1: Write the failing test**

The value of every key string is load-bearing: a changed key silently resets a surveyor's calibration and the resulting data still looks plausible. This test pins the exact strings.

```java
package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;

import com.example.vianovaandroid.settings.SettingsKeys;

import org.junit.Test;

/**
 * Pins every preference key to its on-disk value. These strings are a data
 * migration contract — changing one resets that setting for every existing user,
 * with no error and no visible symptom.
 */
public class SettingsKeysTest {

    @Test
    public void preferenceFileNamesAreUnchanged() {
        assertEquals("survey_settings", SettingsKeys.PREFS_SURVEY_SETTINGS);
        assertEquals("sensor_calibration", SettingsKeys.PREFS_SENSOR_CALIBRATION);
    }

    @Test
    public void captureKeysAreUnchanged() {
        assertEquals("capture_interval_meters", SettingsKeys.KEY_CAPTURE_INTERVAL);
        assertEquals("enable_image_capture", SettingsKeys.KEY_ENABLE_IMAGE_CAPTURE);
        assertEquals("keep_screen_on", SettingsKeys.KEY_KEEP_SCREEN_ON);
    }

    @Test
    public void pciKeysAreUnchanged() {
        assertEquals("pci_mode_enabled", SettingsKeys.KEY_PCI_MODE);
        assertEquals("pci_capture_interval_meters", SettingsKeys.KEY_PCI_CAPTURE_INTERVAL);
        assertEquals("pci_mount_height_m", SettingsKeys.KEY_PCI_MOUNT_HEIGHT_M);
        assertEquals("pci_max_resolution", SettingsKeys.KEY_PCI_MAX_RESOLUTION);
    }

    @Test
    public void roughnessKeysAreUnchanged() {
        assertEquals("iri_interval_meters", SettingsKeys.KEY_IRI_INTERVAL_METERS);
        assertEquals("vehicle_type", SettingsKeys.KEY_VEHICLE_TYPE);
        assertEquals("speed_min_kmh", SettingsKeys.KEY_SPEED_MIN);
        assertEquals("speed_max_kmh", SettingsKeys.KEY_SPEED_MAX);
        assertEquals("iri_alpha", SettingsKeys.KEY_IRI_ALPHA);
        assertEquals("iri_beta", SettingsKeys.KEY_IRI_BETA);
        assertEquals("noise_threshold", SettingsKeys.KEY_NOISE_THRESHOLD);
        assertEquals("iri_calibration_factor", SettingsKeys.KEY_IRI_CALIBRATION_FACTOR);
        assertEquals("iri_baseline_offset", SettingsKeys.KEY_IRI_BASELINE_OFFSET);
        assertEquals("gravity_filter_alpha", SettingsKeys.KEY_GRAVITY_FILTER_ALPHA);
    }

    @Test
    public void videoAndDetectionKeysAreUnchanged() {
        assertEquals("enable_video_recording", SettingsKeys.KEY_ENABLE_VIDEO);
        assertEquals("enable_video_audio", SettingsKeys.KEY_ENABLE_VIDEO_AUDIO);
        assertEquals("video_quality", SettingsKeys.KEY_VIDEO_QUALITY);
        assertEquals("enable_detection", SettingsKeys.KEY_ENABLE_DETECTION);
        assertEquals("show_detection_confidence", SettingsKeys.KEY_SHOW_CONFIDENCE);
        assertEquals("min_detection_confidence", SettingsKeys.KEY_MIN_CONFIDENCE);
    }

    @Test
    public void autoPauseKeysAreUnchanged() {
        assertEquals("auto_pause_enabled", SettingsKeys.KEY_AUTO_PAUSE_ENABLED);
        assertEquals("auto_pause_dwell_seconds", SettingsKeys.KEY_AUTO_PAUSE_DWELL_SECONDS);
        assertEquals("auto_pause_resume_speed_kmh", SettingsKeys.KEY_AUTO_PAUSE_RESUME_SPEED_KMH);
    }
}
```

This is a plain JUnit test — no Robolectric needed, so it runs instantly.

- [ ] **Step 2: Run and watch it fail**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test --tests '*SettingsKeysTest'
```

Expected: compilation failure — `package com.example.vianovaandroid.settings does not exist`.

- [ ] **Step 3: Create SettingsKeys**

Create `app/src/main/java/com/example/vianovaandroid/settings/SettingsKeys.java`. **Move** — do not retype — lines 27-82 of `SettingsActivity.java`, which hold every `PREFS_*`, `KEY_*`, and `DEFAULT_*` constant. Copy the block, then:

- Make each constant `public static final` (several are currently `private`; `KEY_VEHICLE_TYPE`, `KEY_SPEED_MIN`, `KEY_SPEED_MAX`, `KEY_IRI_ALPHA`, `KEY_IRI_BETA`, `KEY_KEEP_SCREEN_ON`, `KEY_NOISE_THRESHOLD`, `KEY_IRI_CALIBRATION_FACTOR`, `KEY_IRI_BASELINE_OFFSET`, `KEY_GRAVITY_FILTER_ALPHA`, and `PREFS_SURVEY_SETTINGS` among them).
- Add `PREFS_SENSOR_CALIBRATION = "sensor_calibration"` — currently an inline literal at `SettingsActivity:165`.
- Give the class a private constructor so it cannot be instantiated.

```java
package com.example.vianovaandroid.settings;

/**
 * Every SharedPreferences file name and key used by the app.
 *
 * These strings are a data migration contract. Changing one does not fail a
 * build or a test — it silently resets that setting for every existing user,
 * and for the eIRI calibration values the resulting survey data still looks
 * plausible. Pinned by SettingsKeysTest.
 */
public final class SettingsKeys {

    private SettingsKeys() {}

    public static final String PREFS_SURVEY_SETTINGS = "survey_settings";
    public static final String PREFS_SENSOR_CALIBRATION = "sensor_calibration";

    // ... every constant moved verbatim from SettingsActivity.java:27-82
}
```

- [ ] **Step 4: Re-point the consumers**

In each of the five consumers, replace `SettingsActivity.` with `SettingsKeys.` for constant references only, and add `import com.example.vianovaandroid.settings.SettingsKeys;`.

```bash
cd app/src/main/java/com/example/vianovaandroid
grep -rn "SettingsActivity\.\(KEY_\|DEFAULT_\|PREFS_\)" . | grep -v "^./SettingsActivity.java"
```

Work through that list. **Leave `SettingsActivity.class` intent references alone** — those are Activity references, not constants, and they disappear on their own in Task 3 (`HomeFragment`), Task 5 (`SurveyStorageTips`), and Task 10 (`MainActivity`).

In `SettingsActivity.java` itself, delete the moved block and add the same import, so the screen keeps compiling until Task 10 removes it.

- [ ] **Step 5: Run and watch it pass**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test --tests '*SettingsKeysTest'
```

Expected: 6 tests pass.

- [ ] **Step 6: Verify nothing still reads constants off the Activity**

```bash
cd app/src/main/java/com/example/vianovaandroid
grep -rn "SettingsActivity\.\(KEY_\|DEFAULT_\|PREFS_\)" . | grep -v "^./SettingsActivity.java"
```

Expected: no output.

- [ ] **Step 7: Build and commit**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
git add -A
git commit -m "refactor: extract settings keys to SettingsKeys

SettingsActivity was the de-facto constants registry — SurveyManager,
ActiveSurveyFragment, SurveyStorageTips and VideoOverlayWorker all read its
public static final key fields. Deleting the Activity later in this phase
would have broken all four.

Constants move verbatim to settings.SettingsKeys. SettingsKeysTest pins every
string: a changed preference key silently resets that setting for existing
users, and for eIRI calibration the resulting data still looks plausible.

Consumers get import-only changes. No logic moves."
```

---

### Task 2: Bottom navigation menu

**Files:**
- Modify: `app/src/main/res/menu/bottom_navigation.xml`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Produces: `R.id.nav_survey`, `R.id.nav_history`, `R.id.nav_settings`. Tasks 3-5 switch on these ids. The old `R.id.nav_home` and `R.id.nav_uploads` cease to exist.

- [ ] **Step 1: Add the label strings**

Append to `app/src/main/res/values/strings.xml`, inside `<resources>`:

```xml
    <string name="tab_survey">Survey</string>
    <string name="tab_history">History</string>
    <string name="tab_settings">Settings</string>
```

- [ ] **Step 2: Rewrite the menu**

Replace the entire contents of `app/src/main/res/menu/bottom_navigation.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<menu xmlns:android="http://schemas.android.com/apk/res/android">
    <item
        android:id="@+id/nav_survey"
        android:icon="@drawable/ic_play_arrow"
        android:title="@string/tab_survey" />
    <item
        android:id="@+id/nav_history"
        android:icon="@drawable/ic_history"
        android:title="@string/tab_history" />
    <item
        android:id="@+id/nav_settings"
        android:icon="@drawable/ic_settings"
        android:title="@string/tab_settings" />
</menu>
```

`ic_history` and `ic_play_arrow` already exist in `res/drawable`. `ic_home` and `ic_cloud_upload` become unused but are not deleted here — Task 10 handles removals after every reference is gone.

- [ ] **Step 3: Build**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
```

Expected: FAIL. `HomeFragment.java:119` and `MainActivity.java:265-271` reference `R.id.nav_home` and `R.id.nav_uploads`, which no longer resolve. This is the expected red state — Task 3 fixes it.

Do not commit a non-building tree. Proceed directly to Task 3 and commit them together.

---

### Task 3: Host skeleton — persistent bottom nav

The core of the phase. `MainActivity` takes ownership of the bar and hosts three fragments.

**Files:**
- Modify: `app/src/main/res/layout/activity_main.xml`
- Modify: `app/src/main/res/layout/fragment_home.xml`
- Modify: `app/src/main/java/com/example/vianovaandroid/MainActivity.java`
- Rename: `ui/home/HomeFragment.java` → `ui/survey/SurveyFragment.java`
- Create: `ui/history/HistoryFragment.java` (stub), `ui/settings/SettingsFragment.java` (stub)
- Create: `app/src/test/java/com/example/vianovaandroid/MainActivityNavigationTest.java`

**Interfaces:**
- Consumes: `R.id.nav_survey`/`nav_history`/`nav_settings` from Task 2.
- Produces:
  - `MainActivity.showActiveSurvey(String surveyName)` — hides the bar, back-stacks `ActiveSurveyFragment`.
  - `SurveyFragment.SurveyNavigationListener { void onStartSurveyClicked(String surveyName); }` — the `onViewSurveysClicked` and `onNavigationItemSelected` methods are removed.
  - `HistoryFragment.newInstance()`, `SettingsFragment.newInstance()` — no-arg factories.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/example/vianovaandroid/MainActivityNavigationTest.java`:

```java
package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.history.HistoryFragment;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.example.vianovaandroid.ui.survey.SurveyFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityNavigationTest {

    @Before
    public void grantRequiredPermissions() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
    }

    private MainActivity launch() {
        return Robolectric.buildActivity(MainActivity.class).setup().get();
    }

    private Fragment visibleFragment(MainActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) {
            if (f.isVisible()) return f;
        }
        return null;
    }

    @Test
    public void opensOnSurveyTab() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        assertEquals(R.id.nav_survey, nav.getSelectedItemId());
        assertTrue(visibleFragment(activity) instanceof SurveyFragment);
    }

    @Test
    public void historyTabShowsHistoryFragmentAndKeepsTheBar() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        nav.setSelectedItemId(R.id.nav_history);

        assertTrue(visibleFragment(activity) instanceof HistoryFragment);
        assertEquals(R.id.nav_history, nav.getSelectedItemId());
        assertEquals("bar must stay visible on every tab",
                View.VISIBLE, nav.getVisibility());
    }

    @Test
    public void settingsTabShowsSettingsFragment() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        nav.setSelectedItemId(R.id.nav_settings);

        assertTrue(visibleFragment(activity) instanceof SettingsFragment);
        assertEquals(R.id.nav_settings, nav.getSelectedItemId());
    }

    @Test
    public void fragmentsAreReusedNotRecreatedAcrossTabSwitches() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        nav.setSelectedItemId(R.id.nav_history);
        Fragment first = visibleFragment(activity);

        nav.setSelectedItemId(R.id.nav_survey);
        nav.setSelectedItemId(R.id.nav_history);
        Fragment second = visibleFragment(activity);

        assertTrue("show/hide must preserve the instance, not replace it", first == second);
    }

    @Test
    public void barIsHiddenDuringActiveSurvey() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        activity.showActiveSurvey("Ring Rd North");

        assertEquals(View.GONE, nav.getVisibility());
    }
}
```

- [ ] **Step 2: Run and watch it fail**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test --tests '*MainActivityNavigationTest'
```

Expected: compilation failure — `package com.example.vianovaandroid.ui.history does not exist`.

- [ ] **Step 3: Rewrite the host layout**

Replace the entire contents of `app/src/main/res/layout/activity_main.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<androidx.coordinatorlayout.widget.CoordinatorLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/background">

    <androidx.fragment.app.FragmentContainerView
        android:id="@+id/fragmentContainer"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:layout_marginBottom="64dp" />

    <com.google.android.material.bottomnavigation.BottomNavigationView
        android:id="@+id/bottomNavigation"
        android:layout_width="match_parent"
        android:layout_height="64dp"
        android:layout_gravity="bottom"
        android:background="@color/surface"
        app:elevation="8dp"
        app:itemIconTint="@color/bottom_nav_color"
        app:itemTextColor="@color/bottom_nav_color"
        app:labelVisibilityMode="labeled"
        app:menu="@menu/bottom_navigation" />

</androidx.coordinatorlayout.widget.CoordinatorLayout>
```

`globalCameraPreview` is gone — it was only ever set `GONE` at `MainActivity:237`, and `ActiveSurveyFragment` owns its own `PreviewView`.

- [ ] **Step 4: Strip the bar and hamburger from the survey layout**

In `app/src/main/res/layout/fragment_home.xml`:

1. Delete the entire `<com.google.android.material.bottomnavigation.BottomNavigationView …/>` block at the end of the file — the bar now lives in the Activity.
2. On the `MaterialToolbar`, delete these two attributes so the hamburger disappears:
   - `app:navigationIcon="@drawable/ic_menu"`
   - `app:navigationIconTint="@color/white"`
3. On the inner `LinearLayout`, change `android:paddingBottom="80dp"` to `android:paddingBottom="16dp"` — the container already reserves 64dp for the bar.

- [ ] **Step 5: Move and rename HomeFragment**

```bash
mkdir -p app/src/main/java/com/example/vianovaandroid/ui/survey
git mv app/src/main/java/com/example/vianovaandroid/ui/home/HomeFragment.java \
       app/src/main/java/com/example/vianovaandroid/ui/survey/SurveyFragment.java
rmdir app/src/main/java/com/example/vianovaandroid/ui/home
```

In the moved file apply exactly these edits:

- `package com.example.vianovaandroid.ui.home;` → `package com.example.vianovaandroid.ui.survey;`
- Every `HomeFragment` identifier → `SurveyFragment` (class declaration, constructor, `newInstance()` return type).
- Rename the interface `HomeNavigationListener` → `SurveyNavigationListener` and reduce it to a single method:

```java
    public interface SurveyNavigationListener {
        void onStartSurveyClicked(String surveyName);
    }

    private SurveyNavigationListener navigationListener;

    public void setNavigationListener(SurveyNavigationListener listener) {
        this.navigationListener = listener;
    }
```

- Delete the fields `bottomNavigation` and `toolbar`, their two `findViewById` lines in `initializeViews`, and the `import` for `BottomNavigationView` and `MaterialToolbar`.
- In `setupClickListeners()`, delete the `toolbar.setNavigationOnClickListener(...)` line and the whole `bottomNavigation.setOnItemSelectedListener(...)` block.
- Delete the methods `showHomeMenu(View)` and `showStorageTipsHelp()` — storage tips move to `StorageSettingsFragment` in Task 8. Delete the now-unused `PopupMenu`, `Intent`, `SettingsActivity`, and `SurveyStorageTips` imports.
- Point `buttonViewSurveys` at the History tab instead of the removed listener method. Replace its click listener with:

```java
        buttonViewSurveys.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).selectTab(R.id.nav_history);
            }
        });
```

- Do the same for `cardTotalSurveys.setOnClickListener`.
- Add `import com.example.vianovaandroid.MainActivity;`.

- [ ] **Step 6: Create the two stub fragments**

Create `app/src/main/java/com/example/vianovaandroid/ui/history/HistoryFragment.java`:

```java
package com.example.vianovaandroid.ui.history;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;

/** Survey list. Populated in Task 4 by the port from SurveyHistoryActivity. */
public class HistoryFragment extends Fragment {

    public static HistoryFragment newInstance() {
        return new HistoryFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_history, container, false);
    }
}
```

Create `app/src/main/java/com/example/vianovaandroid/ui/settings/SettingsFragment.java` with the identical shape, package `…ui.settings`, class `SettingsFragment`, inflating `R.layout.fragment_settings_index`.

Create `app/src/main/res/layout/fragment_history.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/background"
    android:orientation="vertical">

    <com.google.android.material.appbar.MaterialToolbar
        android:id="@+id/toolbar"
        android:layout_width="match_parent"
        android:layout_height="?attr/actionBarSize"
        android:background="@color/primary"
        app:title="@string/tab_history"
        app:titleTextColor="@color/white" />

    <FrameLayout
        android:layout_width="match_parent"
        android:layout_height="match_parent">

        <androidx.recyclerview.widget.RecyclerView
            android:id="@+id/surveyRecyclerView"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:clipToPadding="false"
            android:padding="8dp" />

        <TextView
            android:id="@+id/noSurveysText"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_gravity="center"
            android:text="@string/history_empty"
            android:textSize="18sp"
            android:visibility="gone" />

    </FrameLayout>
</LinearLayout>
```

Add to `strings.xml`: `<string name="history_empty">No surveys yet. Your recorded drives will appear here.</string>`

An empty screen is an invitation to act, not a dead end — this replaces the bare "No surveys found" at `activity_survey_history.xml:31`.

Create `app/src/main/res/layout/fragment_settings_index.xml` with the same `MaterialToolbar` (title `@string/tab_settings`) above an empty vertical `LinearLayout` with `android:id="@+id/settingsIndexList"`. Task 6 fills it.

- [ ] **Step 7: Rewrite MainActivity's navigation**

In `MainActivity.java`:

- Update imports: drop `androidx.camera.view.PreviewView` and `com.example.vianovaandroid.ui.home.HomeFragment`; add `com.google.android.material.bottomnavigation.BottomNavigationView`, `com.example.vianovaandroid.ui.survey.SurveyFragment`, `com.example.vianovaandroid.ui.history.HistoryFragment`, `com.example.vianovaandroid.ui.settings.SettingsFragment`.
- Change the class declaration's implemented interface from `HomeFragment.HomeNavigationListener` to `SurveyFragment.SurveyNavigationListener`.
- Delete the `globalCameraPreview` field and its `findViewById` at line 105.
- Replace the fields `currentFragment` / `currentFragmentTag` and the methods `showFragment`, `showHomeFragment`, `showActiveSurveyFragment`, `onViewSurveysClicked`, and `onNavigationItemSelected` with:

```java
    private static final String TAG_SURVEY = "survey";
    private static final String TAG_HISTORY = "history";
    private static final String TAG_SETTINGS = "settings";
    private static final String TAG_ACTIVE = "active_survey";

    private BottomNavigationView bottomNavigation;
    private Fragment surveyFragment;
    private Fragment historyFragment;
    private Fragment settingsFragment;
    private Fragment activeTabFragment;

    /** Builds the three tab fragments once and shows Survey. Idempotent. */
    private void setUpTabs() {
        FragmentManager fm = getSupportFragmentManager();
        if (fm.findFragmentByTag(TAG_SURVEY) != null) {
            return;
        }

        SurveyFragment survey = SurveyFragment.newInstance();
        survey.setNavigationListener(this);
        surveyFragment = survey;
        historyFragment = HistoryFragment.newInstance();
        settingsFragment = SettingsFragment.newInstance();

        fm.beginTransaction()
                .add(R.id.fragmentContainer, settingsFragment, TAG_SETTINGS).hide(settingsFragment)
                .add(R.id.fragmentContainer, historyFragment, TAG_HISTORY).hide(historyFragment)
                .add(R.id.fragmentContainer, surveyFragment, TAG_SURVEY)
                .commitNow();

        activeTabFragment = surveyFragment;
        bottomNavigation.setSelectedItemId(R.id.nav_survey);
    }

    /** Switches tabs with show/hide so scroll position and state survive. */
    private void showTab(Fragment target) {
        if (target == null || target == activeTabFragment) {
            return;
        }
        getSupportFragmentManager().beginTransaction()
                .hide(activeTabFragment)
                .show(target)
                .commitNow();
        activeTabFragment = target;
    }

    /** Programmatic tab selection. Used by SurveyFragment's "View surveys" button. */
    public void selectTab(int menuItemId) {
        bottomNavigation.setSelectedItemId(menuItemId);
    }

    /** Full-screen survey. The bar is hidden — there is nowhere else to go mid-drive. */
    public void showActiveSurvey(String surveyName) {
        ActiveSurveyFragment fragment = ActiveSurveyFragment.newInstance(surveyName, "IRI");
        fragment.setListener(this);
        bottomNavigation.setVisibility(View.GONE);
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out,
                        android.R.anim.fade_in, android.R.anim.fade_out)
                .add(R.id.fragmentContainer, fragment, TAG_ACTIVE)
                .addToBackStack(TAG_ACTIVE)
                .commit();
    }

    /** Tears down the active survey and restores the bar. */
    private void dismissActiveSurvey() {
        getSupportFragmentManager().popBackStackImmediate();
        bottomNavigation.setVisibility(View.VISIBLE);
    }

    private Fragment activeSurveyFragment() {
        return getSupportFragmentManager().findFragmentByTag(TAG_ACTIVE);
    }
```

- In `onCreate`, after `setContentView`, wire the bar and build the tabs:

```java
        bottomNavigation = findViewById(R.id.bottomNavigation);
        bottomNavigation.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_survey) {
                showTab(surveyFragment);
            } else if (id == R.id.nav_history) {
                showTab(historyFragment);
            } else if (id == R.id.nav_settings) {
                showTab(settingsFragment);
            }
            return true;
        });

        databaseExecutor = Executors.newSingleThreadExecutor();

        if (hasPermissions()) {
            setUpTabs();
        } else {
            requestPermissions();
        }
```

- In `onRequestPermissionsResult`, replace the `showHomeFragment()` call with `setUpTabs()`.
- Implement the reduced listener interface:

```java
    @Override
    public void onStartSurveyClicked(String surveyName) {
        Log.d(TAG, "Starting survey: " + surveyName);
        showActiveSurvey(surveyName);
    }
```

- Replace `onSurveyCancelled()` and both branches of `showSurveyCompletionDialog` that call `popBackStack(); showHomeFragment();` with a single `dismissActiveSurvey();`.
- Replace `onBackPressed()` with:

```java
    @Override
    public void onBackPressed() {
        if (activeSurveyFragment() != null) {
            new AlertDialog.Builder(this)
                .setTitle("Stop survey?")
                .setMessage("The drive so far will be saved.")
                .setPositiveButton("Stop survey",
                        (dialog, which) -> SurveyManager.getInstance(this).stopSurvey())
                .setNegativeButton("Keep recording", null)
                .show();
            return;
        }
        if (bottomNavigation.getSelectedItemId() != R.id.nav_survey) {
            bottomNavigation.setSelectedItemId(R.id.nav_survey);
            return;
        }
        super.onBackPressed();
    }
```

Back from History or Settings returns to Survey rather than leaving the app — the behaviour a tab bar implies. Phase 2 replaces this dialog's copy with the distance-bearing version; the wording here already matches the target so Phase 2 only changes the message string.

- Add `import androidx.fragment.app.FragmentManager;`.

- [ ] **Step 8: Run the tests**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test --tests '*MainActivityNavigationTest'
```

Expected: 5 tests pass.

If `fragmentsAreReusedNotRecreatedAcrossTabSwitches` fails, `showTab` is using `replace` instead of `hide`/`show` — that is the specific regression this test exists to catch.

- [ ] **Step 9: Build**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
```

Expected: `BUILD SUCCESSFUL`. `SurveyHistoryActivity` and `SettingsActivity` still exist and still compile — they are removed in Task 10.

- [ ] **Step 10: Commit**

```bash
git add -A
git commit -m "feat: persistent bottom navigation in MainActivity

The bar lived in fragment_home.xml, so it existed only on Home and its
'Uploads'/'Settings' items launched Activities with no bar. Selection state
could not stay in sync because Home owned a bar it then navigated away from.

MainActivity now owns the bar and hosts three fragments swapped with
show/hide, preserving scroll position. Tabs are Survey/History/Settings.
The bar is hidden during an active survey.

HomeFragment moves to ui.survey.SurveyFragment and loses the bar, the
hamburger PopupMenu, and its navigation listener methods.

Removes globalCameraPreview, which was only ever set GONE."
```

---

### Task 4: Port SurveyHistoryActivity → HistoryFragment

**Files:**
- Modify: `ui/history/HistoryFragment.java`
- Reference: `SurveyHistoryActivity.java` (deleted in Task 10)
- Create: `app/src/test/java/com/example/vianovaandroid/HistoryFragmentTest.java`

**Interfaces:**
- Consumes: `HistoryFragment.newInstance()` and `MainActivity.selectTab(int)` from Task 3; `SettingsKeys` from Task 1b.
- Produces:
  - `HistoryFragment.refreshSurveyList()` — public, called from `onResume()` so the list reflects a survey finished on another tab. No caller outside the fragment in this phase.
  - `SurveyDetailActivity.EXTRA_SURVEY_ID` — the `String` extra key, added here in Step 3 because the row tap needs it. Task 9 consumes it on the receiving side.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/example/vianovaandroid/HistoryFragmentTest.java`:

```java
package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.Manifest;
import android.app.Application;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.history.HistoryFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HistoryFragmentTest {

    @Before
    public void grantRequiredPermissions() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
    }

    private HistoryFragment showHistoryTab() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(R.id.nav_history);
        return (HistoryFragment) activity.getSupportFragmentManager()
                .findFragmentByTag("history");
    }

    @Test
    public void recyclerViewIsAttachedWithAnAdapter() {
        HistoryFragment fragment = showHistoryTab();
        RecyclerView list = fragment.requireView().findViewById(R.id.surveyRecyclerView);

        assertNotNull("history must own a RecyclerView", list);
        assertNotNull("adapter must be set in onViewCreated", list.getAdapter());
        assertNotNull("layout manager must be set", list.getLayoutManager());
    }

    @Test
    public void emptyStateIsShownWhenThereAreNoSurveys() {
        HistoryFragment fragment = showHistoryTab();
        View empty = fragment.requireView().findViewById(R.id.noSurveysText);
        RecyclerView list = fragment.requireView().findViewById(R.id.surveyRecyclerView);

        assertEquals(0, list.getAdapter().getItemCount());
        assertEquals(View.VISIBLE, empty.getVisibility());
    }

    @Test
    public void emptyStateInvitesActionRatherThanReportingAbsence() {
        HistoryFragment fragment = showHistoryTab();
        TextView empty = fragment.requireView().findViewById(R.id.noSurveysText);

        String text = empty.getText().toString();
        assertEquals("No surveys yet. Your recorded drives will appear here.", text);
    }
}
```

- [ ] **Step 2: Run and watch it fail**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test --tests '*HistoryFragmentTest'
```

Expected: `recyclerViewIsAttachedWithAnAdapter` fails with `adapter must be set in onViewCreated` — the Task 3 stub inflates the layout but wires nothing.

- [ ] **Step 3: Port the body**

Copy the whole body of `SurveyHistoryActivity.java` into `HistoryFragment`, applying these substitutions mechanically. Do not redesign anything — behaviour parity is the goal, and Phase 2 revisits this screen.

| In `SurveyHistoryActivity` | In `HistoryFragment` |
|---|---|
| `protected void onCreate(Bundle)` lines 84-111 | Split: view lookups into `onViewCreated(View, Bundle)`, non-view setup into `onCreate(Bundle)` |
| `setContentView(R.layout.activity_survey_history)` | Delete — Task 3's `onCreateView` inflates `fragment_history` |
| `findViewById(x)` | `view.findViewById(x)` in `onViewCreated`, `requireView().findViewById(x)` elsewhere |
| `this` as a `Context` | `requireContext()` |
| `this` as a `LifecycleOwner` | `getViewLifecycleOwner()` |
| `getSupportActionBar()` / `setSupportActionBar(toolbar)` lines 90-92 | Delete both. `fragment_history.xml` sets the title in XML. |
| `onCreateOptionsMenu` / `onOptionsItemSelected` lines 112-127 | A `MenuProvider` — see Step 4 |
| `finish()` at line 871 | `((MainActivity) requireActivity()).selectTab(R.id.nav_survey);` |
| `startActivity(Intent.createChooser(...))` | unchanged — `Fragment` has `startActivity` |
| `runOnUiThread(r)` | `requireActivity().runOnUiThread(r)` |
| inner `class SurveyAdapter` line 336 | keep as an inner class of `HistoryFragment`, unchanged |

Everything else transfers verbatim: `setupRecyclerView`, the `ItemTouchHelper` swipe-to-delete, `loadSavedSurveys`, `updateEmptyState`, `downloadKml`, `downloadMetadata`, `uploadToCloud`, `updateSurveyUploadState`, `exportSurveyDetections`, `shareDetectionsCsv`, `exportSurveyImages`, `startZipCreation`, `shareZipFile`, `exportSurveyVideo`, `startVideoZipCreation`, `shareFile`, `saveFileToDownloads`, `saveViaMediaStore`, `saveViaLegacyDownloads`, `deleteSurvey`, `clearAllSurveys`, `showClearAllConfirmationDialog`, `refreshSurveyList`.

`FileProvider` needs a `Context`, not an `Activity`, so every export and share path works unchanged once `this` becomes `requireContext()`.

Change `refreshSurveyList()` from private to public — `MainActivity` calls it after a survey completes.

Point the row tap at the detail screen. First add the extra key to `SurveyDetailActivity.java` — without it this does not compile, and Task 9 is too late:

```java
    // in SurveyDetailActivity
    public static final String EXTRA_SURVEY_ID = "survey_id";
```

```java
            itemView.setOnClickListener(v -> {
                Intent intent = new Intent(requireContext(), SurveyDetailActivity.class);
                intent.putExtra(SurveyDetailActivity.EXTRA_SURVEY_ID, survey.getSurveyId());
                startActivity(intent);
            });
```

- [ ] **Step 4: Replace the options menu with a MenuProvider**

`survey_history_menu.xml` has a "clear all" item. Register it in `onViewCreated`:

```java
        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
                inflater.inflate(R.menu.survey_history_menu, menu);
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem item) {
                if (item.getItemId() == R.id.action_clear_all) {
                    showClearAllConfirmationDialog();
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), Lifecycle.State.RESUMED);
```

**Prefer the toolbar-local form over the `MenuProvider` above.** An Activity-scoped provider would leak History's "Clear All" into the Settings tab, because both tabs share one Activity. Each tab owns its own `MaterialToolbar`, so scope the menu there:

```java
        MaterialToolbar toolbar = view.findViewById(R.id.toolbar);
        toolbar.inflateMenu(R.menu.survey_history_menu);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_clear_all) {
                showClearAllConfirmationDialog();
                return true;
            }
            return false;
        });
```

`R.id.action_clear_all` is confirmed against `res/menu/survey_history_menu.xml`. The menu's title is `Clear All`; change it to `Clear all` to match the sentence-case rule in Global Constraints.

- [ ] **Step 5: Run the tests**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test --tests '*HistoryFragmentTest' --tests '*MainActivityNavigationTest'
```

Expected: all 8 tests pass.

- [ ] **Step 6: Build and commit**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
git add -A
git commit -m "feat: port SurveyHistoryActivity to HistoryFragment

Behaviour parity. Export, share, swipe-delete, and upload paths transfer
unchanged — FileProvider needs a Context, not an Activity.

The options menu becomes a toolbar-local menu so each tab owns its own.
Row tap now opens SurveyDetailActivity, which had no entry point.
Empty state invites action instead of reporting absence."
```

---

### Task 5: Settings index

**Files:**
- Modify: `ui/settings/SettingsFragment.java`, `res/layout/fragment_settings_index.xml`
- Create: `app/src/test/java/com/example/vianovaandroid/SettingsNavigationTest.java`

**Interfaces:**
- Produces: `SettingsFragment.openSubScreen(Fragment child, String title)` — pushes a sub-screen onto the child fragment manager's back stack. Tasks 6-8 rely on it.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/example/vianovaandroid/SettingsNavigationTest.java`:

```java
package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.settings.CaptureSettingsFragment;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SettingsNavigationTest {

    @Before
    public void grantRequiredPermissions() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
    }

    private SettingsFragment showSettingsTab() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(R.id.nav_settings);
        return (SettingsFragment) activity.getSupportFragmentManager()
                .findFragmentByTag("settings");
    }

    @Test
    public void indexListsSixSections() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);

        assertEquals(6, list.getChildCount());
    }

    @Test
    public void firstRowIsCapture() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        TextView title = list.getChildAt(0).findViewById(R.id.rowTitle);

        assertEquals("Capture", title.getText().toString());
    }

    @Test
    public void tappingCaptureOpensCaptureSubScreen() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);

        list.getChildAt(0).performClick();

        Fragment child = fragment.getChildFragmentManager()
                .findFragmentById(R.id.settingsSubScreenContainer);
        assertNotNull("sub-screen must be hosted in the child fragment manager", child);
        assertTrue(child instanceof CaptureSettingsFragment);
    }

    @Test
    public void backFromSubScreenReturnsToTheIndex() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        list.getChildAt(0).performClick();

        boolean popped = fragment.getChildFragmentManager().popBackStackImmediate();

        assertTrue("sub-screens must be back-stacked", popped);
        assertEquals(0, fragment.getChildFragmentManager().getBackStackEntryCount());
    }
}
```

- [ ] **Step 2: Run and watch it fail**

Expected: compilation failure — `CaptureSettingsFragment` does not exist. Create it as a bare stub inflating an empty `fragment_settings_capture.xml` so the test compiles and then fails on `indexListsSixSections` returning 0.

- [ ] **Step 3: Build the index layout**

Rewrite `res/layout/fragment_settings_index.xml`: `MaterialToolbar` (title `@string/tab_settings`, background `@color/primary`) above a `FrameLayout` with `android:id="@+id/settingsSubScreenContainer"` containing a `ScrollView` → `LinearLayout android:id="@+id/settingsIndexList"`.

Create `res/layout/item_settings_row.xml` — a horizontal `LinearLayout`, `android:minHeight="56dp"`, `android:background="?attr/selectableItemBackground"`, containing `TextView android:id="@+id/rowTitle"` (16sp, `@color/text_primary`) above `TextView android:id="@+id/rowSummary"` (14sp, `@color/text_secondary`).

The summary line states what the section controls, not how it is implemented.

- [ ] **Step 4: Populate the index**

In `SettingsFragment.onViewCreated`, inflate one `item_settings_row` per section into `settingsIndexList`:

| Title | Summary | Destination |
|---|---|---|
| `Capture` | `Image interval, PCI mode, video quality` | `CaptureSettingsFragment` |
| `Roughness (eIRI)` | `Sampling distance, speed range, calibration` | `RoughnessSettingsFragment` |
| `Sensor calibration` | `Align the accelerometer to your vehicle` | `CalibrationActivity` (Task 9) |
| `Detection` | `Road sign detection` | `DetectionSettingsFragment` |
| `Auto-pause` | `Pause automatically when stopped` | `AutoPauseSettingsFragment` |
| `Storage` | `Space used, export tips, clear data` | `StorageSettingsFragment` |

Add `openSubScreen`:

```java
    public void openSubScreen(@NonNull Fragment child, @NonNull String title) {
        getChildFragmentManager().beginTransaction()
                .replace(R.id.settingsSubScreenContainer, child)
                .addToBackStack(title)
                .commit();
    }
```

Until Task 9, the `Sensor calibration` row's listener is `openSubScreen` on a placeholder; wire the Activity intent in Task 9.

- [ ] **Step 5: Run the tests, build, commit**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew test
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
git add -A
git commit -m "feat: settings index with six sub-screens

Replaces a 1125-line single scroll with an index. Sub-screens are hosted in
the child fragment manager so back returns to the index, not the Survey tab."
```

---

### Tasks 6-8: Settings sub-screens

Three tasks, same shape. Each extracts one region of `activity_settings.xml` into its own layout and moves the matching `setup*()` methods out of `SettingsActivity`.

**The rule for all three:** move the XML block and the Java method verbatim. Change only what must change — `findViewById` → `view.findViewById`, `this` → `requireContext()`, and `@color/purple_500` → `@color/primary`. **Every `SharedPreferences` key string is copied character-for-character.** A renamed key silently resets a user's calibration.

Each task ends with a test asserting the preference round-trips, following this shape:

```java
    @Test
    public void captureIntervalPersistsUnderItsExistingKey() {
        SharedPreferences prefs = ApplicationProvider.<Application>getApplicationContext()
                .getSharedPreferences(SettingsKeys.PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
        prefs.edit().putFloat(SettingsKeys.KEY_CAPTURE_INTERVAL, 35f).apply();

        CaptureSettingsFragment fragment = openCaptureSubScreen();
        Slider slider = fragment.requireView().findViewById(R.id.sliderCaptureInterval);

        assertEquals(35f, slider.getValue(), 0.01f);
    }
```

- [ ] **Task 6: `CaptureSettingsFragment`** — moves `setupImageCaptureSettings` (`SettingsActivity:420`), `setupPciSettings` (`:234`), `setupCaptureIntervalSlider` (`:559`), `setupVideoSettings` (`:446`). Layout: the corresponding card blocks from `activity_settings.xml` into `fragment_settings_capture.xml`.

- [ ] **Task 7: `RoughnessSettingsFragment`** — moves `setupIriIntervalSlider` (`:642`), `setupSpeedRangeSlider` (`:615`), `setupSensitivitySliders` (`:679`), `setupIriCalibrationSliders` (`:713`), `setupVehicleTypeSpinner` (`:594`). This is the largest sub-screen and the one where a mistyped preference key does the most damage — the spec notes eIRI calibration is what LCMS alignment depends on.

- [ ] **Task 8: `DetectionSettingsFragment`, `AutoPauseSettingsFragment`, `StorageSettingsFragment`** — moves `setupDetectionSettings` (`:501`) and `setupAutoPauseSettings` (`:319`). Storage is new: a usage readout built from `SurveyStorageTips.getAvailableBytes()` and `estimateStorageNeeds()`, the tips dialog relocated from `SurveyFragment.showStorageTipsHelp()`, and a "Clear all data" row behind a confirm.

Each task: write the round-trip test → run it red → move the code → run it green → `./gradlew assembleDebug` → commit.

`setupGeneralSettings` (`:219`) must be read before Task 6 and its contents assigned to whichever sub-screen owns them. Do not leave it stranded in the deleted Activity.

---

### Task 9: Reconnect Calibration and Survey Detail

**Files:**
- Modify: `AndroidManifest.xml:96-110`, `ui/settings/SettingsFragment.java`, `SurveyDetailActivity.java`, `res/layout/activity_calibration.xml:12`

**Interfaces:**
- Produces: `SurveyDetailActivity.EXTRA_SURVEY_ID` — the `String` extra key Task 4's row tap uses.

- [ ] **Step 1: Consume the extra key**

`EXTRA_SURVEY_ID` was added in Task 4 Step 3, because the row tap could not compile without it. Here, read it in `SurveyDetailActivity.onCreate`:

```java
    String surveyId = getIntent().getStringExtra(EXTRA_SURVEY_ID);
```

The screen stays a stub — Phase 2 builds it out. It must not crash on a valid id, and must not crash on a null one either.

- [ ] **Step 2: Wire the calibration row**

In `SettingsFragment`, the `Sensor calibration` row:

```java
        row.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), CalibrationActivity.class)));
```

- [ ] **Step 3: Fix the manifest**

Both Activities have `parentActivityName` pointing at Activities being deleted in Task 10. Re-parent both to `.MainActivity` and remove the `android:parentActivityName=".SettingsActivity"` and `".SurveyHistoryActivity"` values along with the stale `PARENT_ACTIVITY` meta-data.

- [ ] **Step 4: Retire the last purple references**

```bash
sed -i '' 's|@color/purple_500|@color/primary|g' \
  app/src/main/res/layout/activity_calibration.xml \
  app/src/main/res/layout/survey_list_item.xml
```

- [ ] **Step 5: Verify, build, commit**

```bash
grep -rn "purple_" app/src/main/res --include=*.xml | grep -v values/colors.xml
```

Expected: no output. If any remains, it is inside `activity_settings.xml`, which Task 10 deletes.

---

### Task 10: Deletions

Runs last so every reference is already gone.

**Files:** deletions only, plus `AndroidManifest.xml`.

- [ ] **Step 1: Confirm each target is unreferenced**

```bash
cd app/src/main
for n in SurveyAdapter SurveyCardAdapter CameraPreview ViaNovaApplication; do
  echo "--- $n ---"
  grep -rn "\b$n\b" java res ../../../AndroidManifest.xml 2>/dev/null | grep -v "/$n.java:"
done
```

Expected: no output under any heading. `SurveyAdapter` is shadowed by the inner class in `HistoryFragment`; confirm the only hits are that inner class before deleting the top-level file.

- [ ] **Step 2: Delete**

```bash
cd "$(git rev-parse --show-toplevel)"
git rm app/src/main/java/com/example/vianovaandroid/SurveyAdapter.java \
       app/src/main/java/com/example/vianovaandroid/SurveyCardAdapter.java \
       app/src/main/java/com/example/vianovaandroid/CameraPreview.java \
       app/src/main/java/com/example/vianovaandroid/ViaNovaApplication.java \
       app/src/main/java/com/example/vianovaandroid/Survey.java \
       app/src/main/java/com/example/vianovaandroid/SurveyHistoryActivity.java \
       app/src/main/java/com/example/vianovaandroid/SettingsActivity.java \
       app/src/main/java/com/example/vianovaandroid/ui/uploads/SurveyCardAdapter.java \
       app/src/main/res/navigation/mobile_navigation.xml \
       app/src/main/res/menu/activity_main_drawer.xml \
       app/src/main/res/layout/nav_header_main.xml \
       app/src/main/res/layout/content_main.xml \
       app/src/main/res/layout/app_bar_main.xml \
       app/src/main/res/layout/fragment_uploads.xml \
       app/src/main/res/layout/fragment_settings.xml \
       app/src/main/res/layout/survey_item.xml \
       app/src/main/res/layout/survey_history_item.xml \
       app/src/main/res/layout/item_survey_card.xml \
       app/src/main/res/layout/item_survey.xml \
       app/src/main/res/layout/activity_survey_history.xml \
       app/src/main/res/layout/activity_settings.xml
```

`ui/uploads/SurveyCardAdapter.java` and the root `SurveyAdapter.java` are two different files — both go. Verify each path exists before running; adjust rather than forcing.

- [ ] **Step 3: Remove the two Activities from the manifest**

Delete the `<activity android:name=".SurveyHistoryActivity">` block (lines 87-94) and the `<activity android:name=".SettingsActivity">` block (lines 96-99).

- [ ] **Step 4: Drop the navigation-component dependencies**

`mobile_navigation.xml` was the only consumer. In `app/build.gradle`, delete lines 124-125 and the `def nav_version = "2.7.5"` at line 72.

- [ ] **Step 5: Full verification**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew clean test assembleDebug
```

Expected: `BUILD SUCCESSFUL`, all tests pass. `clean` matters — stale generated `R` entries can mask a dangling reference.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "chore: remove dead template scaffolding

All verified unreferenced. SurveyAdapter was shadowed by an inner class of
the same name; content_main and app_bar_main included each other and nothing
included them; activity_main_drawer still read 'Gallery / Slideshow'.

Drops the navigation-component dependency — mobile_navigation.xml was an
empty <navigation> element and its only consumer."
```

---

### Task 11: Device verification

Robolectric shadows the framework. These are the things it cannot tell you, on the physical device.

- [ ] **Step 1: Install**

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew installDebug
```

- [ ] **Step 2: Navigation**
- [ ] Bar visible on all three tabs, correct item selected each time
- [ ] Scroll History down, switch to Settings, switch back — position preserved
- [ ] Back from History returns to Survey; back from Survey exits

- [ ] **Step 3: The dark-mode crash fix** (owed from the pre-phase commit)
- [ ] System dark mode on → open Settings and History. Both open, neither crashes.

- [ ] **Step 4: Settings integrity — the highest-risk area**
- [ ] Before installing, note current values of capture interval, eIRI interval, vehicle type, calibration factor
- [ ] After installing, confirm each reads the same. Any reset means a preference key was mistyped in Tasks 6-8.

- [ ] **Step 5: Export paths** — Robolectric cannot exercise `FileProvider` or `MediaStore`
- [ ] Export a survey as ZIP, confirm the share sheet opens and the file arrives
- [ ] Export KML, metadata JSON, and detections CSV
- [ ] Save to Downloads, confirm it appears in Files

- [ ] **Step 6: Survey path unchanged**
- [ ] Start a short survey, confirm the bar hides and the HUD is full-screen
- [ ] Stop it, confirm the completion dialog appears and the bar returns
- [ ] Confirm the survey appears in History

- [ ] **Step 7: Reconnected screens**
- [ ] Settings → Sensor calibration opens `CalibrationActivity`
- [ ] Tapping a History row opens `SurveyDetailActivity` without crashing

- [ ] **Step 8: Record results**

Append a "Phase 1 device verification" section to the spec with the date, device model, Android version, and any failure. If Step 3 shows the screens did **not** crash before the pre-phase fix, downgrade the spec's severity claim from crash to cosmetic — an overstated defect record is its own defect.

---

## Notes for the implementer

**Where this will hurt.** Tasks 6-8 move preference-backed sliders. A mistyped key does not fail a build or a test you thought to write — it silently resets a surveyor's eIRI calibration, and the data looks plausible. Read each key from `SettingsActivity` and paste it. Do not retype it.

**What the tests do not cover.** Robolectric shadows `FileProvider`, `MediaStore`, `WorkManager`, CameraX, and the sensors. Every export path in `HistoryFragment` is therefore untested until Task 11. The port keeps them byte-identical specifically so device verification is a check, not a debugging session.

**If a task cannot be completed as written**, stop and report rather than improvising. The most likely cause is a preference key or menu item id that differs from what this plan assumed — those were read at plan time and should be re-read at implementation time.
