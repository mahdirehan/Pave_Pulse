# Paveagent — UX/UI flow redesign

**Date:** 2026-08-09
**Scope:** Navigation skeleton, survey lifecycle, visual system
**Codebase:** `com.example.vianovaandroid` — Java + XML, Fragment-based, Android

---

## Problem

Paveagent's navigation misrepresents its own structure, two screens are unreachable, and the visual theme fights the device's operating environment.

**The bottom navigation is not navigation.** `BottomNavigationView` is declared inside `fragment_home.xml`, so it exists only on Home. `MainActivity.onNavigationItemSelected` (line 264) responds to "Uploads" and "Settings" with `startActivity`, launching Activities that have no bottom bar. The bar disappears the moment it's used, and on return Home still shows "Home" selected. Tabs promise peer destinations you remain among; these push you out of the tab context entirely.

**Two screens have no entry point.** No `Intent` anywhere constructs `CalibrationActivity` (338 lines) or `SurveyDetailActivity`. Both are declared in `AndroidManifest.xml`. Sensor calibration — which `README.md` identifies as the basis of eIRI accuracy — cannot be reached by any user action.

**Pre-flight runs after commit.** `ActiveSurveyFragment.preflightVideoStorage()` is called from `onViewCreated` (line 358), after the survey screen is built and the CameraX session is starting. A storage failure is discovered once the operator has already committed to the drive.

**Stop is guarded backwards.** `buttonStop` (line 462) calls `requestStopSurvey()` immediately with no confirmation. The back gesture (`MainActivity.onBackPressed`, line 346) shows a "Stop Recording?" dialog. The frequent deliberate action is unguarded; the rare accidental one is guarded.

**Completion is a string blob.** `MainActivity.showSurveyCompletionDialog` (line 295) formats six statistics into an `AlertDialog` message with two buttons: "Save & Upload Later" and "Discard". Discard destroys the drive permanently, as the negative button, with no confirmation. There is no way to upload at the moment the operator is stopped and holding the phone.

**Upload has no state.** `SurveyHistoryActivity.uploadToCloud` (line 286) reports both success and failure through `Toast`, with no progress, no retry affordance, and no persistent indication of what is pending.

**Dark mode crashed two screens.** *(Fixed 2026-08-09, ahead of Phase 1 — see Pre-phase fix.)* `values-night/themes.xml` redefined `Theme.VIANOVAANDROID` as the unmodified Android Studio template — `purple_200`, `purple_700`, `teal_200` — on a `DarkActionBar` parent while the day theme used `NoActionBar`.

`Theme.VIANOVAANDROID.NoActionBar` (`values/themes.xml:41`) declares no explicit parent, so it inherits by name per-configuration; it sets `windowActionBar=false` itself, which shielded `MainActivity` and `SplashActivity` — they merely rendered purple. `SurveyHistoryActivity`, `SettingsActivity`, `CalibrationActivity`, and `SurveyDetailActivity` declare no `android:theme` in the manifest and fall through to the application theme, where `windowActionBar` resolved to `true` in night mode. Both `SurveyHistoryActivity:90` and `SettingsActivity:159` then call `setSupportActionBar(toolbar)`, which throws `IllegalStateException` under a decor action bar. `SettingsActivity`'s `getSupportActionBar() != null` guard sits on line 160, one line after the throw.

The defect was invisible in light mode, which is why it survived.

**The theme was never applied to half the app.** `@color/purple_500` — `#FF6200EE`, the Android Studio template default — appears 55 times across the day layouts: 52 in `activity_settings.xml` (every section header, label, and slider `trackColorActive`/`thumbColor`), plus the toolbar backgrounds of `activity_survey_history.xml:12` and `activity_calibration.xml:12`, and a button tint at `survey_list_item.xml:150`. Settings, Survey History, and Calibration render template purple in light mode and always have. The Mint/Linen identity described in `README.md` reaches only Home and the HUD. This is independent of the night-theme defect above and was not fixed by removing it.

**The palette fights the environment.** Mint `#6EC4B8` on Linen `#F5F0E8` is a low-contrast warm palette on a device mounted to a windshield in direct sun. `values/themes.xml` specifies `sans-serif` and `sans-serif-medium` throughout — no typographic identity, and no tabular figures on a 64sp readout that updates continuously, so digits shift horizontally as they change.

---

## Constraints and decisions

Decisions taken during design, with their rationale:

| Decision | Rationale |
|---|---|
| Real 3-tab bottom navigation, Activities ported to Fragments | Chosen over deleting the bar. The bar must tell the truth rather than be removed. |
| Calibration lives in Settings, surfaced in pre-flight, never blocking | An operator in a hurry is never stuck; data quality is nudged, not enforced. |
| One summary screen, two entrances | The post-drive screen and the History detail screen show the same data and offer the same actions. Building it once means a drive looks identical whether just finished or reviewed later. |
| Design the HUD for the solo driver as the floor | Crews run both solo and two-up. Extra controls stay reachable but never required. |
| Colour means data | Chrome is achromatic; saturated colour only ever encodes a measurement. Prevents a single brand hue from spreading across every surface. |

**Operating context:** phone windshield- or dash-mounted, camera facing the road, frequently in direct sunlight, often without network. Operator may be the driver. Glanceable, high-contrast, large-target, offline-capable.

**Out of scope:** the eIRI signal-processing pipeline, the Supabase schema, backend upload protocol, and the detection model. This spec changes presentation and flow only.

---

## Phase 1 — Navigation skeleton

Ships standalone. No behavioural change to surveying.

### Host structure

`activity_main.xml` becomes a `CoordinatorLayout` containing a `FragmentContainerView` and a persistent `BottomNavigationView`. The bar is removed from `fragment_home.xml`; selection state is owned solely by `MainActivity` and therefore cannot desync.

`MainActivity` hosts three fragments, swapped with `show`/`hide` rather than `replace`, so tab switching preserves scroll position and does not re-query the database:

```
MainActivity
├── SurveyFragment    (today's HomeFragment)
├── HistoryFragment   (ported from SurveyHistoryActivity)
└── SettingsFragment  (ported from SettingsActivity)

ActiveSurveyFragment — back-stacked, full screen, bottom bar hidden
```

The bar is hidden during an active survey. There is nowhere else to navigate mid-drive, and 64dp of tap targets near a moving vehicle is a hazard.

`globalCameraPreview` is removed from `activity_main.xml`. It is only ever set `GONE` (`MainActivity:237`); `ActiveSurveyFragment` owns its own `PreviewView`.

### Ports

**`SurveyHistoryActivity` → `HistoryFragment`.** Mechanical: `findViewById` → `view.findViewById`, `this` → `requireContext()`, `onCreateOptionsMenu`/`onOptionsItemSelected` → a `MenuProvider` registration, and `finish()` (line 871) → a tab switch. The inner `SurveyAdapter` class (line 336), swipe-to-delete `ItemTouchHelper`, and all export/share paths carry over unchanged — `FileProvider` requires a Context, not an Activity.

**`SettingsActivity` → `SettingsFragment`, split into sub-screens.** Porting the 869-line Activity over a 1125-line layout as a single Fragment reproduces the problem in a new file. The existing `setup*()` methods already mark the section boundaries; each becomes its own screen behind an index:

```
Settings
├── Capture             setupImageCaptureSettings, setupPciSettings,
│                       setupCaptureIntervalSlider, setupVideoSettings
├── Roughness (eIRI)    setupIriIntervalSlider, setupSpeedRangeSlider,
│                       setupSensitivitySliders, setupIriCalibrationSliders,
│                       setupVehicleTypeSpinner
├── Sensor calibration  → CalibrationActivity          [reconnected]
├── Detection           setupDetectionSettings
├── Auto-pause          setupAutoPauseSettings
└── Storage             usage, SurveyStorageTips, clear data
```

Each sub-screen is a Fragment in the same back stack. `SharedPreferences` keys are unchanged, so existing user settings survive the refactor.

**The sub-screen layouts must not carry `purple_500` forward.** The 52 references in `activity_settings.xml` die with that file when it is split; the replacements point at `@color/primary` as an interim, and Phase 3 re-points them to the new tokens. This is the cheapest moment to retire them — no separate find-and-replace pass, because the layouts are being rewritten anyway. The three stragglers outside Settings (`activity_survey_history.xml:12`, `activity_calibration.xml:12`, `survey_list_item.xml:150`) are one-line changes and belong in this phase too.

### Reconnections

- Settings → Sensor calibration → `CalibrationActivity`. Remains an Activity: it is a focused, self-contained task flow, not a browsable destination.
- History row tap → `SurveyDetailActivity`, passing the survey ID. Phase 1 wires the intent only; Phase 2 builds the screen.

### Removals

All verified as having zero references.

| File | Evidence |
|---|---|
| `SurveyAdapter.java` | Shadowed by the inner class at `SurveyHistoryActivity:336`; the call at line 158 passes one argument, the top-level constructor takes two |
| `SurveyCardAdapter.java`, `item_survey_card.xml` | No references |
| `CameraPreview.java` | Camera1 `SurfaceView`; the app uses CameraX |
| `ViaNovaApplication.java` | Manifest registers `.ViaNovaApp` |
| `Survey.java` (root package) | `data/Survey` is the Room entity in `SurveyDatabase` |
| `mobile_navigation.xml` | Empty `<navigation>` element |
| `activity_main_drawer.xml`, `nav_header_main.xml` | Drawer template; menu still reads "Gallery / Slideshow" |
| `content_main.xml`, `app_bar_main.xml` | Include each other; nothing includes either |
| `fragment_uploads.xml`, `fragment_settings.xml` | Orphaned duplicates of live screens |
| `survey_item.xml`, `survey_history_item.xml` | Orphaned |

The hamburger on Home (`ic_menu` opening a two-item `PopupMenu`) is removed. Settings is a tab; "Help / storage tips" moves to Settings → Storage.

### Phase 1 acceptance

- The bottom bar is visible and correctly selected on all three tabs, and hidden during an active survey.
- Switching tabs preserves each tab's scroll position.
- Calibration is reachable from Settings.
- Tapping a History row opens the detail screen.
- Existing settings values are unchanged after upgrade.
- No layout or class listed under Removals remains in the tree.

---

## Phase 2 — Survey lifecycle

Depends on Phase 1.

### Pre-flight screen

Replaces `HomeFragment.showNewSurveyDialog()`. Name and readiness appear together, before any camera commit:

```
┌─ New survey ──────────────────┐
│  Name                         │
│  [ Ring Rd North         ▾ ]  │  ▾ recent names
│                               │
│  ✓ GPS           8 satellites │
│  ✓ Storage       12.4 GB free │
│                  ≈ 90 min     │
│  ⚠ Not calibrated             │
│    eIRI may drift  [Calibrate]│
│  ● Vehicle       SUV  ×1.2    │
│                               │
│  Video FHD · images every 20 m│
│  eIRI every 10 m      [Change]│
│                               │
│  ┌─────────────────────────┐  │
│  │      Start survey       │  │
│  └─────────────────────────┘  │
└───────────────────────────────┘
```

Warnings inform; none blocks. Storage is expressed as recording minutes via the existing `SurveyStorageTips.estimateStorageNeeds()`, alongside the byte figure — minutes is the unit the decision is actually made in.

The unnamed-survey fallback changes from `"Survey " + System.currentTimeMillis()` to a date-stamped default (`Survey 2026-08-09 14:32`), pre-filled and selected so it can be typed over.

`preflightVideoStorage()` moves out of `ActiveSurveyFragment.onViewCreated` into this screen.

### Active HUD

Layout retained. Three corrections:

**Stop gains one confirmation and back loses its own.** Both `buttonStop` and the back gesture route through a single confirm that states what is being kept rather than asking twice: **"Stop survey? 4.2 km recorded."** Actions: `Stop survey` / `Keep recording`.

**The finalize window gains a state.** `requestStopSurvey()` disables both buttons and waits up to 5 s for the video encoder, with a timeout fallback at line 534. The HUD currently shows two dead controls and no explanation. It shows **"Finishing — saving video"** with an indeterminate progress indicator for the duration.

**Pause loses its Toast.** `togglePause()` fires a "Survey Paused" Toast while the HUD simultaneously sets the button to RESUME and the mode label to SURVEY PAUSED. The HUD already states it, permanently and glanceably; the Toast repeats it and occludes the bottom controls for two seconds. The same applies to "Survey Resumed".

Controls go to 56dp minimum height.

### Summary screen

`SurveyDetailActivity`, built once and reached from two places:

```
┌─ Ring Rd North ───────────────┐
│  4.2 km · 12 min · avg eIRI 3.1│
│  ╭───────────────────────────╮ │
│  │  RoadStripView (horizontal)│ │
│  ╰───────────────────────────╯ │
│  ╭───────────────────────────╮ │
│  │  GPS track map            │ │
│  ╰───────────────────────────╯ │
│  184 images · video 1.1 GB     │
│                                │
│  ┌──────────────────────────┐  │
│  │        Upload            │  │
│  └──────────────────────────┘  │
│   Export ZIP         Delete    │
└────────────────────────────────┘
```

**From completion:** identical, with `Upload later` as the secondary and **no Delete**. Destroying a drive that was just finished must not sit one tap from the button the operator wants. Deletion lives in History, behind a confirm, after there has been time to decide.

**From History:** the full screen as drawn.

This replaces `MainActivity.showSurveyCompletionDialog` entirely.

`RoadStripView` is introduced here, in its horizontal form, because the summary screen needs it to ship. It is a custom `View` fed the existing `iriReadings` list already written to `metadata.json`, coloured by the current `iri_good`/`iri_fair`/`iri_poor`/`iri_very_poor` tokens. Phase 3 re-points it to the new ramp and adds the vertical HUD instance; no rewrite is required.

### Upload state

Replaces the `Toast` pairs in `uploadToCloud`. One vocabulary used identically in the History row and on the summary screen:

```
Pending  →  Uploading 40%  →  Sent
                  ↓
            Failed — Retry     (with reason)
```

An action keeps its name across the flow: the control reads `Upload`, and the resulting state reads `Sent`, not `Uploaded successfully`.

### Recovered surveys

`SurveyRecoveryManager.recoverIfNeeded()` runs silently at `ViaNovaApp:38` on every launch. A drive salvaged after a crash or process kill is currently invisible to the operator. It surfaces on the Survey tab as a dismissible card: **"Sector 12 Loop was interrupted — 2.7 km recovered."** with `Review` opening the summary screen.

### Phase 2 acceptance

- Storage and GPS state are visible before the camera starts, and a warning never blocks Start.
- Stopping asks once, from either entry point, and states the distance recorded.
- The finalize window shows progress rather than disabled controls.
- Completion and History detail render the same screen; completion offers no Delete.
- Upload shows progress and a retry path; failures state a reason.
- A recovered survey is announced on the Survey tab.

---

## Phase 3 — Visual system

Depends on Phases 1 and 2. Direction: **Asphalt & Thermoplastic**.

### Principle

**Colour means data.** Chrome — buttons, cards, dividers, navigation, backgrounds — is achromatic. Every saturated colour on screen encodes a measurement. The single exception is centre-line yellow marking the live recording state, on the grounds that "the survey is producing data" is itself a data fact.

This rule exists to prevent the failure it replaces: a brand hue applied to every surface until it carries no information.

### Colour tokens

Replaces `values/colors.xml`. All ratios against `asphalt`.

```
Chrome — achromatic
  asphalt          #1B1F24   background
  asphalt_raised   #22272E   cards, surfaces
  asphalt_line     #2E353D   dividers, borders
  thermo           #F2F4F1   primary text          15.2:1
  thermo_dim       #A8B0B5   secondary text         7.4:1
  thermo_mute      #6B747B   disabled states        3.6:1  (exempt from AA)

Live — the sanctioned exception
  centerline       #F2C230   recording, primary action, brand   11.3:1
  centerline_press #D9AC22
  on_centerline    #1B1F24

Roughness — the measurement ramp
  iri_good         #4FB477   ≤ 2 m/km
  iri_fair         #E5A33A   2–4
  iri_poor         #E07A3C   4–6
  iri_bad          #C43D33   > 6

Status
  status_ok        #4FB477
  status_warn      #E5A33A
  status_error     #C43D33
  status_info      #5B9DD9
```

`iri_fair` is deliberately shifted off `centerline`. Both wanted `#F2C230`; leaving them equal would have made the brand colour silently denote mediocre pavement.

Deleted: `purple_200`, `purple_500`, `purple_700`, `teal_200`, `teal_700`, and the Mint/Linen block they preceded.

**Gate:** `purple_500` still has 55 live references at the time of writing. Phase 1 retires all of them — 52 die with `activity_settings.xml` when Settings is split, three are one-line edits. Deleting the token before that lands breaks the build. Verify with `grep -rn purple_ app/src/main/res` returning nothing outside `values/colors.xml` before removing the block.

### Typography

Barlow carries all language. IBM Plex Mono carries all numerals — speed, distance, eIRI, coordinates, byte counts, timestamps, counts. Both OFL; both bundled in `res/font`, so the app needs no network to render correctly.

```
HUD value      Plex Mono Medium   64sp   tabular figures
Data value     Plex Mono Medium   17sp   tabular figures
Headline       Barlow SemiBold    24sp
Title          Barlow SemiBold    20sp
Body           Barlow Regular     16sp
Eyebrow/label  Barlow Medium      11sp   +0.12em, all caps
Caption        Barlow Regular     12sp
```

Barlow is a grotesk drawn from American public-infrastructure signage — the subject's own vernacular. Plex Mono's tabular figures hold digit width constant, which is why the 64sp readout can be read at a glance while it updates; the current `sans-serif-medium` reflows on every change.

The existing `TextAppearance.Paveagent.*` style names are retained and re-pointed, so layout files need no edits for type.

### Signature — `RoadStripView`

Introduced in Phase 2 for the summary screen. Phase 3 re-points its colours to the ramp above and adds the second orientation:

- **Active HUD:** vertical, right edge, extending as the drive proceeds. *(new in Phase 3)*
- **Summary screen:** horizontal, complete, proportional to distance. *(Phase 2)*

Same class, same data source, two orientations. This is the element the direction is remembered by — the road you have surveyed, painting itself.

### Theme repair

`values-night/themes.xml` loses the purple template override entirely. With an asphalt-native identity, day and night converge; the night variant retains only a luminance reduction for driving after dark, not a separate palette.

### Quality floor

- HUD controls 56dp minimum; all interactive targets 48dp minimum.
- Contrast ratios as tabulated. All active text meets WCAG AA; `thermo_mute` is used only for disabled states, which the standard exempts.
- `values-w600dp` and `values-land` remain honoured — a windshield mount is landscape more often than not.
- Motion respects the system reduced-motion setting; `RoadStripView` extension becomes an immediate redraw when it is enabled.

### Phase 3 acceptance

- No purple or teal token remains; dark-mode devices render asphalt, not purple.
- Every numeral in the app is set in Plex Mono with tabular figures.
- The 64sp HUD readout does not shift horizontally as digits change.
- `RoadStripView` renders in both orientations from one implementation.
- No chromatic colour appears on a control that does not encode a measurement, except the recording indicator.

---

## Risks

**The port is the largest single risk.** `SurveyHistoryActivity` and `SettingsActivity` total 1,753 lines. The work is mechanical, but the export and share paths in `SurveyHistoryActivity` (KML, metadata, detections CSV, image ZIP, video ZIP, MediaStore and legacy Downloads writes) touch `FileProvider`, `WorkManager`, and storage APIs across Android versions. These should be exercised on a real device after the port, not assumed.

**Splitting Settings changes muscle memory** for anyone already using the app. Setting keys are preserved, so values carry over, but the location of a control changes.

**The visual direction is adjacent to a common house style.** A dark ground with a yellow accent is not by itself distinctive. The identity is carried by `RoadStripView`, Barlow's signage lineage, and the colour-means-data rule — not by the darkness. If the strip is cut, the direction loses what makes it Paveagent's.

**A dark theme is a bet on the mount.** It is the right call for a windshield in daylight and unambiguously right at night. It is worse than a light theme for a phone held flat in an open hand at midday.

---

## Sequencing

Each phase is independently shippable and gets its own implementation plan.

**Pre-phase fix — done 2026-08-09.** `app/src/main/res/values-night/themes.xml` deleted. The file contained only the Android Studio template style; nothing project-specific was lost. With the override gone, `Theme.VIANOVAANDROID` resolves from `values/themes.xml` in both configurations, its `Theme.MaterialComponents.DayNight.NoActionBar` parent keeps `windowActionBar=false` in night mode, and the `setSupportActionBar` crash vector is removed. The app renders light-styled under system dark mode until Phase 3 supplies a real dark identity — correct, if plain.

*Verification owed:* enable system dark mode on a device, open Settings and Survey History. Both should now open rather than crash. This was traced from resource-resolution rules, not observed on hardware.

1. **Phase 1** — navigation skeleton, ports, reconnections, removals. No survey behaviour changes.
2. **Phase 2** — pre-flight, HUD corrections, summary screen, upload state, recovery surfacing.
3. **Phase 3** — tokens, typefaces, `RoadStripView`, theme repair.

Phase 1 would have fixed this incidentally by folding both Activities into Fragments under `MainActivity`, and Phase 3 replaces the theme wholesale — but the defect ships today, so it was pulled forward.
