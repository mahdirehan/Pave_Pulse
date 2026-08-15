# IRI Calibration & Sensitivity Reference

A practical guide to every parameter that affects **eIRI** (estimated International Roughness Index) in the Paveagent Android app: what it means, where it sits in the pipeline, what it affects, and how to tune it against field or LCMS ground-truth data.

**Audience:** Field operators, calibration engineers, and developers aligning mobile eIRI with reference measurements.

**When changes apply:** All survey/IRI preferences are loaded at **survey start** (`SurveyManager.startSurvey()`). Adjust settings before starting the next run.

---

## 1. Pipeline overview

```mermaid
flowchart TD
    rawAccel[RawAccel_xyz] --> offsets[SensorOffsets]
    offsets --> gravityLP[GravityFilterAlpha]
    gravityLP --> linearAccel[LinearAccel]
    linearAccel --> vertProj[VerticalProjection]
    vertProj --> noiseGate[NoiseThreshold]
    noiseGate --> window[DistanceWindow]
    window --> peakRms[PeakAndRMS]
    peakRms --> rawIRI["rawIRI = alpha*peak + beta*rms * vehicleMult"]
    rawIRI --> eIRI["eIRI = max0 rawIRI*factor - offset"]
```

**Source of truth:** `app/src/main/java/com/example/vianovaandroid/survey/SurveyManager.java`

1. Raw accelerometer `[x, y, z]` at ~50 Hz (`SENSOR_DELAY_GAME`)
2. Per-axis sensor offsets applied (`sensor_calibration` prefs)
3. Low-pass gravity filter (`gravity_filter_alpha`)
4. Linear acceleration = calibrated − gravity estimate
5. **Vertical acceleration** = dot product of linear accel onto gravity unit vector (orientation-independent, signed)
6. Noise gate: zero samples where `|accel| < noise_threshold`
7. Distance window (`iri_interval_meters`): accumulate travel via `speed × Δt`; compute peak and RMS when the interval boundary is reached
8. Speed gate: window is **invalid** if speed is outside the configured min/max range

### Core formulas

Per distance window:

```
peak = max(|verticalAccel|) over samples in the window
rms  = sqrt(mean(verticalAccel²)) over samples in the window

rawIRI = (iriAlpha × peak + iriBeta × rms) × vehicleMultiplier
eIRI   = max(0, rawIRI × calibrationFactor − baselineOffset)
```

Implemented in `calculateRawWindowIri()` and `applyIriCalibration()`.

---

## 2. Quick reference

| Parameter | Settings location | Pref key | Default | UI range | Primary effect |
|-----------|-------------------|----------|---------|----------|----------------|
| **IRI Alpha (α)** | Advanced Sensitivity | `iri_alpha` | 0.80 | 0.0–1.0 (step 0.05) | Weight of **peak** bump in window |
| **IRI Beta (β)** | Advanced Sensitivity | `iri_beta` | 0.50 | 0.0–1.0 (step 0.05) | Weight of **RMS** (sustained vibration) |
| **Vehicle multiplier** | Vehicle Type | `vehicle_type` (index) | 1.0 (Sedan) | 5 types | Scales `rawIRI` by vehicle class |
| **Noise threshold** | IRI Calibration | `noise_threshold` | 0.02 m/s² | 0.02–0.30 (step 0.01) | Dead-band; zeros small accel |
| **Calibration factor** | IRI Calibration | `iri_calibration_factor` | 1.00 | 0.50–1.50 (step 0.05) | Linear scale of all eIRI values |
| **Baseline offset** | IRI Calibration | `iri_baseline_offset` | 0.0 | 0.0–1.0 (step 0.05) | Flat subtraction after scaling |
| **Gravity filter α** | *(no slider)* | `gravity_filter_alpha` | 0.85 | — | Gravity vs. motion separation |
| **Survey distance interval** | Survey Distance Interval | `iri_interval_meters` | 10 m | 5 / 10 / 15 / 20 | Window length for peak/RMS |
| **Valid speed range** | Speed Limits | `speed_min_kmh`, `speed_max_kmh` | 20–100 km/h | 0–120 (step 5) | Validity gate only |
| **Sensor X/Y/Z offsets** | Sensor Calibration | `x_offset`, `y_offset`, `z_offset` | 0 | — | Per-axis accel bias correction |

**Prefs namespace:** `survey_settings` (IRI/survey params) and `sensor_calibration` (hardware offsets).

**Reset defaults:** Settings → IRI Calibration → **Reset IRI to Defaults** sets α=0.80, β=0.50, noise=0.02, factor=1.00, offset=0.0, gravity=0.85 (`SettingsActivity.applyIriDefaultPrefs()`).

**Defaults version:** `iri_defaults_version = 2` (migrated on app launch via `ViaNovaApp`).

**Historical profiles:** Defaults in this table are the **current v2 (pre-tuning) profile**. Earlier LCMS-tuned and original builds used different values — see [Section 11](#11-calibration-history--field-validation). ECIL field comparison workbooks (June 13 and July 4) are in [docs/field_validation/](field_validation/). **Operational field tune** (manual Settings, Jul 7 2026): α=0.85, noise=0.03 — see [11.2G](#g-july-7-2026--ecil-post-v01-manual-tuning-085-noise003).

---

## 3. Parameter deep dives

### 3.1 IRI Alpha (α) — Peak weight

**What it is:** The fraction of the roughness score driven by the **single largest vertical bump** in each distance window.

**What it targets:**
- Potholes, sharp joints, isolated impacts
- Short, high-amplitude events

**Effect of changing it:**

| Direction | Typical symptom | What happens |
|-----------|-----------------|--------------|
| **Increase α** (e.g. 0.80 → 0.90) | Isolated defects under-reported | Spikes dominate more; RMS matters less |
| **Decrease α** (e.g. 0.80 → 0.60) | Roads look too “spiky” | Peaks matter less relative to average vibration |

**Tuning tip:** If eIRI tracks reference data on smooth/fair roads but **misses isolated defects**, try raising α in steps of **0.05**.

**Does not affect:** GPS, images, speed gating, or sensor hardware calibration.

---

### 3.2 IRI Beta (β) — RMS weight

**What it is:** The fraction driven by **overall vibration energy** (RMS) across the window — sustained roughness, washboard, chip-seal texture.

**What it targets:**
- Continuous moderate roughness
- “Chattery” roads where peak alone under-represents ride quality

**Effect of changing it:**

| Direction | Typical symptom | What happens |
|-----------|-----------------|--------------|
| **Increase β** (e.g. 0.50 → 0.70) | Corrugated/washboard roads read too low | Sustained vibration raises eIRI more |
| **Decrease β** (e.g. 0.50 → 0.30) | Smooth roads read slightly high | Less sensitivity to constant micro-vibration |

**α + β together:** They are **not required to sum to 1.0**. Both can be non-zero; changing one alters the peak-vs-sustained balance, not a single “total sensitivity” knob.

**Tuning tip:** Compare a smooth control section vs. a washboard section on the same run. Adjust β if sustained roughness is wrong while peaks look acceptable.

---

### 3.3 Vehicle multiplier — Vehicle type

**What it is:** A fixed multiplier applied to `rawIRI` based on vehicle class (suspension/stiffness model).

| Vehicle (spinner index) | Label | Multiplier | Notes in code |
|-------------------------|-------|------------|---------------|
| 0 | Sedan (Standard) | **1.0** | Baseline |
| 1 | SUV / 4x4 | **1.2** | Stiffer; more vertical accel transmitted |
| 2 | Van | **1.1** | Slightly stiffer than sedan |
| 3 | Truck / Heavy | **0.8** | Heavier suspension damping |
| 4 | Motorcycle | **1.5** | Very stiff, high accel transmission |

**What it targets:** Global eIRI level for the **whole survey**, applied before calibration factor and baseline offset.

**When to change:** Select the vehicle type that matches what you drove and how the phone is mounted. Wrong type usually causes a **consistent over/under bias** across all road classes.

**Does not replace:** `iri_calibration_factor` — vehicle type is coarse; calibration factor is fine LCMS alignment.

---

### 3.4 Noise threshold — Dead-band filter

**What it is:** Minimum `|acceleration|` (m/s²) before a sample is treated as real motion. Applied to **vertical** (for IRI) and horizontal (for HUD display).

**What it targets:**
- MEMS sensor noise floor on smooth asphalt
- False bumps from phone vibration at idle
- Micro-jitter that should not count as road roughness

**Effect of changing it:**

| Direction | Typical symptom | What happens |
|-----------|-----------------|--------------|
| **Increase** (0.02 → 0.10+) | Smooth roads read too high | More samples zeroed → **lower** eIRI on smooth roads |
| **Decrease** (at UI minimum 0.02) | Very subtle texture may appear | More micro-motion retained |

**Important:** IRI windows use **unsmoothed** vertical accel **after** the noise gate (`verticalAccelBuffer.add(verticalAccel)`), not the HUD-smoothed values used for on-screen display.

**Tuning tip:** If smooth highway sections show eIRI well above ~1.0–1.5 with no real defects, raise noise threshold in steps of **0.01–0.02**.

---

### 3.5 Calibration factor — Global output scale

**What it is:** Linear multiplier on `rawIRI` before baseline offset. Intended for **LCMS ground-truth alignment**.

**Effect of changing it:**

| Change | Effect |
|--------|--------|
| 1.00 → 1.10 | All valid eIRI readings scale up ~10% |
| 1.00 → 0.90 | All readings scale down ~10% |
| UI range 0.50–1.50 | Step size 0.05 |

**Preserves:** Relative shape between roughness categories (linear scale). Does **not** fix “smooth too high but rough too low” by itself — that usually needs **baseline offset**, **α/β**, and/or **noise threshold**.

**Tuning tip:** Use calibration factor when the **ratio** between road classes looks right but **absolute numbers** are uniformly off vs. LCMS.

---

### 3.6 Baseline offset — Flat bias subtraction

**What it is:** Constant subtracted **after** calibration factor. `max(0, …)` clamps negative results to zero.

**What it targets:**
- Residual positive eIRI on **very smooth** roads (should be near 0–1)
- Constant bias that scaling alone cannot remove

**Effect of changing it:**

| Direction | Typical symptom | What happens |
|-----------|-----------------|--------------|
| **Increase** (0.0 → 0.2) | Smooth roads still read too high | Lowers all readings; smooth sections drop most noticeably |
| **Decrease** | Everything reads slightly higher | |

**Caution:** Too much offset can zero out legitimate low roughness or compress the low end of the scale.

**Tuning tip:** Tune on a known smooth control section **after** noise threshold and calibration factor are roughly correct.

---

### 3.7 Gravity filter alpha — Gravity separation (hidden setting)

**What it is:** Low-pass filter coefficient for estimating the gravity vector:

```
gravity = gravityFilterAlpha × gravity + (1 − gravityFilterAlpha) × calibratedAccel
linearAccel = calibratedAccel − gravity
```

**Default:** 0.85 (stored in `survey_settings`; reset with IRI defaults).

**What it targets:**
- Separation of **phone tilt/gravity** from **road-induced vertical motion**
- Quality of vertical projection (dot product onto gravity)

**Effect of changing it:**

| Direction | Effect |
|-----------|--------|
| **Higher** (→ 0.95) | Slower gravity adaptation; stable on straight drives; worse if phone rotates often |
| **Lower** (→ 0.70) | Faster gravity tracking; better for mount movement; risk of road vibration leaking into gravity estimate |

**Note:** There is **no Settings UI slider** for this parameter today — only via SharedPreferences or the reset-defaults button.

---

### 3.8 Survey distance interval — Windowing (not a coefficient)

**What it is:** Meters of travel per eIRI window. Also drives image capture spacing and GPS interval segment export.

**What it affects:**
- How many accel samples fall in each window (depends on speed)
- Whether a short bump falls in one window or is averaged across two
- Spatial resolution of the eIRI map

| Interval | Tradeoff |
|----------|----------|
| **5 m** | Finer detail; more storage; noisier per-point |
| **10 m** | Default; balanced |
| **20 m** | Smoother map; may miss short defects |

**Minimum samples:** Windows need ≥ **8** accel samples (`MIN_IRI_SAMPLES`) and valid speed, or they are flagged invalid (`insufficient_samples` / `speed_out_of_range`).

**Takes effect:** Next survey start.

---

### 3.9 Valid speed range — Quality gate

**What it is:** eIRI is only **trusted** when speed is within min–max (default 20–100 km/h).

**What it affects:** `valid` flag and whether eIRI is computed vs. forced to 0. Does **not** change the formula for valid windows.

**When to adjust:** Urban crawl traffic (lower min) or highway-only surveys (raise max).

Outside the range, readings are still emitted on the distance grid with `eIRI=0` and `flagReason: "speed_out_of_range"` to keep chainage gap-free.

---

### 3.10 Sensor calibration (X/Y/Z offsets) — Hardware bias

**What it is:** Per-axis offsets added to raw accelerometer readings before the gravity filter.

**Storage:** `sensor_calibration` SharedPreferences (`x_offset`, `y_offset`, `z_offset`).

**What it targets:** Device-specific bias when the phone is **stationary on a flat surface** — not road-roughness tuning.

**How to set:**
- **`CalibrationActivity`:** Full flow — place device still on a level surface, compute offsets
- **Settings → Sensor Calibration → Calibrate Sensors:** Currently **resets offsets to 0** (placeholder implementation)

**Separate legacy path:** `CalibrationManager` computes a `scale_factor` into `ViaNovaSettings` — **not read** by `SurveyManager` today.

---

## 4. What does *not* change eIRI

| Item | Role |
|------|------|
| HUD accel smoothing (`smoothingFactor = 0.5`) | Display only |
| Image / video / detection settings | Independent of IRI math |
| Auto-pause | Stops recording during stops; prevents handling spikes at lights |
| `scale_factor` from `CalibrationManager` | Saved but not used by survey pipeline |

---

## 5. eIRI rating bands (UI)

Used in `SurveyManager.getIRIStatus()` and the active survey HUD:

| eIRI | Label |
|------|-------|
| &lt; 2.0 | Good |
| 2.0 – 3.99 | Fair |
| 4.0 – 5.99 | Poor |
| ≥ 6.0 | Very Poor |

Tuning parameters changes **numeric eIRI**, which moves readings across these bands.

---

## 6. Practical tuning workflow

### Step 1 — Fix smooth-road bias first

1. Run a known **smooth control section** at steady speed (40–80 km/h).
2. If eIRI is elevated with no defects:
   - Increase **noise threshold** (small steps)
   - Increase **baseline offset** (if still biased after noise)
3. If eIRI is near zero but should show slight texture:
   - Decrease **noise threshold** carefully (UI minimum 0.02)

### Step 2 — Balance peak vs. sustained roughness

1. Run **smooth + washboard/corrugated + pothole** segments.
2. Potholes under-represented → increase **α**
3. Corrugated roads under-represented → increase **β**
4. Everything too “spiky” → decrease **α** or adjust **β** depending on which dominates

### Step 3 — Vehicle type

Set the spinner to the actual vehicle class before comparing to LCMS or other reference data.

### Step 4 — LCMS absolute alignment

1. Compare mean eIRI vs. LCMS on multiple road classes.
2. Consistent percentage error everywhere → adjust **calibration factor**
3. Smooth section only wrong → **baseline offset** + **noise threshold**

### Step 5 — Change one knob at a time

| Parameter | Suggested step |
|-----------|----------------|
| α, β | 0.05 |
| Noise threshold | 0.01–0.02 m/s² |
| Calibration factor | 0.05–0.10 |
| Baseline offset | 0.05 |

Export `iri.jsonl` per survey (`rawIRI` + `eIRI` per window) to see whether error is in the raw signal vs. post-calibration stage.

### Step 6 — If opposite errors persist by distress level

If smooth, moderate-distress, and severe-distress sections show **opposite** bias vs. LCMS on the same build (V01 pattern: smooth ~102%, moderate over-read, severe under-read), single-profile tuning may be exhausted — see [Section 14](#14-future-tiered--adaptive-calibration).

---

## 7. Decision guide

| Problem | Try first | Then |
|---------|-----------|------|
| Smooth road reads too high | Increase noise threshold | Increase baseline offset |
| Rough road reads too low | Increase calibration factor | Increase α or β |
| Rough road reads too high | Decrease calibration factor | Decrease α |
| Potholes missed | Increase α | Slightly decrease noise threshold |
| Washboard missed | Increase β | Check interval is not too large |
| All readings uniformly ~20% off | Calibration factor ±0.10 | Verify vehicle type |
| Wild spikes at red lights | Enable auto-pause | Do not tune α/β for this |
| Invalid / zero readings | Check speed range | Lower min speed or drive faster |
| Phone mount angle issues | Re-run sensor calibration | Lower gravity filter α (advanced) |
| Opposite errors by distress level (over on moderate, under on severe) | Complete Section 6 on E77 **and** D86 | [Section 14](#14-future-tiered--adaptive-calibration) (future design) |

---

## 8. Export debugging

Per-survey files written under the survey directory:

| File | Contents | Use for tuning |
|------|----------|----------------|
| `iri.jsonl` | One object per distance window: `rawIRI`, `eIRI`, `valid`, `flagReason`, GPS, speed | Compare `rawIRI` vs `eIRI` to separate signal from post-calibration |
| `iri_samples.jsonl` | High-rate vertical accel samples (`iri_samples_v1`) | Inspect raw signal before window aggregation |

`IriStreamWriter` records both `rawIRI` (pre-calibration) and `eIRI` (final) for each segment.

---

## 9. Code & storage map

| Concern | File |
|---------|------|
| IRI math | `app/src/main/java/com/example/vianovaandroid/survey/SurveyManager.java` |
| Defaults & keys | `app/src/main/java/com/example/vianovaandroid/SettingsActivity.java` |
| UI sliders | `app/src/main/res/layout/activity_settings.xml` |
| Help strings | `app/src/main/res/values/strings.xml` |
| Vehicle labels | `app/src/main/res/values/arrays.xml` |
| Per-window export | `app/src/main/java/com/example/vianovaandroid/survey/IriStreamWriter.java` |
| High-rate samples | `app/src/main/java/com/example/vianovaandroid/survey/IriSamplesStreamWriter.java` |
| Sensor offset UI | `app/src/main/java/com/example/vianovaandroid/CalibrationActivity.java` |
| Defaults migration | `app/src/main/java/com/example/vianovaandroid/ViaNovaApp.java` |

---

## 11. Calibration history & field validation

This section records how calibration/sensitivity values changed across ECIL Summer 2026 field work, what each profile was intended to do, and how those changes affected eIRI output vs. LCMS ground truth.

**Field validation sources** (in [docs/field_validation/](field_validation/)):

| File | Campaign date | Routes |
|------|---------------|--------|
| [Comparison File ... V01.xlsx](field_validation/Comparison%20File%20Roadroid,%20New%20Application%20and%20LCMS%20Results_V01.xlsx) | June 13, 2026 | E77 + D86 |
| [Comparison File ... V02.xlsx](field_validation/Comparison%20File%20Roadroid,%20New%20Application%20and%20LCMS%20Results_V02%20-%20Copy.xlsx) | July 4, 2026 | E77 only |

**Metadata limitation:** Survey exports store `iriIntervalMeters` but **not** α, β, noise, factor, or gravity filter values used at capture (`SurveyPersistence.java`). To attribute a survey to a profile, use **survey date + app build version + field workbook**, not metadata fields alone.

### 11.1 Profile timeline

| Profile | Approx. dates | App version / commit | Windowing | Vertical accel | α | β | Noise | Factor | Gravity α |
|---------|---------------|----------------------|-----------|----------------|---|---|-------|--------|-------------|
| **Original (v1.2.3)** | Dec 2025 – Jun 28 2026 | pre-`8f152fe` | 1 s time | `sqrt(x²+y²)` | 0.80 | 0.50 | implicit ~0.02 | 1.00 (no post-scale) | 0.85 hardcoded |
| **LCMS-tuned (v1.3.1)** | Jun 29 – Jul 6 2026 | `8f152fe` | 10 m distance | gravity projection | 0.80 | 0.30 | 0.10 | 0.80 | 0.90 |
| **Pre-tuning v2 (current)** | Jul 7 2026+ | `IRI_DEFAULTS_VERSION=2` | 10 m distance | gravity projection | 0.80 | 0.50 | 0.02 | 1.00 | 0.85 |

*Shipped code defaults remain α=0.80, noise=0.02; operational field tune (α=0.85, noise=0.03) documented in [11.2G](#g-july-7-2026--ecil-post-v01-manual-tuning-085-noise003).*

```mermaid
timeline
    title Calibration profiles ECIL 2026
    section PreJune
        v1_2_3 : alpha0.80 beta0.50 : 1s windows : no post-scale
    section June13
        E77_field : Survey recorded on device build from era above
    section Jun29
        v1_3_1_LCMS : beta0.30 noise0.10 factor0.80 : gravity projection plus 10m windows
    section Jul4
        July4_field : separate E77 survey LCMS-tuned profile
    section Jul7
        v2_revert : beta0.50 noise0.02 factor1.00 : algorithm unchanged from v1.3.1
```

### 11.2 Era-by-era narrative

#### A. Original profile (pre–June 29, 2026)

Introduced in v1.2.3 (Dec 2025): vehicle multipliers and α/β sliders in Settings.

**Formula (no post-calibration stage):**

```
eIRI = (α × peak + β × rms) × vehicleMultiplier
```

**Algorithm characteristics (git `5db7f08`):**
- **1-second time windows** (`IRI_WINDOW_SIZE_MS = 1000`), not distance-based
- Vertical signal from **horizontal-plane magnitude** `sqrt(x² + y²)`, not gravity-vector projection
- No configurable noise threshold, calibration factor, or baseline offset sliders
- Gravity low-pass filter hardcoded at **0.85**

#### B. June 13, 2026 — field survey (V01)

**Source:** [V01 workbook](field_validation/Comparison%20File%20Roadroid,%20New%20Application%20and%20LCMS%20Results_V01.xlsx)

ECIL field campaign on **E77 and D86**, recorded **before** v1.3.1 shipped (Jun 29). Device used the **Original profile** (β=0.50, no post-scale, 1 s windows, `sqrt` vertical accel).

**E77 results:**

| Sheet / section | Segments | LCMS avg | Roadroid avg | App avg | App ÷ LCMS | Avg speed |
|-----------------|----------|----------|--------------|---------|------------|-----------|
| `E77_IRI_TEST_13-06-2026` | 1,035 | 1.089 | 0.964 | 1.024 | **94%** | 76.8 km/h |
| `E77_IRI_Inc_TEST_03_13-06-2026_` | 306 | 2.188 | 1.134 | 2.381 | **109%** | 105.3 km/h |
| `E77_IRI_DcW_TEST_03_13-06-2026_` | 325 | 1.106 | 0.975 | 1.730 | **156%** | 92.9 km/h |

**D86 results** (representative sheets):

| Sheet | LCMS avg | App avg | App ÷ LCMS | Notes |
|-------|----------|---------|------------|-------|
| `D86_IRI_INC_TEST_01_13-06-2026_` | 3.034 | 1.868 | **62%** | Under on rough section |
| `D86_IRI_DCW_TEST_01_13-06-2026_` | 1.235 | 1.497 | **121%** | Over |
| `D86_IRI_DcW_TEST_03_L3` | 1.673 | 1.946 | **116%** | Over |

D86 shows **tiered** error on the same build: severe INC under-reads LCMS while moderate DCW/DcW over-read — not fixable with one global gain; see [Section 14](#14-future-tiered--adaptive-calibration).

**Field characteristics (June 13):**
- App is **near or above LCMS** on all three E77 sections (94%–157%)
- Roadroid is **below** LCMS on E77 (~88%–52% depending on section)
- App distance spacing: **exact 10.0 m** increments (Δdistance mean = 10.0 m, std = 0.0)
- High speeds (77–105 km/h)
- On the main E77 test, smooth-road segments (LCMS &lt; 2) track LCMS at **~102%**; rough segments (LCMS ≥ 4) under-read at **~39%**

#### C. June 29, 2026 — LCMS alignment (v1.3.1, commit `8f152fe`)

Major pipeline upgrade documented in README changelog v1.3.1:

**Algorithm changes:**
- **Gravity-vector projection** replaces `sqrt(x²+y²)` — orientation-independent signed vertical accel
- **Distance-based windows** (5/10/15/20 m) replace 1-second time windows
- Post-calibration formula: `eIRI = max(0, rawIRI × factor − offset)`
- Configurable noise gate, calibration factor, baseline offset, gravity filter α

**New code defaults (LCMS-tuned profile):**

| Parameter | Value |
|-----------|-------|
| β | 0.30 |
| Noise threshold | 0.10 m/s² |
| Calibration factor | 0.80 |
| Gravity filter α | 0.90 |

**Intended effect (README validation targets vs. LCMS):**

| Metric | Before tuning | Target |
|--------|---------------|--------|
| Within ±30% of LCMS | 50.0% | ≥ 65% |
| Smooth road avg excess | +0.494 | &lt; +0.10 |
| Rough road avg deficit | −0.552 | &lt; −0.20 |
| Very rough ratio | 0.38× | &gt; 0.75× |

The LCMS profile **reduced overall sensitivity** (lower β, higher noise gate, 0.80 scaling factor) to cut smooth-road false positives and align absolute values with laser profilometry.

#### D. July 4, 2026 — field survey (V02)

**Source:** [V02 workbook](field_validation/Comparison%20File%20Roadroid,%20New%20Application%20and%20LCMS%20Results_V02%20-%20Copy.xlsx)

**Separate field campaign** on E77 (not a re-analysis of June 13 data). Recorded **after** v1.3.1 shipped (Jun 29), so the device likely used the **LCMS-tuned profile** (β=0.30, noise=0.10, factor=0.80, gravity projection, 10 m windows).

| Section | Segments | LCMS avg | Roadroid avg | App avg | App ÷ LCMS | Avg speed |
|---------|----------|----------|--------------|---------|------------|-----------|
| E77.1_2 | 622 | 1.311 | 2.342 | 0.563 | **43%** | 43.8 km/h |
| E77.3 | 652 | 1.265 | 2.564 | 0.568 | **45%** | 49.5 km/h |
| E77.5 | 521 | 1.418 | 2.162 | 0.555 | **39%** | 41.7 km/h |

**Interpretation:**
- App **systematically under-read** LCMS (~2.3× low), stable across all three sections (~39%–45% of LCMS)
- Roadroid **over-read** LCMS (~1.5–2× high)
- Speeds much **lower** than June 13 (42–50 km/h vs 77–105 km/h) but still within the valid speed gate
- App distance spacing is **irregular** (Δdistance mean ~11.6–13.8 m, std ~1.3–1.7 m; some 0 m gaps) — not exact 10 m chainage
- Under-reading is **uniform across roughness bands** on E77.1_2: smooth ~46%, fair ~23%, rough ~10% of LCMS

#### E. July 6–7, 2026 — Revert to pre-tuning v2 defaults

June 13 field data (V01) showed the app **near or above** LCMS with the Original profile. July 4 field data (V02) showed **severe under-read** (~43% of LCMS) with LCMS-tuned defaults. That contrast motivated reverting calibration **parameters** toward June 13-era sensitivity while keeping the v1.3.1 **algorithm** (gravity projection + 10 m windows).

**Code change:** `IRI_DEFAULTS_VERSION = 2`, `SettingsActivity.applyIriDefaultPrefs()`, and one-time startup migration in `ViaNovaApp.migrateIriCalibrationDefaultsIfNeeded()`.

| Parameter | LCMS v1.3.1 | v2 revert (current) | Expected data effect |
|-----------|-------------|---------------------|----------------------|
| β | 0.30 | **0.50** | More RMS weight → higher eIRI on chattery roads |
| Noise threshold | 0.10 m/s² | **0.02 m/s²** | Less dead-band → higher eIRI on smooth roads |
| Calibration factor | 0.80 | **1.00** | ~25% linear boost to all eIRI values |
| Gravity filter α | 0.90 | **0.85** | Minor signal-processing change |
| α, baseline offset | 0.80, 0.0 | unchanged | — |

**Important caveat:** The Jul 7 revert restored **slider defaults and prefs only**. Gravity-vector projection and 10 m distance windows from v1.3.1 **remain**. June 13 surveys are **not bitwise reproducible** on current builds — only parameter sensitivity is closer to that era.

**Expected field outcome:** eIRI readings should be **higher** than the July 4 field survey averages (~0.55–0.57) when re-surveying with v2 defaults, moving toward the June 13-era sensitivity (exact ratio depends on road class and mount).

#### F. June 13 vs July 4 — side-by-side

| Dimension | June 13 (V01) | July 4 (V02) |
|-----------|---------------|--------------|
| App ÷ LCMS (E77) | 94%–157% | 39%–45% |
| Roadroid vs LCMS | Under (~88% on main test) | Over (~1.5–2×) |
| Avg speed | 77–105 km/h | 42–50 km/h |
| 10 m spacing | Exact (Δ = 10.0 m) | Irregular (~12–14 m mean Δ) |
| Likely profile | Original (pre-Jun 29) | LCMS-tuned (post-Jun 29) |

The ~2.3× drop in app/LCMS ratio between campaigns is primarily explained by the **calibration profile and algorithm change** shipped Jun 29 (lower β, higher noise gate, 0.80 factor, gravity projection, distance windows) — not by re-measuring the same road with the same settings. Lower July speeds and irregular chainage are secondary confounders.

#### G. July 7, 2026 — ECIL post-V01 manual tuning (α=0.85, noise=0.03)

| Field | Value |
|-------|-------|
| **Date** | July 7, 2026 |
| **Time (UTC+4)** | ~15:35 (approximate session time) |
| **Type** | Manual Settings adjustment — **not** a code default or `IRI_DEFAULTS_VERSION` migration |
| **Motivation** | Post–V01 Excel review ([field_validation/](field_validation/)): on E77, peak **locations** align with LCMS but spike **amplitude** is low; Inc/Dec directional sections show an **elevated smooth baseline** vs LCMS |

**Change made:**

| Parameter | Pref key | Before (v2 shipped default) | After (manual) | Δ |
|-----------|----------|----------------------------|----------------|---|
| IRI Alpha (α) | `iri_alpha` | 0.80 | **0.85** | +0.05 |
| Noise threshold | `noise_threshold` | 0.02 m/s² | **0.03 m/s²** | +0.01 m/s² |
| All others | — | unchanged | β=0.50, factor=1.00, offset=0.0, gravity=0.85 | — |

Operator adjusted **Advanced Sensitivity → IRI Alpha** and **IRI Calibration → Noise Threshold** in Settings. Values persist in `survey_settings` SharedPreferences until changed or **Reset IRI to Defaults** is pressed (`SettingsActivity.applyIriDefaultPrefs()` restores α=0.80, noise=0.02).

**What is affected (pipeline stage):**

```mermaid
flowchart LR
    subgraph input [Input stage]
        noiseGate["noise_threshold 0.03"]
    end
    subgraph window [Per-window math]
        peakRms[peak and RMS]
        alphaWeight["iri_alpha 0.85"]
    end
    subgraph output [Output]
        eIRI[eIRI per window]
    end
    noiseGate --> peakRms
    peakRms --> alphaWeight
    alphaWeight --> eIRI
```

- **Noise threshold** — acts on **raw vertical accel samples** before `peak` / `rms` aggregation (`SurveyManager` noise gate).
- **IRI Alpha** — acts on the **peak term** in `rawIRI = (α × peak + β × rms) × vehicleMultiplier` (`calculateRawWindowIri()`).

**How each change works:**

| Change | What it targets | How it works |
|--------|-----------------|--------------|
| **α 0.80 → 0.85** | Spike-heavy windows where `peak ≫ rms` | Increases weight on `max(\|verticalAccel\|)` per distance window; smooth baseline windows (low peak and low rms) see **smaller relative change** than defect windows |
| **Noise 0.02 → 0.03** | Smooth-road RMS inflation (Inc/Dec sections) | Zeros more sub-threshold micro-motion before peak/RMS; large bump samples usually remain above 0.03 → **peaks less affected than baseline** |

**Expected effect on final eIRI:**

| Road class | Expected eIRI change | Mechanism |
|------------|------------------------|-----------|
| **Smooth baseline** (LCMS &lt; 2) | **Slight decrease** (~2–8% typical; depends on speed/mount) | Higher noise gate lowers RMS-driven floor |
| **Isolated spikes / defects** | **Moderate increase** (~5–15% on peak-dominated windows) | Higher α boosts peak term in `rawIRI` |
| **Sustained roughness (washboard)** | **Mixed** — α helps peaks within zones; β unchanged | Tune further with β only if needed |
| **Invalid windows** | No change | Speed gate / sample count unchanged |

**Combined intent:** Raise spike height toward LCMS without lifting the smooth floor as much as a global calibration-factor increase would.

**Formula with this tune (structure unchanged):**

```
rawIRI = (0.85 × peak + 0.50 × rms) × vehicleMultiplier
eIRI   = max(0, rawIRI × 1.00 − 0.0)
```

**Caveats:**

- Applies to **surveys started after** this Settings change (`SurveyManager.startSurvey()` loads prefs).
- **Not** stored in survey export metadata today — note α/noise in field notes until export logging exists (see metadata limitation above).
- **Reset IRI to Defaults** reverts to v2 shipped values (α=0.80, noise=0.02).
- **Tuning hypothesis** — pending confirmation on next E77 re-drive vs LCMS; no new validation workbook yet.

### 11.3 How each change class affects data

| Change | Primary effect on output |
|--------|--------------------------|
| Lower β (0.50 → 0.30) | Reduces sustained-roughness contribution |
| Raise noise (0.02 → 0.10) | Zeros more micro-motion; lowers smooth-road eIRI |
| Lower factor (1.00 → 0.80) | Scales all eIRI down ~20% |
| 1 s → 10 m windows | Different peak/RMS aggregation; spatial alignment with LCMS improves |
| `sqrt` → gravity projection | Removes orientation bias; changes baseline noise character |
| Revert v2 (Jul 7) | Combined **upward** pressure on eIRI vs. LCMS-tuned defaults |
| Raise α (0.80 → 0.85) | Higher eIRI on peak-dominated windows; modest effect on smooth baseline |
| Raise noise (0.02 → 0.03) | Slight lowering of smooth-road eIRI; peaks mostly preserved |

**Observed ECIL outcomes:**

| Observation | Likely cause |
|-------------|--------------|
| June 13 over/near LCMS (V01) | Original higher sensitivity (β=0.50, factor=1.00) |
| July 4 ~43% of LCMS (V02) | LCMS-tuned lower sensitivity + algorithm change |
| July 4 irregular spacing | Distance-window / export chainage behavior (see [README exact chainage](../README.md#exact-chainage-phase-2)) |

### 11.4 Identifying which profile a survey used

1. **Survey date before Jun 29, 2026** → Original profile (1 s windows, no post-scale formula)
2. **Survey date Jun 29 – Jul 6, 2026** on v1.3.1 build → LCMS defaults, unless sliders were changed manually
3. **App launch after Jul 7, 2026** with migration → v2 defaults auto-applied (`iri_defaults_version ≥ 2` in `survey_settings`)
4. **Workbook cross-check:**
   - Sheet names containing `13-06-2026` (V01) → June 13 / Original profile
   - Sections `E77.1_2`, `E77.3`, `E77.5` at ~42–50 km/h with ~0.55 avg app IRI (V02) → July 4 / LCMS profile
5. **Cannot determine from metadata alone** — consider logging app version + calibration prefs snapshot in future survey exports
6. **Surveys after Jul 7, 2026 with manual tune** → α=0.85, noise=0.03 in `survey_settings` (not inferable from export metadata; see [11.2G](#g-july-7-2026--ecil-post-v01-manual-tuning-085-noise003))

### 11.5 Profile vs. other references

Some docs and seeds list different values than the **current shipped mobile profile** (`IRI_DEFAULTS_VERSION = 2`):

| Parameter | Current mobile (v2) | LCMS v1.3.1 code defaults | README changelog v1.3.1 | Supabase `standard-v2` seed |
|-----------|---------------------|---------------------------|-------------------------|----------------------------|
| β | 0.50 | 0.30 | 0.30 | 0.30 |
| Noise threshold | 0.02 m/s² | 0.10 m/s² | 0.10 m/s² | 0.10 m/s² |
| Calibration factor | 1.00 | 0.80 | 0.80 | 0.80 |
| Gravity filter α | 0.85 | 0.90 | 0.90 | 0.90 |

When tuning against LCMS, treat **on-device `SettingsActivity` defaults** and your saved prefs as authoritative. The Supabase seed profile (`supabase/migrations/20250629100400_seed_standard_v2_profile.sql`) is a server-side reference; server-side reprocessing was later removed and does not affect mobile on-device eIRI.

---

## 12. Documentation drift (quick pointer)

For the full calibration timeline, ECIL field results (V01 June 13 and V02 July 4 workbooks in [docs/field_validation/](field_validation/)), and profile comparison table, see [Section 11](#11-calibration-history--field-validation). The README changelog v1.3.1 entry describes the **LCMS-tuned** profile (Jun 29), not the **current v2 revert** profile (Jul 7+).

---

## 13. Related documentation

- [README.md — IRI Calculation Algorithm](../README.md#iri-calculation-algorithm) — pipeline summary and exact chainage
- [docs/field_validation/](field_validation/) — ECIL comparison workbooks (V01 June 13, V02 July 4)
- [supabase/README.md](../supabase/README.md) — survey metadata and IRI export schema
- [Section 14 — Future tiered / adaptive calibration](#14-future-tiered--adaptive-calibration) — design concept if single-profile tuning is insufficient

---

## 14. Future — Tiered / adaptive calibration

> **Not implemented.** Pursue only after single-profile tuning (Sections 6–7, [11.2G](#g-july-7-2026--ecil-post-v01-manual-tuning-085-noise003)) fails to reconcile smooth, moderate-distress, and severe-distress LCMS alignment on re-validation.

This section documents a **potential future implementation** when adjusting global α, β, noise, factor, and offset (Sections 3 and 6) cannot simultaneously align eIRI with LCMS across all road classes. No code in the current app implements tiered calibration.

### 14.1 Why single-profile tuning may be insufficient

V01 field data ([`docs/field_validation/`](field_validation/)) shows **opposite errors** on the same calibration profile — not a uniform scale error:

**Three-tier error model (June 13 / Original profile):**

| Tier | LCMS-like range | V01 evidence | App ÷ LCMS | Error direction |
|------|-----------------|--------------|------------|-----------------|
| **T1 Smooth** | &lt; 2 | E77 main test smooth band (LCMS &lt; 2) | ~**102%** | Near match |
| **T2 Moderate distress** | ~2 – 3.5 | D86 DCW/DcW; E77 Inc/DcW section averages | **109–157%** | **Over-read** |
| **T3 Severe distress** | ≥ 3.5 / LCMS ≥ 4 spikes | D86 INC; E77 rough band | **39–62%** | **Under-read** |

**E77 band split** (main test, `E77_IRI_TEST_13-06-2026`):

| LCMS band | Segments | App ÷ LCMS |
|-----------|----------|------------|
| Smooth (&lt; 2) | 961 | ~102% |
| Fair (2–4) | 61 | ~61% |
| Rough (≥ 4) | 8 | ~39% |

**D86** (distressed network — see [11.2B](#b-june-13-2026--field-survey-v01)):

| Sheet | LCMS avg | App avg | App ÷ LCMS |
|-------|----------|---------|------------|
| `D86_IRI_INC_TEST_01_13-06-2026_` | 3.034 | 1.868 | **62%** |
| `D86_IRI_DCW_TEST_01_13-06-2026_` | 1.235 | 1.497 | **121%** |
| `D86_IRI_DcW_TEST_03_L3` | 1.673 | 1.946 | **116%** |

**Implication for single-profile tuning:**

| Action | Helps | Hurts |
|--------|-------|-------|
| Raise α or calibration factor | T3 severe spikes | T2 moderate (already over LCMS) |
| Raise noise threshold or baseline offset | T1/T2 smooth floor | T3 spike capture |
| Lower factor globally | T2 over-read | T3 under-read (worse) |

A **binary** smooth-vs-rough split is also insufficient: D86 moderate sections **over-read** while severe INC **under-reads** on the same route class.

### 14.2 What tiered / adaptive calibration is

**Tiered / adaptive calibration** classifies each distance window into a **roughness tier**, then applies a **tier-specific calibration profile** (at minimum different `calibrationFactor` and `baselineOffset`; optionally different α, β, and `noise_threshold`).

- **Same core pipeline** as Section 1: gravity projection, noise gate, 10 m windows, `peak` + `rms`, vehicle multiplier.
- **Only calibration gains change** per tier — not GPS, imaging, or window geometry.
- **Not** live LCMS fusion: tiers are inferred from the phone accelerometer signal (and optional rolling context), not from reference profilometry.

### 14.3 Current vs proposed pipeline

```mermaid
flowchart TD
    subgraph today [Today single profile]
        raw1[rawIRI] --> cal1["factor + offset"]
        cal1 --> e1[eIRI]
    end
    subgraph future [Proposed tiered]
        raw2[rawIRI] --> classify{classify tier}
        classify -->|T1| p1[T1 profile]
        classify -->|T2| p2[T2 profile]
        classify -->|T3| p3[T3 profile]
        p1 --> e2[eIRI]
        p2 --> e2
        p3 --> e2
    end
```

**Proposed insertion point** in `SurveyManager.java`:

1. `calculateRawWindowIri()` — unchanged peak/RMS math (or tier-specific α/β in full implementation).
2. **New:** `classifyRoughnessTier(rawIRI, peak, rms)` — returns T1 / T2 / T3.
3. `applyIriCalibration()` — uses tier-specific `factor` and `offset` (and optionally tier-specific noise applied earlier).

### 14.4 Three tiers — definitions and intent

| Tier | Name | Provisional trigger (design hypothesis) | V01 validation route | Calibration direction |
|------|------|----------------------------------------|----------------------|------------------------|
| **T1** | Smooth | `rawIRI` &lt; ~1.2 | E77 main smooth band | Trim floor: higher noise, higher offset, lower β |
| **T2** | Moderate distress | `rawIRI` ~1.2 – ~2.5 | D86 DCW, D86 DcW L3 | **Reduce** gain: lower factor, moderate noise |
| **T3** | Severe distress | `rawIRI` ≥ ~2.5 or spike-dominated | D86 INC, E77 rough band | **Increase** sensitivity: higher α, β, factor |

Thresholds are **starting hypotheses** for prototyping — they must be tuned against LCMS re-validation, not copied from V01 averages directly.

### 14.5 Classification strategies

| Strategy | Method | Pros | Cons |
|----------|--------|------|------|
| **1. Instantaneous rawIRI** | Tier from current window `rawIRI` only | Simple | Chicken-and-egg if calibration changes scale; dilutes spikes in mixed windows |
| **2. Peak / RMS ratio** | `spike_ratio = peak / (rms + ε)` | Separates pothole-like (high ratio) from washboard (high rms) | Speed and mount affect ratio |
| **3. Rolling context** | Median of last N windows + current peak | Reduces tier flicker at boundaries | Lag entering/leaving distress zones |
| **4. Hybrid (recommended)** | rawIRI + spike_ratio + **hysteresis** | Stable; handles D86 INC vs DCW split better | More parameters to tune |

**Hysteresis example:** enter T3 when `rawIRI` ≥ 2.8; exit T3 only when `rawIRI` &lt; 2.2 (avoids oscillation at boundaries).

**Optional boundary blending** (smoother trace, harder to tune):

```
eIRI = w × eIRI_T2 + (1 − w) × eIRI_T3
```

where `w` fades from 0 to 1 over 1–2 windows at a tier boundary.

### 14.6 Implementation styles

| Style | Scope | Effort | When to use |
|-------|-------|--------|-------------|
| **A. Post-scale only** | Tier selects `factor` + `offset` only; shared α, β, noise | Small | First prototype in `applyIriCalibration()` |
| **B. Full per-tier** | Tier selects α, β, noise, factor, offset | Large | If style A cannot reach validation targets |

**Example per-tier parameters** (*design placeholders — not field-tuned*):

| Parameter | T1 Smooth | T2 Moderate | T3 Severe | V01 intent |
|-----------|-----------|-------------|-----------|------------|
| Noise threshold | 0.04 | 0.03 | 0.02 | Trim T1 floor; preserve T3 transients |
| α | 0.75 | 0.80 | 0.90 | Boost T3 peak weight |
| β | 0.40 | 0.45 | 0.55 | Boost T3 sustained roughness |
| Calibration factor | 0.95 | **0.85** | **1.15** | Pull T2 down from ~121%; lift T3 from ~62% |
| Baseline offset | 0.05 | 0.03 | 0.0 | Lower T1/T2 floor without crushing T3 |

Shipped v2 defaults (α=0.80, noise=0.02, factor=1.00) remain the fallback when tiered mode is disabled.

### 14.7 What it looks like in practice

**IRI trace vs LCMS (expected after tuning):**

| Region | Before (single profile) | After (tiered, well-tuned) |
|--------|-------------------------|------------------------------|
| E77 smooth baseline | ~OK (~102%) | Stay ~0.95–1.05 |
| D86 DCW moderate | Grey **above** blue (~121%) | Pulled toward ~100% |
| D86 INC severe | Grey **below** blue (~62%) | Spikes taller; target &gt;75% of LCMS |
| E77 isolated spikes | Locations OK, amplitude low | T3 profile lifts peak-dominated windows |

Small steps at tier boundaries are possible unless blending is enabled.

**Export (`iri.jsonl`) — proposed fields** (not in current exports):

```json
{
  "chainage": 1250,
  "rawIRI": 1.82,
  "peak": 0.45,
  "rms": 0.12,
  "spikeRatio": 3.75,
  "tier": "T2",
  "calibrationFactor": 0.85,
  "baselineOffset": 0.03,
  "eIRI": 1.45,
  "valid": true
}
```

Today, survey exports do not store tier or per-window calibration (see Section 11 metadata limitation).

**Settings UI (conceptual):**

- Global: vehicle type, interval, speed limits (unchanged).
- **Tiered calibration** toggle (off by default).
- Expandable panels: **T1 Smooth**, **T2 Moderate**, **T3 Severe** (factor, offset; full style B adds α, β, noise per tier).
- **Thresholds:** T1/T2 boundary, T2/T3 boundary, hysteresis band.

### 14.8 Validation matrix

Validate **per tier**, not route average only (route averages hide mixed errors on E77 and D86):

| Section | Target tier | V01 app ÷ LCMS | Success target (re-validation) |
|---------|-------------|----------------|--------------------------------|
| E77 main smooth band | T1 | ~102% | 0.95 – 1.05 |
| D86 DCW | T2 | ~121% | 0.95 – 1.05 |
| D86 INC | T3 | ~62% | &gt; 0.75 (stretch: 0.85+) |
| E77 rough band (LCMS ≥ 4) | T3 | ~39% | &gt; 0.60 |

Use [V01 workbook](field_validation/Comparison%20File%20Roadroid,%20New%20Application%20and%20LCMS%20Results_V01.xlsx) as baseline; confirm on a **new** field workbook after implementation.

### 14.9 Risks and limitations

| Risk | Notes |
|------|-------|
| **Mis-classification** | Severe window labeled T2 stays under-read; log `tier` in export for debugging |
| **Boundary cliffs** | Hard tier switch causes steps in chainage trace; use hysteresis or blending |
| **Speed / mount** | High speed inflates RMS (Inc sections); tier thresholds may need speed awareness |
| **Physics ceiling** | Phone measures vehicle ride; LCMS measures surface profile — tiered calibration **improves** fit, does not guarantee parity |
| **Tuning complexity** | Three profiles + thresholds vs one slider set; document operational defaults carefully |
| **Invalid windows** | Tiered gain does not fix zero/near-zero windows (e.g. E77 DcW dip vs LCMS spike) — chainage, speed gate, and window alignment remain separate work |

### 14.10 Phased rollout (code touchpoints)

| Phase | Deliverable | Primary files |
|-------|-------------|---------------|
| **0** | Design doc (this section) | `docs/IRI_CALIBRATION_AND_SENSITIVITY.md` |
| **1** | Post-scale 3-tier in `applyIriCalibration()` | `SurveyManager.java` |
| **2** | Classifier + hysteresis | `SurveyManager.java` |
| **3** | Per-tier α/β/noise + Settings UI | `SettingsActivity.java`, `activity_settings.xml`, `strings.xml` |
| **4** | Export `tier` + calibration snapshot per window | `IriStreamWriter.java`, `SurveyPersistence.java` |

### 14.11 When to trigger implementation

Proceed to Phase 1 code only if **all** of the following are true:

- Jul 7 manual tune ([11.2G](#g-july-7-2026--ecil-post-v01-manual-tuning-085-noise003)) and subsequent v2 re-validation are complete.
- Section 6 workflow exhausted on **E77** (smooth + spikes) **and** **D86** (INC + DCW) at consistent survey speed (~75–80 km/h).
- Re-validation still shows **T2 over-read and T3 under-read** on the same build — the V01 three-tier pattern persists.
- Export analysis (`rawIRI` vs `eIRI` in `iri.jsonl`) confirms error is primarily in **post-calibration scaling**, not missing windows or `rawIRI` collapse.

Until then, prefer single-profile parameter tuning (lower risk, simpler operations).
