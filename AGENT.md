# AGENT.md — Celestial Sextant Project Log & Engineering Guide

This file tracks architecture decisions, completed work across sessions, key invariants, and verification conventions for the **Celestial Sextant** Android app (`applicationId = "com.aistudio.celestialsextant.mrxvkp"`, `namespace = "com.example"`).

> **Keep Up To Date:** Append a concise dated summary whenever major features, bug fixes, schema/rules updates, or UI changes are completed.

---

## Project Invariants & Guardrails
- **Language / UI:** Kotlin + Jetpack Compose (Material 3) with `MarineBridge` and `Night-Vision Red` themes. Always keep Night-Vision Red strictly red-spectrum.
- **Core Files:** Never modify `applicationId`, `signingConfigs`, `debug.keystore`, `app/build.gradle.kts` (externally managed snapshots may touch it), or remove `MAJOR_CAPABILITY_SERVER_SIDE_GEMINI_API` from `metadata.json`.
- **Accessibility:** Minimum `48.dp` touch target on all interactive controls and meaningful `contentDescription` / `testTag` annotations.
- **Database & Auth:** The app starts offline-first with a local logbook. Cloud Firestore sync is optional after Google Sign-In (`CredentialManager`). Anonymous auth is prohibited. Always keep `firestore.rules` `hasOnly(...)` allowlists in sync with `SightRecord` / `SightRepository` and deploy via `deploy_firebase`.
- **Code Style:** Clear, plain-English comments explaining non-obvious math/behavior, keep `HelpScreen.kt` synced with new settings and workflows, and keep README.md accurate.
- **Testing:** Never write Android instrumented (`androidTest`) tests; use local JVM / Robolectric unit tests via `./gradlew :app:testDebugUnitTest`.

---

## Completed Milestones (Chronological)

### 1. Fix Sight-Log Saving & Separation of Shot vs. Align Tabs
- Resolved sight-saving failure after 3-point alignment by ensuring `SightRepository` sanitization handles bounds cleanly and saves reliably with offline queueing.
- Separated the normal shooting workflow (**Sextant** tab) from sky alignment (**Align** tab) with dedicated navigation and clearer state isolation.

### 2. Rolling 1–3 Sight Average Within a 2-Minute Window
- Added `ThreeSightAverageHelper` (`SextantViewModel.kt`):
  - Every shot saves immediately to Firestore (offline-safe).
  - Shooting the same body, same limb, and same Fix Session within **2 minutes** of the previous shot atomically updates the saved entry with the running average (mean UTC epoch, mean `Ha`, spread, mean jitter, combined optical frames) up to **3 shots**.
  - A 4th shot, waiting `> 2 minutes`, switching target/limb/fix, or tapping `New sight` begins a new sight.
  - Added `3×` / `1×` toggle chip.

### 3. AR Label Toggle, Unobstructed Sighting & Large-Offset Alignment Recovery
- Added `AR` / `AR OFF` toggle to **both** the Sextant and Align tabs so star-finder labels never block the real star/limb during centering.
- Improved AR label placement to step cleanly outside the aiming circle and flip left near the screen edge.
- Added fallback messaging and tap shortcut to jump to **Align** when no body lies inside the aiming ring (e.g., if AR compass shift is `>10°`).
- Updated **Help** tab to document all new toggles and recovery controls, with clear plain-English code comments.

### 4. Dynamic 15 Brightest Sightable Objects (Strict Horizon & Daylight/Twilight Filter)
- Replaced cluttered full-catalog button grids in `BodyQuickPicker` with up to the **15 brightest objects currently above the horizon (`Hc > 0°`)**.
- Strictly removes any set Sun, unrisen Moon, and below-horizon stars from quick-pick buttons and startup auto-selection in both `SextantViewModel` and `AlignScreen`.
- Added daylight/twilight filtering:
  - **Night / Twilight (`Sun Hc <= 0°`):** Top 15 brightest risen bodies sorted by magnitude.
  - **Low Daylight (`Sun 0°..12°`):** Sun, risen Moon, and dawn/dusk Venus only.
  - **Bright Daylight (`Sun > 12°`):** Sun and risen Moon only.
- Added unit test `bodyQuickPickerShowsTop15BrightestAboveHorizonOnly`.

### 5. "Lifeboat-Grade" Accuracy Pipeline (Targeting 3–10' Repeatability Without External Hardware)
- **A–B–A 180° Roll-Flip Capture Protocol** (`LifeboatAccuracyPipeline.kt`, `SextantViewModel.kt`, `SextantReticleCanvas.kt`, `SextantCameraScreen.kt`):
  - Guided 3-shot bracket: Shot A (`0°` upright) → Shot B (`180°` upside-down portrait) → Shot A' (`0°` upright).
  - Un-clamped full `-180°..+180°` `opticalRollDeg` added to `BackCameraPose`, `PoseHistoryBuffer`, `BackCameraOrientationMath`, and `SensorTelemetry` so `180°` flips are never clamped to `±90°` and Optical Lock pinhole un-rotation remains accurate when inverted.
  - Linear drift-compensated interpolation to Shot B's UTC timestamp (`t_mid = t_B`), plus `delta_flip = (θA − θB) / 2` and `drift_AA = θA' − θA`.
  - On-screen roll-alignment ring cue (turns green when aligned inside tolerance), configurable bracket window (default `60 s`), countdown strip, and `Reset` button.
- **Burst Capture & Stillness Gating** (`LifeboatAccuracyPipeline.kt`, `SextantViewModel.kt`):
  - Default `18` samples (configurable `10–30`) over ~1 s synchronized to monotonic timestamps (`SensorEvent.timestamp` / Camera2 `SENSOR_TIMESTAMP`).
  - Rejects samples where `| |a| − 9.80665 | > threshold` (default `0.08 m/s²`) or `|ω| > threshold` (default `0.020 rad/s`).
  - Computes mean elevation and Bessel-corrected `sigma` (arcmin) from quiet samples; rejects and prompts re-shoot if `< 5` quiet samples survive.
- **Camera2 Optical Centering & Hardware Guardrails** (`DeviceCapabilityProbe.kt`, `SextantCameraScreen.kt`, `SextantReticleCanvas.kt`):
  - Startup capability probe checking `TYPE_ACCELEROMETER`, `TYPE_GYROSCOPE`, `TYPE_GRAVITY`, `TYPE_GAME_ROTATION_VECTOR`, `TYPE_ROTATION_VECTOR`, `TYPE_MAGNETIC_FIELD`, Camera2 hardware level, OIS support/disable capability, manual AF infinity, AE lock/ISO/exposure ranges, `LENS_INTRINSIC_CALIBRATION`, lens pose, distortion, and `SENSOR_INFO_TIMESTAMP_SOURCE`.
  - Tight **inner 5% center reticle** (`radius = minDim * 0.025f`) to minimize radial lens distortion.
  - `AE` / `AE LCK` toggle via `Camera2CameraControl` (`CONTROL_AE_LOCK`) and exposure compensation hook for filtered Sun sights, infinity AF lock, and OIS disable/warning badge (`OIS ON!`).
  - Explicit Sun/Moon limb pills (`LL +16'`, `UL −16'`, `CTR 0'`) without double-counting semidiameter.
- **Confidence Badges & Extended Sight Schema** (`SightRecord.kt`, `SightRepository.kt`, `SextantPreferencesRepository.kt`, `firestore.rules`, `FixAndLogScreen.kt`):
  - Tiered badges: **HIGH** (green), **MEDIUM** (amber), **LOW / RE-SHOOT** (red) (red-spectrum equivalents in Night-Vision Red mode).
  - Optional backward-compatible Firestore fields: `captureMode`, `confidenceTier`, `thetaADeg`, `thetaBDeg`, `thetaAPrimeDeg`, `deltaFlipArcMin`, `driftAAArcMin`, `sigmaArcMin`, `quietSamples`, `tMidEpochMs`.
  - Updated `firestore.rules` with `isValidOptionalAbaMetrics(data)` and extended `hasOnly` allowlists on both `create` and `update`.
- **3-Body Simultaneous Bias-Solve Hook** (`CelestialFixSolver.kt`, `SextantViewModel.kt`, `FixAndLogScreen.kt`):
  - `solveThreeBodyFix(sights, assumedLatDeg, assumedLonDeg, maxWindowSec = 180L)` solves 3×3 Gauss-Newton normal equations for `(ΔLat, ΔLon, Δb)` when 3+ sights span `<= 180 s` across wide azimuths.
  - Displayed in `ThreeBodyBiasCard` on `FixAndLogScreen`.
- **Developer / Backyard Benchmark Mode** (`DebugBenchmarkScreen.kt`, `CalibrateScreen.kt`, `MainActivity.kt`):
  - Launched from **Calibrate → Open Benchmark & Diagnostics**.
  - Includes 60 s flat-surface static drift test (stillness pass rate, tilt `σ`, drift), guided terrestrial A–B–A test (live `Δflip`, `drift_AA`, burst `σ`, `t_mid UTC`, confidence badge), and full SensorManager/Camera2 capability readout.
- **Documentation & Tests** (`HelpScreen.kt`, `README.md`, `AGENT.md`, `CelestialNavigationUnitTest.kt`):
  - Documented all A–B–A, stillness gate, inner 5% reticle, AE LCK, confidence badges, 3-body bias solve, and Backyard Benchmark features in `HelpScreen`, `README.md`, and `AGENT.md`.
  - Added 5 unit tests covering A–B–A roll-flip bias cancellation/drift/tiers/history, stillness gate rejection (`< 5`), un-clamped `180°` optical roll, 3-body bias solver recovery & rejections, and static drift evaluation.

---

## Key Architecture Notes
- **Startup Flow:** `MainActivity` → `AuthenticatedSextantShell` launches `DeviceCapabilityProbe.probe(app)` on `Dispatchers.IO` and feeds `SextantViewModel.setDeviceCapabilities(report)`.
- **Navigation:** 5 primary tabs (`SEXTANT`, `ALIGN`, `ALMANAC`, `FIX_LOG`, `CALIBRATE`) plus modal/back-handled `HelpScreen` and `DebugBenchmarkScreen` launched from `CalibrateScreen`.
- **Mode Chip Behavior (`SextantCameraScreen`):** Cycles `A–B–A` → `3×` → `1×` (toggled via `abaCaptureEnabled` in DataStore and `_threeSightAvgEnabled` in `SextantViewModel`).
- **Optical Lock + Shot B:** `computeAngularOffsetFromPinhole` uses `opticalRollDeg` (`-180..+180°`), never clamped `rollDeg`, preventing sign inversion while flipped upside down.
- **Data Persistence:** User preferences in DataStore (`sextant_calibration`); user sights & fix sessions in Cloud Firestore under `/users/{uid}/sights` and `/users/{uid}/fixes`.

### 6. Automatic Optical Lock (Manual Lock Toggle Removed)
- Removed manual `LOCK` / `LOCK OFF` toggle pills from both `SextantCameraScreen` (`hud_optical_lock_toggle`) and `AlignScreen` (`align_lock_toggle`).
- Defaulted `OpticalLockState.enabled = true`, initialized `_opticalLockState` enabled in `SextantViewModel`, removed `toggleOpticalLock()` and `onToggleOpticalLock` callbacks from `MainActivity`, `SextantCameraScreen`, and `AlignScreen`, and bound `CameraXPreviewLayer` with `opticalLockEnabled = true`.
- Updated `HelpScreen.kt` and `README.md` to explain automatic lock: bring the object into the reticle, tap Shoot, and the app handles tracking, stillness gating, and IMU fallback automatically.

### 7. Automatic 3-Reading Reticle Average (Manual 3-Shot Process Removed)
- Replaced the manual 3-click / 2-minute rolling average workflow (`pending_avg_clear_bar`, `New sight` button, `toggleThreeSightAverage`, `clearPendingAverage`, `_pendingAvgSamples`, `pendingAvgDocId`, `pendingAvgFixId`) with automatic 3-reading reticle capture inside `SextantViewModel.captureDampedSight`.
- Clicking **Shoot** once in `Auto 3×` mode now runs 3 consecutive reticle readings automatically (preferring automatic Optical Lock frames and falling back smoothly to unlagged fused sensors), averages them with `ThreeSightAverageHelper.average(...)`, logs spread and `sigmaArcMin`, and saves a single finished `SightRecord`.
- Simplified the mode toggle chip on `SextantCameraScreen` to `A–B–A` vs `Auto 3×`, and updated `HelpScreen.kt` and `README.md`.

### 8. Automatic 3-Reading Average on Each A–B–A 180° Flip Phase
- Added `readingCount` and `spreadArcMin` (with backward-compatible defaults) to `BurstEvaluationResult` and `LifeboatAccuracyMath.averageBurstEvaluations(...)` in `LifeboatAccuracyPipeline.kt`. Uses `max(RMS inner burst σ, inter-reading σ)` so scatter across the 3 readings is faithfully reflected in `σ` and confidence tiers, and fails fast if any reading fails the stillness gate.
- Added `SextantViewModel.runThreeReadingStillnessBurst(...)` and extended `runStillnessGatedBurst(...)` with optional `readingIndex` / `totalReadings` progress scaling (`0% → 100%` across all 3 readings).
- Wired `runThreeReadingStillnessBurst` into both `SextantViewModel.captureAbaStep` (for Shot A, Shot B, and Shot A') and `DebugBenchmarkScreen` (`MainActivity.kt` `onSampleBurst`).
- Updated UI copy (`SextantCameraScreen`, `DebugBenchmarkScreen`), `HelpScreen.kt`, `README.md`, and added unit test coverage in `CelestialNavigationUnitTest.kt`.

### 9. 2-Point (`A–B`) and 3-Point (`A–B–A`) Flip Averaging Logged to Selected Fix
- Added `abaFlipPoints` (`2` or `3`, default `3`) persisted via DataStore (`KEY_ABA_FLIP_POINTS`) in `SextantPreferencesRepository.kt`.
- Added `AbReductionResult` and `LifeboatAccuracyMath.reduceAbSequence(...)` in `LifeboatAccuracyPipeline.kt` (cancels perpendicular bias & boresight offset via `(θA + θB) / 2`, reports `Δflip`, scores up to `MEDIUM` because no `A'` drift check exists).
- Updated `SextantViewModel.captureAbaStep(...)` to lock `targetPoints` on Shot A; when in 2-point `A–B` mode, finishing Shot B averages A & B and logs the `SightRecord` (`captureMode = "ABA"`, `thetaAPrimeDeg = null`, `driftAAArcMin = null`) straight into `activeFixState.selectedFixId` (matching existing deployed Firestore rules without schema changes).
- Updated `SextantCameraScreen` to show `→ <activeFixName>` in the guardrail strip, display `(1/2)`/`(2/2)` or `(1/3)`/`(2/3)`/`(3/3)`, and cycle `A–B 2pt` → `A–B–A 3pt` → `Auto 3×` on the mode chip (`MainActivity.kt`).
- Added a `2-Point A–B` / `3-Point A–B–A` segmented button in `CalibrateScreen.kt`, added `A–B 2-PT` diagnostics display in `FixAndLogScreen.kt`, updated `HelpScreen.kt` / `README.md`, and added a unit test in `CelestialNavigationUnitTest.kt`.

### 10. A–B–A Standard (A–B Alternate) & Auto-Dismissing Flip/Right Pop-Up Notices
- Set `A–B–A` (3-point) first as standard and `A–B` (2-point) as alternate in both `CalibrateScreen.kt` (`A–B–A (Std)` / `A–B (Alt)`) and the viewfinder mode chip cycle (`A–B–A 3pt` → `A–B 2pt` → `Auto 3×` in `MainActivity.kt`).
- Added `pendingRollPrompt: AbaStep?` to `AbaSequenceUiState` and `SextantViewModel.dismissRollPrompt(autoDetected)`.
- Triggered `AbaRollFlipPromptDialog` in `SextantCameraScreen.kt` immediately after Shot A (flip 180°) and after Shot B in A–B–A mode (right phone upright 0°), displaying live roll angle and degrees remaining.
- Dialog stays visible until the user taps **Close** (`aba_roll_prompt_dismiss`) or `LifeboatAccuracyMath.isRollAligned(...)` detects the target orientation automatically via `LaunchedEffect`.
- Updated `HelpScreen.kt` and `README.md`.

### 11. Fixed Upside-Down 180° Reticle, Degree Bars, Stability Check, and Portrait Lock
- Added `BackCameraOrientationMath.portraitLevelErrorDeg(opticalRollDeg)` (`min(|w|, ||w| - 180°|)`) so both upright (`0°`) and inverted (`±180°`) portrait count as level.
- Added circularly smoothed `trackingOpticalRollDeg` (`-180°..+180°`) to `SensorTelemetry` and `SextantSensorEngine` (plus fallback gyro integration for `fusedOpticalRollDeg`), eliminating the `±90°` clamp that turned the degree bars and AR star labels sideways when flipped upside-down.
- Updated `SextantSensorEngine.isStable` and `SextantReticleCanvas` `rollAlert` to use `portraitLevelErrorDeg`, and passed `trackingOpticalRollDeg` from both `SextantCameraScreen` and `AlignScreen`.
- Added `android:screenOrientation="portrait"` to `MainActivity` in `AndroidManifest.xml` so Android Auto-Rotate never rotates the UI sideways or recreates the Activity mid-flip.
- Added unit test assertions for `portraitLevelErrorDeg` in `CelestialNavigationUnitTest.kt`.

### 12. Right-Side-Up Inverted Display, AR Labels, and In-Window Roll Prompt
- Added `BackCameraOrientationMath.updateInvertedPortraitState(opticalRollDeg, currentlyInverted)` with `120°`/`60°` hysteresis so flipping upside-down rotates cleanly without flickering near `90°`.
- Applied `Modifier.graphicsLayer { rotationZ = if (isCameraTab && isPhoneInverted) 180f else 0f }` to the root `BoxWithConstraints` in `MainActivity.kt` while on `SEXTANT` or `ALIGN` tabs so camera sky, horizon/degree bars, AR star labels, off-screen arrows, controls, snackbar, and navigation bar all read right-side up and remain aligned with the physical sky when held upside-down (while keeping `android:screenOrientation="portrait"` so the Activity and CameraX coordinate frame never restart).
- Converted `AbaRollFlipPromptDialog` in `SextantCameraScreen.kt` from a separate `AlertDialog` window into an in-window overlay scrim + card so it flips seamlessly with the rest of the display.
- Updated `HelpScreen.kt`, `README.md`, and unit tests in `CelestialNavigationUnitTest.kt`.

### 13. Always-on diagnostic logger and offline analysis
- Added fail-silent session logging (`com.example.diagnostics`) with no settings toggle. Files live in app-specific `diagnostics/` storage (adb-reachable without root), rotate to 10 sessions / 20 MB, and write off the main thread.
- Hooked `SextantSensorEngine`, `PhoneLocationTracker`, `CameraXPreviewLayer`, `BurstCaptureUseCase`, and `SextantViewModel` for downsampled sensor summaries, camera clock/pose misses, GPS quality, burst stillness, and per-sight corrections.
- Single UI action: **Calibrate → Export diagnostics** via FileProvider share sheet. Offline report: `tools/diagnostics/analyze_sextant_log.py`.

### 14. Sextant simplification (no switches)
- Removed Guide, Help chapter chips, Debug Benchmark, Lunars, USNO/IMCCE selectors, micrometer trim, manual almanac worksheet, and the Farley worksheet expander. Star Map stays, with its Almanac section and camera entry.
- Capture is always 3-point A–B–A. Sea state, damping, night mode, AR labels, AE lock, closest-body proposal, GPS assumed position, and GPS clock correction are automatic.
- Camera Sun/Moon sights reduce as CENTER to match Optical Lock's centroid. Hand-logged sights keep an explicit limb.
- App starts offline-first. Calibrate keeps index error, assumed position / clock error when GPS is absent, Help, and Export diagnostics.
- San Francisco is no longer a silent default DR.





