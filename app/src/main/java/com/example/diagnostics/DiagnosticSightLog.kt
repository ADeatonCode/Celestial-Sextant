package com.example.diagnostics

import com.example.almanac.AltitudeCorrectionBreakdown
import com.example.data.SextantSettings
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import com.example.sensors.BurstImuSample
import com.example.sensors.StillnessGateConfig

/**
 * Builds the per-sight diagnostic payload: corrections, intercept, burst stillness, and UTC source.
 */
object DiagnosticSightLog {
    fun logSight(
        record: SightRecord,
        settings: SextantSettings,
        rawHsDeg: Double,
        trimDeg: Double,
        correction: AltitudeCorrectionBreakdown?,
        hcDeg: Double?,
        znDeg: Double?,
        utcSource: String,
        gpsAvailable: Boolean,
        burstSamples: List<BurstImuSample> = emptyList(),
        stillness: StillnessGateConfig? = null,
        extra: Map<String, Any?> = emptyMap()
    ) {
        try {
            if (!gpsAvailable) {
                DiagnosticLogger.logFallback(
                    "default_position",
                    "GPS unavailable; used saved/DR position ${record.phoneLat}, ${record.phoneLon}"
                )
            }
            val interceptNm = if (hcDeg != null) (record.observedAltDeg - hcDeg) * 60.0 else null
            val samples = if (stillness != null) {
                burstSamples.map { s ->
                    mapOf(
                        "tsNs" to s.timestampNs,
                        "altDeg" to s.altitudeDeg,
                        "azDeg" to s.azimuthDeg,
                        "rollDeg" to s.opticalRollDeg,
                        "accel" to s.accelNormMps2,
                        "gyro" to s.gyroNormRadPerSec,
                        "optical" to s.fromOpticalLock,
                        "quiet" to s.isQuiet(stillness.accelThresholdMps2, stillness.gyroThresholdRadPerSec)
                    )
                }
            } else {
                emptyList()
            }
            val fields = linkedMapOf<String, Any?>(
                "body" to record.bodyName,
                "bodyId" to record.bodyId,
                "limb" to record.limb,
                "limbLabel" to com.example.navigation.LimbDisplay.savedSightLabel(
                    bodyId = record.bodyId,
                    limbCode = record.limb,
                    captureMode = record.captureMode
                ),
                "captureMode" to record.captureMode,
                "seaState" to settings.seaStateProfile.code,
                "rawHsDeg" to rawHsDeg,
                "haDeg" to record.sextantAltDeg,
                "hoDeg" to record.observedAltDeg,
                "trimDeg" to trimDeg,
                "indexErrorArcMin" to (correction?.indexErrorArcMin ?: settings.effectiveIndexErrorArcMin(record.azimuthDeg)),
                "dipArcMin" to (correction?.dipArcMin ?: 0.0),
                "refractionArcMin" to correction?.refractionArcMin,
                "semiDiameterArcMin" to correction?.semiDiameterArcMin,
                "parallaxArcMin" to correction?.parallaxArcMin,
                "hcDeg" to hcDeg,
                "znDeg" to (znDeg ?: record.azimuthDeg),
                "interceptNm" to interceptNm,
                "confidenceTier" to record.confidenceTier,
                "thetaADeg" to record.thetaADeg,
                "thetaBDeg" to record.thetaBDeg,
                "thetaAPrimeDeg" to record.thetaAPrimeDeg,
                "deltaFlipArcMin" to record.deltaFlipArcMin,
                "driftAAArcMin" to record.driftAAArcMin,
                "sigmaArcMin" to record.sigmaArcMin,
                "quietSamples" to record.quietSamples,
                "utcEpochMs" to record.observedAtEpochMs,
                "utcSource" to utcSource,
                "gpsAvailable" to gpsAvailable,
                "lat" to record.phoneLat,
                "lon" to record.phoneLon,
                "burstSamples" to samples
            )
            fields.putAll(extra)
            DiagnosticLogger.logSight(fields)
        } catch (t: Throwable) {
            DiagnosticLogger.logException("DiagnosticSightLog.logSight", t)
        }
    }

    fun hcZn(
        lat: Double,
        lon: Double,
        ghaDeg: Double,
        decDeg: Double
    ): Pair<Double, Double> {
        val (_, hc, zn) = CelestialFixSolver.computeHcAndZn(lat, lon, ghaDeg, decDeg)
        return hc to zn
    }
}
