# Celestial Sextant diagnostics

The app always records a compact diagnostic log for each process session. There is no logging toggle. GPS positions stay in app-private storage until you export them.

## Where the files live

On a normal phone the current session is written under the app-specific external files directory:

```text
/sdcard/Android/data/com.aistudio.celestialsextant.mrxvkp/files/diagnostics/
```

Each session is one JSON Lines file, gzipped when the session ends:

```text
session_YYYYMMDDTHHMMSSZ.jsonl      # active session
session_YYYYMMDDTHHMMSSZ.jsonl.gz   # finished session
```

If external app storage is unavailable, the same folder name is used under internal `files/diagnostics/`.

Storage is capped at the last **10 sessions** or **20 MB**, whichever is smaller. A single session also stops writing high-rate summaries after about **2 MB**, while sight, fallback, and crash lines can still be recorded.

## Export from the phone

1. Open **Calibrate**.
2. Tap **Export diagnostics**.
3. Share the zip with the Android share sheet.

## Pull with adb (no root)

```bash
adb pull /sdcard/Android/data/com.aistudio.celestialsextant.mrxvkp/files/diagnostics/ ./sextant-diagnostics/
```

Live logcat tags:

```bash
adb logcat -s SextantSensor SextantCamera SextantFix SextantDiag
```

## Analyze offline

Python 3, standard library only. matplotlib is optional and only used for a small plot.

```bash
python3 tools/diagnostics/analyze_sextant_log.py ./sextant-diagnostics/
python3 tools/diagnostics/analyze_sextant_log.py session_20260101T120000Z.jsonl.gz -o report.txt
python3 tools/diagnostics/analyze_sextant_log.py sextant_diagnostics_*.zip
```

The report covers:

- device, sensors, camera timestamp source, FOV, calibration
- still-window sensor noise and drift
- magnetic field sanity (typical Earth field ~25–65 µT)
- camera clock offset stability, pose misses, Optical Lock confidence
- GPS accuracy, satellite count, GPS vs system clock
- per-sight Δflip / drift / σ and a likely-cause label (hardware, software, environment)
- fallback counts
- software consistency: recorded Ha/Ho versus raw samples and logged corrections

## What is logged

- Session header: device, Android, app version, sensors (vendor, resolution, max rate, power), camera timestamp source, FOV, sea-state, trim, index error, azimuth bias
- ~14 Hz summaries: accel magnitude vs g, gyro norm, pitch/roll, fused vs damped altitude, magnetometer µT, compass accuracy, declination and whether it came from GPS or the saved position
- GPS accuracy, satellites, GPS time minus system clock
- Camera frame vs sensor timestamps, clock-offset tracker mode and re-locks, pose-lookup misses, Optical Lock confidence, rejected frames
- Each sight: body, limb, mode, sea-state, burst samples with stillness pass/fail, A/B/A′, Δflip, A–A′ drift, σ, trim/index/dip/refraction/SD/parallax, Hc, Zn, intercept, confidence, UTC source
- Fallbacks, default/saved position instead of GPS, caught exceptions, uncaught crashes, pipeline timings
