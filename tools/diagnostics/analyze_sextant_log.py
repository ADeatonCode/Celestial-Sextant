#!/usr/bin/env python3
"""Offline one-page analysis of Celestial Sextant diagnostic session logs.

Reads one or more exported .jsonl / .jsonl.gz files (or a directory / zip of them)
and prints a hardware-vs-software diagnostic report.

Standard library only. matplotlib is used for optional plots when installed.
"""

from __future__ import annotations

import argparse
import gzip
import json
import math
import os
import statistics
import sys
import zipfile
from collections import Counter, defaultdict
from typing import Any, Dict, Iterable, List, Optional, Tuple


EARTH_FIELD_MIN_UT = 25.0
EARTH_FIELD_MAX_UT = 65.0


def open_text(path: str):
    if path.endswith(".gz"):
        return gzip.open(path, "rt", encoding="utf-8", errors="replace")
    return open(path, "rt", encoding="utf-8", errors="replace")


def iter_records(path: str) -> Iterable[Dict[str, Any]]:
    with open_text(path) as fh:
        for line_no, line in enumerate(fh, 1):
            line = line.strip()
            if not line:
                continue
            try:
                rec = json.loads(line)
            except json.JSONDecodeError:
                yield {"t": "parse_error", "path": path, "line": line_no}
                continue
            if isinstance(rec, dict):
                rec["_src"] = os.path.basename(path)
                yield rec


def collect_input_files(paths: List[str]) -> List[str]:
    files: List[str] = []
    for raw in paths:
        if os.path.isdir(raw):
            for name in sorted(os.listdir(raw)):
                if name.endswith(".jsonl") or name.endswith(".jsonl.gz"):
                    files.append(os.path.join(raw, name))
        elif raw.endswith(".zip"):
            extract_dir = raw + "_extracted"
            os.makedirs(extract_dir, exist_ok=True)
            with zipfile.ZipFile(raw) as zf:
                zf.extractall(extract_dir)
            files.extend(collect_input_files([extract_dir]))
        elif os.path.isfile(raw):
            files.append(raw)
        else:
            print(f"warning: not found: {raw}", file=sys.stderr)
    return files


def nested_mean(rec: Dict[str, Any], key: str) -> Optional[float]:
    val = rec.get(key)
    if isinstance(val, dict):
        mean = val.get("mean")
        return float(mean) if isinstance(mean, (int, float)) else None
    if isinstance(val, (int, float)):
        return float(val)
    return None


def nested_std(rec: Dict[str, Any], key: str) -> Optional[float]:
    val = rec.get(key)
    if isinstance(val, dict):
        std = val.get("std")
        return float(std) if isinstance(std, (int, float)) else None
    return None


def finite(values: Iterable[Optional[float]]) -> List[float]:
    out = []
    for v in values:
        if v is None:
            continue
        try:
            fv = float(v)
        except (TypeError, ValueError):
            continue
        if math.isfinite(fv):
            out.append(fv)
    return out


def mean_or_none(values: List[float]) -> Optional[float]:
    return statistics.fmean(values) if values else None


def std_or_none(values: List[float]) -> Optional[float]:
    if len(values) < 2:
        return 0.0 if values else None
    return statistics.stdev(values)


def fmt(value: Optional[float], digits: int = 3, suffix: str = "") -> str:
    if value is None or not math.isfinite(value):
        return "—"
    return f"{value:.{digits}f}{suffix}"


def load_sessions(files: List[str]) -> Dict[str, List[Dict[str, Any]]]:
    sessions: Dict[str, List[Dict[str, Any]]] = defaultdict(list)
    for path in files:
        for rec in iter_records(path):
            sessions[path].append(rec)
    return sessions


def header_of(records: List[Dict[str, Any]]) -> Dict[str, Any]:
    headers = [r for r in records if r.get("t") == "header"]
    rich = [h for h in headers if not h.get("bootstrap")]
    return (rich or headers or [{}])[-1]


def still_windows(sensors: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    still = []
    for rec in sensors:
        gyro = nested_mean(rec, "gyroNorm")
        accel_std = nested_std(rec, "accelMag")
        if gyro is None:
            continue
        if gyro <= 0.03 and (accel_std is None or accel_std <= 0.08):
            still.append(rec)
    return still


def reconstruct_ho(sight: Dict[str, Any]) -> Optional[float]:
    raw = sight.get("rawHsDeg")
    if not isinstance(raw, (int, float)):
        return None
    index = sight.get("indexErrorArcMin") or 0.0
    dip = sight.get("dipArcMin") or 0.0
    ha = float(raw) + (float(index) + float(dip)) / 60.0
    refraction = sight.get("refractionArcMin") or 0.0
    sd = sight.get("semiDiameterArcMin") or 0.0
    parallax = sight.get("parallaxArcMin") or 0.0
    return ha + (float(refraction) + float(sd) + float(parallax)) / 60.0


def classify_sight(
    sight: Dict[str, Any],
    mag_mean: Optional[float],
    gps_acc: Optional[float],
    clock_offsets: List[int],
    still_pitch_std: Optional[float],
) -> Tuple[str, str]:
    reasons = []
    klass = "software"
    delta = sight.get("deltaFlipArcMin")
    drift = sight.get("driftAAArcMin")
    sigma = sight.get("sigmaArcMin")
    samples = sight.get("burstSamples") or []
    quiet = [s for s in samples if s.get("quiet")]
    if samples and len(quiet) < max(5, int(0.3 * len(samples))):
        klass = "environment"
        reasons.append("stillness gate rejected most burst samples")
    if isinstance(sigma, (int, float)) and sigma > 10:
        klass = "hardware" if klass != "environment" else klass
        reasons.append(f"high burst sigma {sigma:.1f}'")
    if isinstance(delta, (int, float)) and abs(delta) > 15:
        klass = "hardware"
        reasons.append(f"large Δflip {delta:+.1f}' (boresight / accel bias)")
    if isinstance(drift, (int, float)) and abs(drift) > 10:
        klass = "hardware"
        reasons.append(f"A–A' drift {drift:+.1f}' (gyro/rotation-vector drift)")
    if mag_mean is not None and (mag_mean < EARTH_FIELD_MIN_UT or mag_mean > EARTH_FIELD_MAX_UT):
        klass = "environment"
        reasons.append(f"magnetic field {mag_mean:.1f} µT outside 25–65 µT")
    if gps_acc is not None and gps_acc > 25:
        reasons.append(f"GPS accuracy {gps_acc:.0f} m")
        if klass == "software":
            klass = "environment"
    if clock_offsets and abs(statistics.median(clock_offsets)) > 1500:
        klass = "hardware"
        reasons.append("GPS vs system clock offset > 1.5 s")
    if still_pitch_std is not None and still_pitch_std > 0.08:
        klass = "hardware"
        reasons.append(f"still pitch noise {still_pitch_std:.3f}°")

    recorded_ho = sight.get("hoDeg")
    expected = reconstruct_ho(sight)
    if isinstance(recorded_ho, (int, float)) and expected is not None:
        err_arcmin = abs(float(recorded_ho) - expected) * 60.0
        if err_arcmin > 0.6:
            klass = "software"
            reasons.append(f"Ho differs from raw+corrections by {err_arcmin:.2f}'")
        ha = sight.get("haDeg")
        raw = sight.get("rawHsDeg")
        index = sight.get("indexErrorArcMin") or 0.0
        dip = sight.get("dipArcMin") or 0.0
        if isinstance(ha, (int, float)) and isinstance(raw, (int, float)):
            expected_ha = float(raw) + (float(index) + float(dip)) / 60.0
            if abs(float(ha) - expected_ha) * 60.0 > 0.6:
                # Double-applied index or trim would show up here.
                if abs(float(ha) - float(raw)) * 60.0 < 0.2 and abs(index) > 0.2:
                    reasons.append("Ha equals raw Hs; index/dip may be missing")
                elif abs(float(ha) - (expected_ha + float(index) / 60.0)) * 60.0 < 0.3:
                    reasons.append("index error looks double-applied")
                else:
                    reasons.append("Ha does not match raw Hs + index + dip")
                klass = "software"
    if not reasons:
        reasons.append("no strong hardware or software flag")
        klass = "ok"
    return klass, "; ".join(reasons)


def analyze(files: List[str]) -> str:
    sessions = load_sessions(files)
    lines: List[str] = []
    lines.append("Celestial Sextant diagnostic report")
    lines.append("=" * 40)
    lines.append(f"Sessions: {len(sessions)}  files: {len(files)}")
    lines.append("")

    all_sights: List[Dict[str, Any]] = []
    fallback_kinds: Counter = Counter()
    fallback_total = 0

    for path, records in sessions.items():
        header = header_of(records)
        sensors = [r for r in records if r.get("t") == "sensor"]
        cameras = [r for r in records if r.get("t") == "camera"]
        clocks = [r for r in records if r.get("t") == "camera_clock"]
        gps = [r for r in records if r.get("t") == "gps"]
        sights = [r for r in records if r.get("t") == "sight"]
        bursts = [r for r in records if r.get("t") == "burst"]
        fallbacks = [r for r in records if r.get("t") == "fallback"]
        exceptions = [r for r in records if r.get("t") in ("exception", "crash")]
        all_sights.extend(sights)
        for fb in fallbacks:
            fallback_kinds[str(fb.get("kind", "unknown"))] += 1
            fallback_total = max(fallback_total, int(fb.get("count") or 0), fallback_total + 1)

        lines.append(f"Device summary — {os.path.basename(path)}")
        lines.append(
            f"  {header.get('manufacturer', '?')} {header.get('model', '?')}  "
            f"Android {header.get('androidRelease', '?')} (API {header.get('sdkInt', '?')})  "
            f"app {header.get('appVersion', '?')}"
        )
        lines.append(
            f"  camera timestamp source: {header.get('cameraTimestampSource', '—')}   "
            f"FOV: {fmt(header.get('fovDeg') if isinstance(header.get('fovDeg'), (int, float)) else None, 1, '°')}   "
            f"sea-state: {header.get('seaState', '—')}"
        )
        lines.append(
            f"  trim {fmt(header.get('trimDeg') if isinstance(header.get('trimDeg'), (int, float)) else None, 3, '°')}  "
            f"IE {fmt(header.get('indexErrorArcMin') if isinstance(header.get('indexErrorArcMin'), (int, float)) else None, 2, "'")}  "
            f"az bias {fmt(header.get('azimuthBiasDeg') if isinstance(header.get('azimuthBiasDeg'), (int, float)) else None, 2, '°')}"
        )
        sensors_present = header.get("sensors") or []
        if isinstance(sensors_present, list) and sensors_present:
            present = [
                f"{s.get('type')} ({s.get('vendor') or 'vendor?'}, {fmt(s.get('maxRateHz') if isinstance(s.get('maxRateHz'), (int, float)) else None, 0, ' Hz')})"
                for s in sensors_present
                if isinstance(s, dict) and s.get("present")
            ]
            lines.append("  sensors: " + (", ".join(present) if present else "none reported"))
        lines.append("")

        still = still_windows(sensors)
        pitch_stds = finite(nested_std(r, "pitchDeg") for r in still)
        roll_stds = finite(nested_std(r, "rollDeg") for r in still)
        fused_stds = finite(nested_std(r, "fusedAltDeg") for r in still)
        gyro_means = finite(nested_mean(r, "gyroNorm") for r in still)
        accel_vs_g = finite(
            (r.get("accelVsG") or {}).get("mean") if isinstance(r.get("accelVsG"), dict) else None
            for r in still
        )
        fused_series = finite(nested_mean(r, "fusedAltDeg") for r in still)
        drift = None
        if len(fused_series) >= 8:
            head = statistics.fmean(fused_series[: max(1, len(fused_series) // 10)])
            tail = statistics.fmean(fused_series[-max(1, len(fused_series) // 10) :])
            drift = (tail - head) * 60.0
        lines.append("Sensor noise floor and drift while still")
        lines.append(f"  still windows: {len(still)} / {len(sensors)}")
        lines.append(
            f"  pitch σ {fmt(mean_or_none(pitch_stds), 4, '°')}   "
            f"roll σ {fmt(mean_or_none(roll_stds), 4, '°')}   "
            f"fused alt σ {fmt(mean_or_none(fused_stds), 4, '°')}"
        )
        lines.append(
            f"  |a|-g mean {fmt(mean_or_none(accel_vs_g), 4, ' m/s²')}   "
            f"gyro mean {fmt(mean_or_none(gyro_means), 4, ' rad/s')}   "
            f"still altitude drift {fmt(drift, 2, "'")}"
        )
        lines.append("")

        mag_means = finite(nested_mean(r, "magUt") for r in sensors)
        mag_mean = mean_or_none(mag_means)
        mag_ok = mag_mean is not None and EARTH_FIELD_MIN_UT <= mag_mean <= EARTH_FIELD_MAX_UT
        compass = Counter(str(r.get("compass", "?")) for r in sensors)
        lines.append("Magnetic field sanity (typical Earth field ~25–65 µT)")
        lines.append(
            f"  mean |B| {fmt(mag_mean, 1, ' µT')}   "
            f"{'OK' if mag_ok else 'OUT OF RANGE / unavailable'}   "
            f"compass {dict(compass)}"
        )
        decl_src = Counter(str(r.get("declinationSource", "?")) for r in sensors)
        lines.append(f"  declination sources: {dict(decl_src)}")
        lines.append("")

        offsets = [int(r.get("clockOffsetNs") or 0) for r in cameras + clocks]
        relocks = max([int(r.get("relockCount") or 0) for r in cameras + clocks] or [0])
        modes = Counter(str(r.get("clockMode", "?")) for r in cameras)
        pose_miss = sum(int(r.get("poseMiss") or 0) for r in cameras)
        fallback_latest = sum(int(r.get("fallbackLatest") or 0) for r in cameras)
        rejected = sum(int(r.get("rejected") or 0) for r in cameras)
        conf = finite(nested_mean(r, "confidence") for r in cameras)
        offset_std = std_or_none([float(v) for v in offsets]) if offsets else None
        lines.append("Camera clock offset stability")
        lines.append(
            f"  modes {dict(modes) or '—'}   relocks {relocks}   "
            f"offset std {fmt((offset_std or 0) / 1e6 if offset_std is not None else None, 2, ' ms')}"
        )
        lines.append(
            f"  pose misses {pose_miss}   fallbacks to latest pose {fallback_latest}   "
            f"rejected frames {rejected}   Optical Lock confidence {fmt(mean_or_none(conf), 2)}"
        )
        lines.append("")

        accs = finite(r.get("accuracyM") if isinstance(r.get("accuracyM"), (int, float)) else None for r in gps)
        sats = finite(r.get("satellites") if isinstance(r.get("satellites"), (int, float)) else None for r in gps)
        clock_ms = [int(r.get("clockOffsetMs") or 0) for r in gps if r.get("available")]
        lines.append("GPS quality and clock error")
        lines.append(
            f"  fixes {len(gps)}   accuracy mean {fmt(mean_or_none(accs), 1, ' m')}   "
            f"satellites mean {fmt(mean_or_none(sats), 1)}   "
            f"GPS−system clock median {fmt(float(statistics.median(clock_ms)) if clock_ms else None, 0, ' ms')}"
        )
        lines.append("")

        still_pitch = mean_or_none(pitch_stds)
        gps_acc = mean_or_none(accs)
        lines.append("Per-sight breakdown")
        if not sights:
            lines.append("  (no completed sights in this session)")
        for i, sight in enumerate(sights, 1):
            klass, why = classify_sight(sight, mag_mean, gps_acc, clock_ms, still_pitch)
            samples = sight.get("burstSamples") or []
            quiet_n = sum(1 for s in samples if s.get("quiet"))
            lines.append(
                f"  #{i} {sight.get('body')} {sight.get('limb')} {sight.get('captureMode')} "
                f"tier={sight.get('confidenceTier')}  Δflip={fmt(sight.get('deltaFlipArcMin') if isinstance(sight.get('deltaFlipArcMin'), (int, float)) else None, 2, "'")}  "
                f"drift={fmt(sight.get('driftAAArcMin') if isinstance(sight.get('driftAAArcMin'), (int, float)) else None, 2, "'")}  "
                f"σ={fmt(sight.get('sigmaArcMin') if isinstance(sight.get('sigmaArcMin'), (int, float)) else None, 2, "'")}"
            )
            lines.append(
                f"     Hs {fmt(sight.get('rawHsDeg') if isinstance(sight.get('rawHsDeg'), (int, float)) else None, 4, '°')}  "
                f"Ha {fmt(sight.get('haDeg') if isinstance(sight.get('haDeg'), (int, float)) else None, 4, '°')}  "
                f"Ho {fmt(sight.get('hoDeg') if isinstance(sight.get('hoDeg'), (int, float)) else None, 4, '°')}  "
                f"Hc {fmt(sight.get('hcDeg') if isinstance(sight.get('hcDeg'), (int, float)) else None, 4, '°')}  "
                f"a {fmt(sight.get('interceptNm') if isinstance(sight.get('interceptNm'), (int, float)) else None, 2, ' nm')}"
            )
            lines.append(
                f"     corrections: trim {fmt(sight.get('trimDeg') if isinstance(sight.get('trimDeg'), (int, float)) else None, 3, '°')}  "
                f"IE {fmt(sight.get('indexErrorArcMin') if isinstance(sight.get('indexErrorArcMin'), (int, float)) else None, 2, "'")}  "
                f"dip {fmt(sight.get('dipArcMin') if isinstance(sight.get('dipArcMin'), (int, float)) else None, 2, "'")}  "
                f"R {fmt(sight.get('refractionArcMin') if isinstance(sight.get('refractionArcMin'), (int, float)) else None, 2, "'")}  "
                f"SD {fmt(sight.get('semiDiameterArcMin') if isinstance(sight.get('semiDiameterArcMin'), (int, float)) else None, 2, "'")}  "
                f"PA {fmt(sight.get('parallaxArcMin') if isinstance(sight.get('parallaxArcMin'), (int, float)) else None, 2, "'")}"
            )
            lines.append(
                f"     burst {quiet_n}/{len(samples)} quiet   UTC {sight.get('utcSource', '—')}   "
                f"cause: {klass} — {why}"
            )
        if bursts:
            failed = sum(1 for b in bursts if not b.get("passed"))
            lines.append(f"  bursts logged: {len(bursts)}  failed stillness: {failed}")
        lines.append("")

        lines.append("Fallback count")
        lines.append(f"  events written: {len(fallbacks)}   running counter peak: {fallback_total}")
        if fallback_kinds:
            lines.append("  " + ", ".join(f"{k}={v}" for k, v in fallback_kinds.most_common()))
        if exceptions:
            lines.append(f"  exceptions/crashes: {len(exceptions)}")
        lines.append("")

        lines.append("Software consistency check")
        mismatches = 0
        for sight in sights:
            expected = reconstruct_ho(sight)
            ho = sight.get("hoDeg")
            if expected is None or not isinstance(ho, (int, float)):
                continue
            err = abs(float(ho) - expected) * 60.0
            if err > 0.6:
                mismatches += 1
                lines.append(
                    f"  {sight.get('body')}: recorded Ho {float(ho):.4f}° vs reconstructed {expected:.4f}° "
                    f"({err:.2f}')"
                )
            raw = sight.get("rawHsDeg")
            ha = sight.get("haDeg")
            index = float(sight.get("indexErrorArcMin") or 0.0)
            dip = float(sight.get("dipArcMin") or 0.0)
            trim = float(sight.get("trimDeg") or 0.0)
            if isinstance(raw, (int, float)) and isinstance(ha, (int, float)):
                expected_ha = float(raw) + (index + dip) / 60.0
                if abs(float(ha) - expected_ha) * 60.0 > 0.6:
                    mismatches += 1
                    lines.append(
                        f"  {sight.get('body')}: Ha {float(ha):.4f}° vs raw+IE+dip {expected_ha:.4f}°"
                    )
                # Trim is applied into Hs before Ha; if Ha also moved by trim again, flag it.
                if abs(trim) > 1e-4 and abs(float(ha) - (expected_ha + trim)) * 60.0 < 0.3:
                    mismatches += 1
                    lines.append(f"  {sight.get('body')}: trim looks double-applied")
        if mismatches == 0:
            lines.append("  recorded altitudes match raw samples plus logged corrections")
        lines.append("")

    # Optional plots
    plot_path = None
    try:
        import matplotlib

        matplotlib.use("Agg")
        import matplotlib.pyplot as plt

        fig, axes = plt.subplots(2, 1, figsize=(8, 5), sharex=False)
        plotted = False
        for records in sessions.values():
            sensors = [r for r in records if r.get("t") == "sensor"]
            pitch = finite(nested_mean(r, "pitchDeg") for r in sensors)
            mag = finite(nested_mean(r, "magUt") for r in sensors)
            if pitch:
                axes[0].plot(pitch, linewidth=0.8)
                plotted = True
            if mag:
                axes[1].plot(mag, linewidth=0.8)
                plotted = True
        if plotted:
            axes[0].set_ylabel("pitch deg")
            axes[1].set_ylabel("mag µT")
            axes[1].axhline(EARTH_FIELD_MIN_UT, color="gray", linewidth=0.6)
            axes[1].axhline(EARTH_FIELD_MAX_UT, color="gray", linewidth=0.6)
            fig.tight_layout()
            plot_path = "sextant_diagnostics_plots.png"
            fig.savefig(plot_path, dpi = 110)
            plt.close(fig)
    except Exception:
        plot_path = None
    if plot_path:
        lines.append(f"Wrote optional plots to {plot_path}")

    return "\n".join(lines) + "\n"


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Analyze Celestial Sextant diagnostic logs")
    parser.add_argument("paths", nargs="+", help="Session .jsonl/.jsonl.gz files, a directory, or an export zip")
    parser.add_argument("-o", "--output", help="Write the report to this file instead of stdout")
    args = parser.parse_args(argv)
    files = collect_input_files(args.paths)
    if not files:
        print("No diagnostic session files found.", file=sys.stderr)
        return 2
    report = analyze(files)
    if args.output:
        with open(args.output, "w", encoding="utf-8") as fh:
            fh.write(report)
        print(f"Wrote {args.output}")
    else:
        sys.stdout.write(report)
    return 0


if __name__ == "__main__":
    sys.exit(main())
