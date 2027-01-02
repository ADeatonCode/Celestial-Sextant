package com.example.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.data.SextantSettings
import com.example.sensors.BurstImuSample
import com.example.sensors.CompassAccuracy
import com.example.sensors.DeviceCapabilityReport
import com.example.sensors.STANDARD_GRAVITY_MPS2
import com.example.sensors.StillnessGateConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Always-on, fail-silent diagnostic logger. One JSON Lines file per app process.
 * Continuous sensor/camera streams are downsampled to ~12–15 Hz window summaries.
 */
object DiagnosticLogger {
    const val TAG_SENSOR = "SextantSensor"
    const val TAG_CAMERA = "SextantCamera"
    const val TAG_FIX = "SextantFix"
    const val TAG_DIAG = "SextantDiag"

    const val WINDOW_NS = 70_000_000L // ~14 Hz summaries
    const val CAMERA_WINDOW_MS = 80L

    private val started = AtomicBoolean(false)
    private val crashHandlerInstalled = AtomicBoolean(false)

    @Volatile private var appContext: Context? = null
    @Volatile private var store: DiagnosticLogStore? = null
    @Volatile private var writer: DiagnosticLogWriter? = null
    @Volatile private var sessionFile: File? = null
    @Volatile private var sessionId: String = ""
    @Volatile private var headerWritten = false

    @Volatile var lastDeclinationDeg: Double = 0.0
        private set
    @Volatile var lastDeclinationSource: String = "saved"
        private set
    @Volatile var lastFovDeg: Double = 54.0
        private set
    @Volatile var lastTimestampSource: String = "UNKNOWN"
        private set

    private val sensorLock = Any()
    private val accel = WindowStats()
    private val gyro = WindowStats()
    private val pitch = WindowStats()
    private val roll = WindowStats()
    private val fusedAlt = WindowStats()
    private val dampedAlt = WindowStats()
    private val magUt = WindowStats()
    private var windowStartNs = 0L
    @Volatile private var lastCompass: String = CompassAccuracy.UNKNOWN.name
    @Volatile private var lastMagUt: Double = Double.NaN

    private val cameraLock = Any()
    private var cameraWindowStartMs = 0L
    private var cameraFrames = 0
    private var cameraPoseMiss = 0
    private var cameraFallback = 0
    private var cameraRejected = 0
    private val cameraConfidence = WindowStats()
    private val cameraFrameTs = WindowStats()
    private val cameraSensorTs = WindowStats()
    @Volatile private var lastClockMode: String = "pass_through"
    @Volatile private var lastClockOffsetNs: Long = 0L
    private val relockCount = AtomicInteger(0)

    private val gpsLogCount = AtomicInteger(0)
    private val lastGpsLogMs = AtomicLong(0L)
    private val fallbackCount = AtomicInteger(0)
    private val lastFallbackLogMs = AtomicLong(0L)
    @Volatile private var lastFallbackKind: String = ""

    fun diagnosticsDir(context: Context): File {
        val external = try {
            context.getExternalFilesDir("diagnostics")
        } catch (_: Throwable) {
            null
        }
        return external ?: File(context.filesDir, "diagnostics")
    }

    fun start(context: Context) {
        try {
            if (!started.compareAndSet(false, true)) return
            val app = context.applicationContext
            appContext = app
            installCrashHandler()
            val dir = diagnosticsDir(app)
            val logStore = DiagnosticLogStore(dir)
            store = logStore
            sessionId = utcStamp()
            val file = logStore.prepareNewSession(sessionId)
            sessionFile = file
            if (file != null) {
                writer = DiagnosticLogWriter(logStore, file)
            }
            writeBootstrapHeader(app)
            Log.i(TAG_DIAG, "Diagnostic session $sessionId -> ${file?.absolutePath ?: "unavailable"}")
        } catch (t: Throwable) {
            started.set(false)
            try {
                Log.w(TAG_DIAG, "Diagnostic logger failed to start: ${t.message}")
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }

    fun currentSessionFile(): File? = sessionFile

    fun listSessionFiles(): List<File> = store?.listSessionFiles() ?: emptyList()

    fun noteDeclination(declinationDeg: Double, source: String) {
        lastDeclinationDeg = declinationDeg
        lastDeclinationSource = source
    }

    fun noteFov(fovDeg: Double) {
        if (fovDeg.isFinite()) lastFovDeg = fovDeg
    }

    fun noteTimestampSource(label: String) {
        if (label.isNotBlank()) lastTimestampSource = label
    }

    fun writeCapabilityHeader(
        report: DeviceCapabilityReport,
        settings: SextantSettings?,
        fovDeg: Double,
        trimDeg: Double
    ) {
        try {
            noteFov(fovDeg)
            noteTimestampSource(report.camera.sensorTimestampSourceLabel)
            val sensors = report.sensors.map { s ->
                mapOf(
                    "type" to s.typeName,
                    "present" to s.present,
                    "name" to s.sensorName,
                    "vendor" to s.vendor,
                    "resolution" to s.resolution.toDouble(),
                    "maxRateHz" to s.maxRateHz,
                    "powerMa" to s.powerMa.toDouble()
                )
            }
            val header = linkedMapOf<String, Any?>(
                "t" to "header",
                "ts" to System.currentTimeMillis(),
                "sessionId" to sessionId,
                "manufacturer" to Build.MANUFACTURER,
                "model" to Build.MODEL,
                "device" to Build.DEVICE,
                "androidRelease" to Build.VERSION.RELEASE,
                "sdkInt" to Build.VERSION.SDK_INT,
                "appVersion" to BuildConfig.VERSION_NAME,
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "sensors" to sensors,
                "cameraTimestampSource" to report.camera.sensorTimestampSourceLabel,
                "cameraHardwareLevel" to report.camera.hardwareLevelLabel,
                "cameraId" to report.camera.cameraId,
                "fovDeg" to lastFovDeg,
                "seaState" to (settings?.seaStateProfile?.code ?: "UNKNOWN"),
                "trimDeg" to trimDeg,
                "indexErrorArcMin" to (settings?.indexErrorArcMin ?: 0.0),
                "tiltNorthArcMin" to (settings?.tiltNorthArcMin ?: 0.0),
                "tiltEastArcMin" to (settings?.tiltEastArcMin ?: 0.0),
                "azimuthBiasDeg" to (settings?.azimuthBiasDeg ?: 0.0),
                "dampingTauSec" to (settings?.dampingTauSec ?: 1.2),
                "abaCaptureEnabled" to (settings?.abaCaptureEnabled ?: true),
                "abaFlipPoints" to (settings?.abaFlipPoints ?: 3),
                "declinationDeg" to lastDeclinationDeg,
                "declinationSource" to lastDeclinationSource
            )
            emit(header, continuous = false)
            headerWritten = true
            Log.i(
                TAG_DIAG,
                "Header ${Build.MANUFACTURER} ${Build.MODEL} API ${Build.VERSION.SDK_INT} " +
                    "camTs=${report.camera.sensorTimestampSourceLabel} fov=${"%.1f".format(Locale.US, lastFovDeg)}"
            )
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun offerSensorSample(
        timestampNs: Long,
        accelNormMps2: Double,
        gyroNormRadPerSec: Double,
        pitchDeg: Double,
        rollDeg: Double,
        fusedAltDeg: Double,
        dampedAltDeg: Double,
        magUtValue: Double,
        compass: CompassAccuracy
    ) {
        try {
            lastCompass = compass.name
            if (magUtValue.isFinite()) lastMagUt = magUtValue
            var snapshot: Map<String, Any?>? = null
            synchronized(sensorLock) {
                if (windowStartNs == 0L) windowStartNs = timestampNs
                accel.add(accelNormMps2)
                gyro.add(gyroNormRadPerSec)
                pitch.add(pitchDeg)
                roll.add(rollDeg)
                fusedAlt.add(fusedAltDeg)
                dampedAlt.add(dampedAltDeg)
                if (magUtValue.isFinite()) magUt.add(magUtValue)
                if (timestampNs - windowStartNs >= WINDOW_NS && accel.count > 0) {
                    snapshot = mapOf(
                        "t" to "sensor",
                        "ts" to System.currentTimeMillis(),
                        "monoNs" to timestampNs,
                        "accelMag" to accel.snapshot(),
                        "accelVsG" to mapOf(
                            "mean" to (accel.mean - STANDARD_GRAVITY_MPS2),
                            "min" to (accel.min - STANDARD_GRAVITY_MPS2),
                            "max" to (accel.max - STANDARD_GRAVITY_MPS2),
                            "std" to accel.std
                        ),
                        "gyroNorm" to gyro.snapshot(),
                        "pitchDeg" to pitch.snapshot(),
                        "rollDeg" to roll.snapshot(),
                        "fusedAltDeg" to fusedAlt.snapshot(),
                        "dampedAltDeg" to dampedAlt.snapshot(),
                        "fusedMinusDampedDeg" to (fusedAlt.mean - dampedAlt.mean),
                        "magUt" to magUt.snapshot(),
                        "compass" to lastCompass,
                        "declinationDeg" to lastDeclinationDeg,
                        "declinationSource" to lastDeclinationSource
                    )
                    accel.reset(); gyro.reset(); pitch.reset(); roll.reset()
                    fusedAlt.reset(); dampedAlt.reset(); magUt.reset()
                    windowStartNs = timestampNs
                }
            }
            snapshot?.let {
                emit(it, continuous = true)
                if (accelCountForLog() % 40 == 0) {
                    Log.d(
                        TAG_SENSOR,
                        "win |a|=${fmt(accelMean(it))} gyro=${fmt(nestedMean(it, "gyroNorm"))} " +
                            "pitch=${fmt(nestedMean(it, "pitchDeg"))} mag=${fmt(nestedMean(it, "magUt"))}µT $lastCompass"
                    )
                }
            }
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun offerMagSample(bx: Float, by: Float, bz: Float, compass: CompassAccuracy) {
        try {
            val mag = kotlin.math.sqrt((bx * bx + by * by + bz * bz).toDouble())
            lastMagUt = mag
            lastCompass = compass.name
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logGps(
        accuracyM: Float,
        satelliteCount: Int,
        gpsTimeMs: Long,
        clockOffsetMs: Long,
        lat: Double,
        lon: Double,
        available: Boolean
    ) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastGpsLogMs.get() < 2500L && gpsLogCount.get() > 0) return
            lastGpsLogMs.set(now)
            gpsLogCount.incrementAndGet()
            emit(
                mapOf(
                    "t" to "gps",
                    "ts" to now,
                    "available" to available,
                    "accuracyM" to accuracyM.toDouble(),
                    "satellites" to satelliteCount,
                    "gpsTimeMs" to gpsTimeMs,
                    "clockOffsetMs" to clockOffsetMs,
                    "clockCorrectionMs" to clockOffsetMs,
                    "clockCorrectionSource" to "gps",
                    "lat" to lat,
                    "lon" to lon
                ),
                continuous = true
            )
            Log.d(
                TAG_DIAG,
                "GPS acc=${"%.1f".format(Locale.US, accuracyM)}m sats=$satelliteCount clock=${clockOffsetMs}ms"
            )
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logCameraClock(
        mode: String,
        offsetNs: Long,
        relocked: Boolean
    ) {
        try {
            lastClockMode = mode
            lastClockOffsetNs = offsetNs
            if (relocked) {
                val n = relockCount.incrementAndGet()
                emit(
                    mapOf(
                        "t" to "camera_clock",
                        "ts" to System.currentTimeMillis(),
                        "mode" to mode,
                        "offsetNs" to offsetNs,
                        "relock" to true,
                        "relockCount" to n
                    ),
                    continuous = false
                )
                Log.i(TAG_CAMERA, "Clock $mode offsetNs=$offsetNs relocks=$n")
            }
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun offerCameraFrame(
        cameraTimestampNs: Long,
        sensorTimestampNs: Long,
        poseHit: Boolean,
        fallbackLatest: Boolean,
        confidence: Float,
        rejected: Boolean,
        locked: Boolean
    ) {
        try {
            var snapshot: Map<String, Any?>? = null
            synchronized(cameraLock) {
                val now = System.currentTimeMillis()
                if (cameraWindowStartMs == 0L) cameraWindowStartMs = now
                cameraFrames += 1
                if (!poseHit) cameraPoseMiss += 1
                if (fallbackLatest) cameraFallback += 1
                if (rejected) cameraRejected += 1
                cameraConfidence.add(confidence.toDouble())
                cameraFrameTs.add(cameraTimestampNs.toDouble())
                cameraSensorTs.add(sensorTimestampNs.toDouble())
                if (now - cameraWindowStartMs >= CAMERA_WINDOW_MS && cameraFrames > 0) {
                    snapshot = mapOf(
                        "t" to "camera",
                        "ts" to now,
                        "frames" to cameraFrames,
                        "cameraTsNs" to cameraTimestampNs,
                        "sensorTsNs" to sensorTimestampNs,
                        "deltaNs" to (sensorTimestampNs - cameraTimestampNs),
                        "clockMode" to lastClockMode,
                        "clockOffsetNs" to lastClockOffsetNs,
                        "relockCount" to relockCount.get(),
                        "poseMiss" to cameraPoseMiss,
                        "fallbackLatest" to cameraFallback,
                        "rejected" to cameraRejected,
                        "locked" to locked,
                        "confidence" to cameraConfidence.snapshot()
                    )
                    cameraFrames = 0
                    cameraPoseMiss = 0
                    cameraFallback = 0
                    cameraRejected = 0
                    cameraConfidence.reset()
                    cameraFrameTs.reset()
                    cameraSensorTs.reset()
                    cameraWindowStartMs = now
                }
            }
            snapshot?.let {
                emit(it, continuous = true)
            }
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logBurst(
        label: String,
        samples: List<BurstImuSample>,
        config: StillnessGateConfig,
        passed: Boolean,
        sigmaArcMin: Double
    ) {
        try {
            val encoded = samples.map { s ->
                val quiet = s.isQuiet(config.accelThresholdMps2, config.gyroThresholdRadPerSec)
                mapOf(
                    "tsNs" to s.timestampNs,
                    "altDeg" to s.altitudeDeg,
                    "azDeg" to s.azimuthDeg,
                    "rollDeg" to s.opticalRollDeg,
                    "accel" to s.accelNormMps2,
                    "gyro" to s.gyroNormRadPerSec,
                    "optical" to s.fromOpticalLock,
                    "quiet" to quiet
                )
            }
            emit(
                mapOf(
                    "t" to "burst",
                    "ts" to System.currentTimeMillis(),
                    "label" to label,
                    "passed" to passed,
                    "sigmaArcMin" to sigmaArcMin,
                    "sampleCount" to samples.size,
                    "quietCount" to encoded.count { it["quiet"] == true },
                    "accelThr" to config.accelThresholdMps2,
                    "gyroThr" to config.gyroThresholdRadPerSec,
                    "samples" to encoded
                ),
                continuous = false
            )
            Log.i(TAG_FIX, "Burst $label passed=$passed n=${samples.size} σ=${"%.2f".format(Locale.US, sigmaArcMin)}'")
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logSight(fields: Map<String, Any?>) {
        try {
            val payload = LinkedHashMap<String, Any?>()
            payload["t"] = "sight"
            payload["ts"] = System.currentTimeMillis()
            payload.putAll(fields)
            emit(payload, continuous = false)
            Log.i(
                TAG_FIX,
                "Sight ${fields["body"]} ${fields["captureMode"]} Ho=${fields["hoDeg"]} " +
                    "tier=${fields["confidenceTier"]} intercept=${fields["interceptNm"]}"
            )
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logFallback(kind: String, detail: String) {
        try {
            val n = fallbackCount.incrementAndGet()
            val now = System.currentTimeMillis()
            // Pose misses can fire every camera frame; keep a running count but write at most ~2 Hz.
            val rateLimited = kind == lastFallbackKind && now - lastFallbackLogMs.get() < 500L
            lastFallbackKind = kind
            if (rateLimited) return
            lastFallbackLogMs.set(now)
            emit(
                mapOf(
                    "t" to "fallback",
                    "ts" to now,
                    "kind" to kind,
                    "detail" to detail,
                    "count" to n
                ),
                continuous = false
            )
            Log.w(TAG_DIAG, "Fallback $kind (#$n): $detail")
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun fallbackCount(): Int = fallbackCount.get()

    fun logEvent(kind: String, detail: String) {
        try {
            emit(
                mapOf(
                    "t" to "event",
                    "ts" to System.currentTimeMillis(),
                    "kind" to kind,
                    "detail" to detail
                ),
                continuous = false
            )
            Log.i(TAG_DIAG, "$kind: $detail")
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logException(where: String, error: Throwable) {
        try {
            emit(
                mapOf(
                    "t" to "exception",
                    "ts" to System.currentTimeMillis(),
                    "where" to where,
                    "type" to error.javaClass.name,
                    "message" to (error.message ?: ""),
                    "stack" to error.stackTrace.take(12).joinToString(" | ") { it.toString() }
                ),
                continuous = false
            )
            Log.w(TAG_DIAG, "Caught in $where: ${error.javaClass.simpleName}: ${error.message}")
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logTiming(name: String, durationMs: Long) {
        try {
            emit(
                mapOf(
                    "t" to "timing",
                    "ts" to System.currentTimeMillis(),
                    "name" to name,
                    "durationMs" to durationMs
                ),
                continuous = false
            )
            Log.d(TAG_DIAG, "Timing $name ${durationMs}ms")
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun logCrash(thread: Thread, error: Throwable) {
        try {
            val line = DiagnosticJson.obj(
                mapOf(
                    "t" to "crash",
                    "ts" to System.currentTimeMillis(),
                    "thread" to thread.name,
                    "type" to error.javaClass.name,
                    "message" to (error.message ?: ""),
                    "stack" to error.stackTrace.take(24).joinToString(" | ") { it.toString() }
                )
            )
            writer?.writeSync(line)
            Log.e(TAG_DIAG, "Uncaught on ${thread.name}: ${error.javaClass.simpleName}: ${error.message}")
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun writeBootstrapHeader(context: Context) {
        emit(
            mapOf(
                "t" to "header",
                "ts" to System.currentTimeMillis(),
                "sessionId" to sessionId,
                "manufacturer" to Build.MANUFACTURER,
                "model" to Build.MODEL,
                "androidRelease" to Build.VERSION.RELEASE,
                "sdkInt" to Build.VERSION.SDK_INT,
                "appVersion" to BuildConfig.VERSION_NAME,
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "bootstrap" to true,
                "filesDir" to diagnosticsDir(context).absolutePath
            ),
            continuous = false
        )
    }

    private fun emit(fields: Map<String, Any?>, continuous: Boolean) {
        try {
            writer?.offer(DiagnosticJson.encode(fields), continuous = continuous)
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun installCrashHandler() {
        if (!crashHandlerInstalled.compareAndSet(false, true)) return
        try {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    logCrash(thread, error)
                } catch (_: Throwable) {
                    // Ignore.
                }
                previous?.uncaughtException(thread, error)
            }
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun utcStamp(): String {
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private var sensorLogTick = 0
    private fun accelCountForLog(): Int {
        sensorLogTick += 1
        return sensorLogTick
    }

    private fun fmt(v: Double?): String =
        if (v == null || !v.isFinite()) "—" else String.format(Locale.US, "%.3f", v)

    @Suppress("UNCHECKED_CAST")
    private fun nestedMean(map: Map<String, Any?>, key: String): Double? {
        val inner = map[key] as? Map<String, Any?> ?: return null
        return inner["mean"] as? Double
    }

    @Suppress("UNCHECKED_CAST")
    private fun accelMean(map: Map<String, Any?>): Double? = nestedMean(map, "accelMag")
}
