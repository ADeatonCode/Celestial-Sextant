# Celestial Sextant

An Android celestial navigation and digital optical sextant app built with **Kotlin**, **Jetpack Compose (Material 3)**, **CameraX / Camera2 Interop**, **SensorManager (9-DOF IMU)**, **DataStore**, and **Firebase Authentication / Cloud Firestore**.

> **Training & Companion Notice:** Celestial Sextant is an educational and sight-reduction aid. Always verify offshore navigation with certified marine sextants, official nautical almanacs, and approved charts. Never look directly at the Sun without a certified ISO 12312-2 or Shade 14 solar filter.

---

## Key Features

### 1. Lifeboat-Grade Accuracy Pipeline
Targets 3–10 arcminute repeatability without external hardware using four coordinated mechanisms:
- **3-Point `A–B–A` (Standard) & 2-Point `A–B` (Alternate) Roll-Flip Protocol:** `A–B–A 3pt` is the default standard mode; toggle the viewfinder mode chip to switch to **`A–B 2pt`** (alternate) or **`Auto 3×`** (also selectable in **Calibrate**). After Shot A finishes, an in-window prompt instructs you to flip the phone `180°` and stays open until you tap **Close** or the `180°` flip is detected; after Shot B in `A–B–A` mode, the same prompt asks you to right the phone upright (`0°`). When held upside-down, the camera view, horizon/degree bars, AR star labels, controls, navigation bar, and prompt card automatically flip right-side up (with hysteresis so sideways tilts never flicker). Every flip phase automatically takes and averages 3 consecutive stillness-gated reticle readings on one tap, then logs directly into your currently selected **Fix**:
  - **3-Point `A–B–A` (Standard):** **Shot A** (`0°`) → **Shot B** (`180°`) → **Shot A'** (`0°`), linearly interpolating `A` and `A'` to Shot B's UTC timestamp (`t_mid = t_B`) and averaging with `B`.
  - **2-Point `A–B` (Alternate):** **Shot A** (`0°`) → **Shot B** (`180°`), averaged as `(θA + θB) / 2` to cancel perpendicular accelerometer bias and camera-to-IMU boresight offset (scored up to `MEDIUM` since there is no return `A'` drift check).
  - Reports diagnostic `Δflip = (θA − θB) / 2` (and `drift_AA = θA' − θA` for 3-point).
- **Burst Capture & Stillness Gating:** Each of the 3 automatic readings per phase records a ~1-second burst (default 18 samples, configurable 10–30) synchronized with hardware monotonic timestamps (`SensorEvent.timestamp` / Camera2 `SENSOR_TIMESTAMP`). Samples where `| |a| − 9.80665 | > threshold` (default `0.08 m/s²`) or `|ω| > threshold` (default `0.020 rad/s`) are discarded. Bursts with fewer than 5 quiet samples fail fast with a re-shoot prompt. Combined `σ` uses `max(RMS inner σ, inter-reading σ)` so scatter across the 3 readings is never hidden.
- **Camera2 Optical Centering & Hardware Guardrails:**
  - Infinity focus lock, Auto-Exposure Lock (`AE LCK`) for filtered Sun sights, and OIS disable/warning flag when supported.
  - Tight **inner 5% center reticle** circle to minimize lens radial distortion.
  - Explicit Sun/Moon **Lower Limb (`LL`), Center (`CTR`), and Upper Limb (`UL`)** selector without double-counting semidiameter.
  - Startup hardware capability probe (`TYPE_ACCELEROMETER`, `TYPE_GYROSCOPE`, `TYPE_GRAVITY`, Camera2 hardware level, OIS, AF infinity, AE/ISO/exposure ranges, `LENS_INTRINSIC_CALIBRATION`, lens pose, distortion, and timestamp source).
- **Tiered Confidence Badges & Diagnostics:** Every saved sight records a badge and optional A–B–A telemetry alongside `Ho`:
  - **HIGH (Green):** Complete quiet A–B–A, `σ < 3'`, `|drift_AA| < 5'`, and consistent `Δflip`.
  - **MEDIUM (Amber):** Complete A–B–A with `σ 3'–10'`, moderate drift (`5'–10'`), or `Δflip` shift.
  - **LOW / RE-SHOOT (Red):** Failed stillness gate, `|drift_AA| > 10'`, exceeded time window, or single-shot fallback.

### 2. Smart Viewfinder & Sky Filtering
- **AR / AR OFF Toggle:** Both the **Sextant** and **Align** tabs allow hiding AR overlays anytime so star/limb sighting is unobstructed.
- **15 Brightest Sightable Objects:** Dynamically shows up to the 15 brightest celestial objects strictly above the horizon (`Hc > 0°`):
  - **Night / Twilight:** Up to 15 brightest risen objects (sorted brightest first).
  - **Low Daylight (Sun `0°–12°`):** Sun, risen Moon, and dawn/dusk Venus only.
  - **Bright Daylight (Sun `>12°`):** Sun and risen Moon only.
- **Automatic 3× Reticle Averaging (`Auto 3×`):** When A–B–A is toggled off, a single tap on **Shoot** automatically takes 3 consecutive reticle readings (using automatic Optical Lock frames or falling back to damped sensors), averages them, and saves one finished sight immediately—no manual 3-click sequence required.
- **Automatic Optical Star Lock:** Always active with no toggle required—bring any bright star or planet inside the reticle and tap Shoot. Sub-pixel bright-centroid tracking uses un-clamped full `-180°..+180°` `opticalRollDeg` compensation so Shot B (`180°` flipped) stays accurate, and falls back smoothly to damped IMU sensors when no bright point is present.
- **Adaptive Damping (`τ`) & Micrometer Trim:** Tracks fast while panning (`SLEW FAST`) and smoothly locks damping when holding steady (`DAMP LOCK`).
- **Red Bridge Night-Vision Mode:** Converts UI, reticles, diagrams, and confidence badges to deep marine red spectrum.

### 3. Dedicated Sky Alignment (`Align` Tab)
- Supports **3-Body** (constant IE + North/East tilt plane + AR compass shift + pairwise sky separation checks), **2-Body** (verify tilt or 1D chord tilt), and **1-Body** (trim IE or fresh IE) alignment.
- Includes `Zero AR`, `Clear`, `Reset`, and large-shift warnings (`|AR| > 12°` or `|IE| > 120'`).

### 4. Offline 64-Body Nautical Almanac & Sight Reduction
- Computes **USNO (UTC)** and **IMCCE (UT)** ephemerides offline for the Sun, Moon, Venus, Mars, Jupiter, Saturn, Polaris, and all 57 official Navigational Stars (`#1 Alpheratz` to `#57 Markab`).
- Built-in gravity artificial horizon (`Dip = 0'`), atmospheric refraction (`Ro × f`) adjusted for observer elevation above sea level, oblate-Earth parallax-in-altitude (`PA`), and augmented lunar semi-diameter (`SD`).

### 5. Farley "Teacup" Fix, 3-Body Bias Solve & Cloud Logbook (`Fix & Log` Tab)
- Unlimited named **Fix Sessions** synced via Cloud Firestore (Google Sign-In via Jetpack Credential Manager) with offline queueing.
- **Marcq St-Hilaire LOPs** and **Farley Least-Squares Running Fix** (stationary or underway with True Course and Speed).
- **3-Body Simultaneous Bias-Solve Hook (`solveThreeBodyFix`):** When 3+ sights are captured within 180 seconds across wide azimuths, runs a 3×3 linearized least-squares solve for `(ΔLat, ΔLon, Δb)` where `Δb` absorbs residual constant elevation bias remaining after the 180° flip.
- **Manual Almanac Worksheet:** Enter paper-almanac `GHA`, `SHA`, `Dec`, `v`, and `d` corrections per sight.
- **Reassign Body:** Change a saved sight's celestial body without double-applying Index Error.

### 6. Developer / Backyard Benchmark Mode
Accessible via **Calibrate → Open Benchmark & Diagnostics**:
1. **60-Second Flat-Surface Static Drift Test:** Logs stillness pass rate, tilt `σ`, elevation drift, mean `|Δa|`, and mean `|ω|`.
2. **Terrestrial A–B–A Target Test:** Guided indoor/backyard 0° → 180° → 0° test displaying live `Δflip`, `drift_AA`, burst `σ`, `t_mid` UTC, and confidence badge.
3. **SensorManager & Camera2 Capability Readout:** Full hardware inspection for IMU rates/vendors and Camera2 capabilities.

### 7. Illustrated Field Manual (`Help` Tab)
Opened from **Calibrate**, covering Quick Start, Viewfinder HUD, A–B–A roll-flip & stillness gates, Sky Alignment, `Ha → Ho` equations, 64-body Almanac, Farley Fix & 3-Body Bias Solve, confidence badges, solar filter safety, Backyard Benchmark mode, and a complete navigator's glossary.

### 8. Always-on diagnostics
Each app session writes a compact JSON Lines log (sensor summaries, camera timing, GPS quality, and per-sight corrections) under app-specific storage. There is no logging switch. Export from **Calibrate → Export diagnostics**, or pull without root:

```bash
adb pull /sdcard/Android/data/com.aistudio.celestialsextant.mrxvkp/files/diagnostics/
python3 tools/diagnostics/analyze_sextant_log.py ./diagnostics/
```

See `tools/diagnostics/README.md` for the report contents and storage limits (last 10 sessions or 20 MB).

---

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                           # Navigation shell, startup capability probe, Help & Debug routes
├── almanac/
│   ├── AlmanacEngine.kt                      # Offline 64-body ephemeris & Ha -> Ho reduction math
│   └── AlmanacModels.kt                      # CelestialBody, ObservedLimb, EphemerisData, AlmanacStandard
├── auth/
│   ├── AuthScreen.kt                         # Google Sign-In UI
│   └── GoogleSignInHelper.kt                 # Credential Manager integration
├── data/
│   ├── SightRecord.kt                        # Sight data model + optional A-B-A diagnostic fields
│   ├── FixSessionRecord.kt                   # Named Fix Session folder model
│   ├── SightRepository.kt                    # Firestore CRUD with sanitization & validation
│   ├── SextantPreferencesRepository.kt       # DataStore preferences (calibration + A-B-A/stillness config)
│   └── FirestoreErrorHandler.kt              # User-friendly Firestore error mapping
├── navigation/
│   ├── CelestialFixSolver.kt                 # Marcq St-Hilaire, Farley running fix, & 3-body bias solver
│   └── ManualAlmanacWorksheet.kt             # Paper-almanac worksheet math & compact encoding
├── sensors/
│   ├── LifeboatAccuracyPipeline.kt           # A-B-A roll-flip math, stillness gate, confidence tiers, static test
│   ├── DeviceCapabilityProbe.kt              # SensorManager & Camera2 startup capability probe
│   ├── SextantSensorEngine.kt                # 9-DOF sensor fusion, un-clamped opticalRollDeg, pose buffer
│   ├── OpticalTargetTracker.kt               # Sub-pixel centroid lock & pinhole un-rotation
│   ├── ThreeStarAlignSolver.kt               # 1/2/3-body sky alignment & horizon tilt plane solver
│   └── PhoneLocationTracker.kt               # Fused GPS location & elevation tracker
├── diagnostics/                              # Always-on session logger, rotation, FileProvider export
└── ui/
    ├── SextantCameraScreen.kt                # Live viewfinder, inner 5% reticle, A-B-A strip, AE LCK
    ├── AlignScreen.kt                        # Dedicated 1/2/3-body sky alignment camera screen
    ├── AlmanacScreen.kt                      # 64-body offline Almanac browser & filter
    ├── FixAndLogScreen.kt                    # Plotting sheet, Farley fix, 3-body card, confidence badges
    ├── CalibrateScreen.kt                    # Sensor/refraction/A-B-A settings + Help, Debug, Export diagnostics
    ├── DebugBenchmarkScreen.kt               # Backyard static drift, terrestrial A-B-A, & capability screen
    ├── HelpScreen.kt                         # Illustrated in-app field manual
    ├── SextantViewModel.kt                   # Shared reactive state, A-B-A workflow, burst capture, rolling avg
    ├── components/                           # Reticle canvas, BodyQuickPicker, plotting sheet, dialogs
    └── theme/                                # MarineBridge & Night-Vision Red M3 themes
```

---

## Testing & Verification

- **Compile:** `./gradlew assembleDebug` (or `compile_applet`)
- **Unit Tests:** `./gradlew :app:testDebugUnitTest`
  - Covers USNO/IMCCE ephemeris & worked examples, `Ha → Ho` equations, Farley stationary/running fixes, 3-body simultaneous bias solve, 1/2/3-body alignment solvers, optical centroid tracking & pinhole math, rolling 3× average rules, horizon/daylight Top-15 picker filtering, A–B–A roll-flip bias cancellation, stillness gating, 360° un-clamped optical roll, static drift evaluation, and Firestore sanitization.
- **Security Rules:** Defined in `firestore.rules` (strict per-user owner-only access with allowlisted optional A–B–A fields) and deployed via Firebase.

---

## Firestore Security Notes

All user sights live under `/users/{userId}/sights/{sightId}` and fix sessions under `/users/{userId}/fixes/{fixId}`. Both `create` and `update` rules enforce strict `hasOnly(...)` field allowlists, type/range bounds, and `request.auth.uid == userId`. Optional A–B–A diagnostic keys (`captureMode`, `confidenceTier`, `thetaADeg`, `thetaBDeg`, `thetaAPrimeDeg`, `deltaFlipArcMin`, `driftAAArcMin`, `sigmaArcMin`, `quietSamples`, `tMidEpochMs`) are validated by `isValidOptionalAbaMetrics(data)`.
