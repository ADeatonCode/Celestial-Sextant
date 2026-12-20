package com.example.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CompassAccuracy(val shortLabel: String, val needsFigureEight: Boolean) {
    UNKNOWN("MAG —", false),
    UNRELIABLE("MAG CAL", true),
    LOW("MAG LOW", true),
    MEDIUM("MAG MED", false),
    HIGH("MAG OK", false);

    companion object {
        fun fromSensorStatus(status: Int): CompassAccuracy = when (status) {
            SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> HIGH
            SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> MEDIUM
            SensorManager.SENSOR_STATUS_ACCURACY_LOW -> LOW
            SensorManager.SENSOR_STATUS_UNRELIABLE -> UNRELIABLE
            else -> UNKNOWN
        }
    }
}

data class BackCameraPose(
    val altitudeDeg: Double,
    val azimuthDeg: Double,
    val rollDeg: Double
)

/**
 * Pure-Kotlin 3D coordinate transforms & velocity-adaptive dampening math for
 * Android portrait back-camera optical sighting (optical axis = device -Z).
 */
object BackCameraOrientationMath {
    private const val RAD_TO_DEG = 180.0 / PI

    /**
     * Extracts back-camera Altitude, True Azimuth, and Horizon Roll directly from a
     * row-major 3x3 Android Device->World(ENU) rotation matrix [rMat].
     *
     * Device coordinates: +X right, +Y top, +Z out of front screen, -Z out of back camera.
     * World coordinates:  East (row 0), Magnetic North (row 1), Up (row 2).
     */
    fun extractFromRotationMatrix(
        rMat: FloatArray,
        magneticDeclinationDeg: Double
    ): BackCameraPose {
        require(rMat.size >= 9) { "Rotation matrix must have at least 9 elements" }
        // Transform back-camera optical axis v_device = (0, 0, -1) to World ENU
        val east = -rMat[2].toDouble()
        val north = -rMat[5].toDouble()
        val up = -rMat[8].toDouble()

        val altitudeDeg = (asin(up.coerceIn(-1.0, 1.0)) * RAD_TO_DEG).coerceIn(-89.5, 89.5)

        // Horizontal heading of back camera (-Z); near exact zenith fall back to -Y axis
        val horizMag = hypot(east, north)
        val magAzimuthDeg = if (horizMag > 1e-4) {
            atan2(east, north) * RAD_TO_DEG
        } else {
            atan2(-rMat[1].toDouble(), -rMat[4].toDouble()) * RAD_TO_DEG
        }
        val trueAzimuthDeg = normalizeAzimuth(magAzimuthDeg + magneticDeclinationDeg)

        // Horizon roll: positive when top of phone tilts clockwise (right edge goes down)
        // World Up projected onto device +X is rMat[6], onto device +Y is rMat[7].
        // When tilted clockwise by +phi, rMat[6] = -sin(phi)*cos(alt), rMat[7] = +cos(phi)*cos(alt).
        val rollDeg = (atan2(-rMat[6].toDouble(), rMat[7].toDouble()) * RAD_TO_DEG).coerceIn(-90.0, 90.0)

        return BackCameraPose(
            altitudeDeg = altitudeDeg,
            azimuthDeg = trueAzimuthDeg,
            rollDeg = rollDeg
        )
    }

    /**
     * Extracts back-camera pitch altitude and clockwise horizon roll directly from
     * accelerometer proper-acceleration vector (ax, ay, az) pointing toward World Up.
     *
     * When the back camera (-Z) pitches UP toward the sky, the front screen (+Z) faces
     * slightly downward, so az < 0 -> atan2(-az, sqrt(ax^2 + ay^2)) > 0.
     * When the phone tilts clockwise (top to right), +X points slightly down, so
     * ax < 0 -> atan2(-ax, ay) > 0.
     */
    fun extractPitchAndRollFromGravity(
        ax: Double,
        ay: Double,
        az: Double
    ): Pair<Double, Double> {
        val horizontalProj = sqrt(ax * ax + ay * ay)
        val altitudeDeg = (atan2(-az, horizontalProj) * RAD_TO_DEG).coerceIn(-89.5, 89.5)
        val rollDeg = (atan2(-ax, ay) * RAD_TO_DEG).coerceIn(-90.0, 90.0)
        return altitudeDeg to rollDeg
    }

    /**
     * Velocity-adaptive (motion-gated) dampening time constant:
     * - While panning/slewing fast (high angular speed or large tracking gap), drops tau to ~0.08s
     *   so the sky display stays responsive with zero lag.
     * - Once holding steady on target, smoothly engages full user tau (0.15s..3.5s) to suppress
     *   hand tremor and vessel swell symmetrically around true gravity/compass with zero DC drift.
     */
    fun computeAdaptiveTauSec(
        userTauSec: Double,
        angularSpeedDegPerSec: Double,
        trackingErrorDeg: Double
    ): Pair<Double, Boolean> {
        val clampedUserTau = userTauSec.coerceIn(0.15, 3.5)
        val speedFactor = ((angularSpeedDegPerSec - 2.5) / 5.5).coerceIn(0.0, 1.0)
        val errorFactor = ((abs(trackingErrorDeg) - 1.2) / 2.3).coerceIn(0.0, 1.0)
        val motion = max(speedFactor, errorFactor)
        val slewTau = min(0.08, clampedUserTau)
        val effectiveTau = clampedUserTau * (1.0 - motion) + slewTau * motion
        return effectiveTau to (motion > 0.35)
    }

    /**
     * Computes actual portrait vertical FOV in degrees for a Camera2 back sensor displayed
     * inside a PreviewView using FILL_CENTER scaling.
     */
    fun computeVerticalFovDeg(
        sensorWidthMm: Float,
        sensorHeightMm: Float,
        focalLengthMm: Float,
        sensorOrientationDeg: Int,
        viewWidthPx: Float,
        viewHeightPx: Float
    ): Double {
        if (sensorWidthMm <= 0f || sensorHeightMm <= 0f || focalLengthMm <= 0f) return 54.0
        val portraitRotated = sensorOrientationDeg == 90 || sensorOrientationDeg == 270
        val sensorVertMm = if (portraitRotated) {
            max(sensorWidthMm, sensorHeightMm).toDouble()
        } else {
            min(sensorWidthMm, sensorHeightMm).toDouble()
        }
        val sensorHorizMm = if (portraitRotated) {
            min(sensorWidthMm, sensorHeightMm).toDouble()
        } else {
            max(sensorWidthMm, sensorHeightMm).toDouble()
        }

        val effectiveVertMm = if (viewWidthPx > 1f && viewHeightPx > 1f) {
            val viewAspect = (viewHeightPx / viewWidthPx).toDouble()
            val sensorAspect = sensorVertMm / sensorHorizMm
            if (viewAspect >= sensorAspect) {
                // Tall viewport: FILL_CENTER preserves full vertical sensor span and crops sides
                sensorVertMm
            } else {
                // Wider viewport: FILL_CENTER preserves horizontal span and crops top/bottom
                sensorHorizMm * viewAspect
            }
        } else {
            sensorVertMm
        }

        val vFovDeg = 2.0 * atan(effectiveVertMm / (2.0 * focalLengthMm.toDouble())) * RAD_TO_DEG
        return vFovDeg.coerceIn(20.0, 110.0)
    }

    fun normalizeAzimuth(deg: Double): Double {
        var a = deg % 360.0
        if (a < 0.0) a += 360.0
        return a
    }

    fun wrapSignedDegrees(delta: Double): Double {
        var d = delta % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }
}

data class SensorTelemetry(
    val rawAltitudeDeg: Double = 0.0,
    val fusedAltitudeDeg: Double = 0.0,
    val trackingAltitudeDeg: Double = 0.0,
    val dampenedAltitudeDeg: Double = 0.0,
    val rollDeg: Double = 0.0,
    val trackingAzimuthDeg: Double = 0.0,
    val azimuthDeg: Double = 0.0,
    val jitterArcMin: Double = 0.0,
    val isStable: Boolean = false,
    val isSlewing: Boolean = false,
    val angularSpeedDegPerSec: Double = 0.0,
    val effectiveTauSec: Double = 1.2,
    val compassAccuracy: CompassAccuracy = CompassAccuracy.UNKNOWN,
    val hasRotationVector: Boolean = false,
    val hasAccelerometer: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = false,
    val dampingTauSec: Double = 1.2,
    val rawHistory: List<Float> = emptyList(),
    val dampedHistory: List<Float> = emptyList()
)

/**
 * Hardware 9-DOF Rotation-Vector + Accelerometer + Gyroscope + Magnetometer sensor fusion engine
 * with zero-drift velocity-adaptive swell & hand-tremor dampening.
 *
 * Uses true 3D back-camera (-Z) vector projection to prevent 180° azimuth inversion, inverted pitch,
 * and zenith gimbal lock, while splitting fast AR viewfinder tracking from steady-hold dampening.
 */
class SextantSensorEngine(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val magnetometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val _telemetry = MutableStateFlow(
        SensorTelemetry(
            hasRotationVector = rotationVector != null,
            hasAccelerometer = accelerometer != null,
            hasGyroscope = gyroscope != null,
            hasMagnetometer = magnetometer != null
        )
    )
    val telemetry: StateFlow<SensorTelemetry> = _telemetry.asStateFlow()

    @Volatile
    private var dampingTauSec: Double = 1.2

    @Volatile
    private var magneticDeclinationDeg: Double = 0.0

    @Volatile
    private var compassAccuracy: CompassAccuracy = CompassAccuracy.UNKNOWN

    // Hardware sensor sample buffers
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private val rotMatrix = FloatArray(9)
    private var hasGravitySample = false
    private var hasMagSample = false
    private var hasRotationSample = false
    private var lastRotationVectorNs: Long = 0L

    private var lastGyroTimestampNs: Long = 0L
    private var lastUpdateTimestampNs: Long = 0L

    // Instantaneous and smoothed 3D rotation rate (deg/s) for velocity-adaptive dampening
    private var smoothedAngularSpeedDegPerSec: Double = 0.0

    // Raw / fused pose state (all unbiased True North & true back-camera pitch)
    private var latestRawAccelAltDeg: Double = 0.0
    private var fusedAltDeg: Double = 0.0
    private var fusedRollDeg: Double = 0.0
    private var fusedAzimuthDeg: Double = 0.0

    // Fast AR tracking state (minimal lag while panning, light tremor smoothing when still)
    private var trackingAltDeg: Double = 0.0
    private var trackingRollDeg: Double = 0.0
    private var trackingAzimuthDeg: Double = 0.0

    // Adaptive damped sighting state (zero DC bias around fused gravity/compass vector)
    private var dampedAltDeg: Double = 0.0
    private var dampedAzimuthDeg: Double = 0.0
    private var filterInitialized = false
    private var azInitialized = false

    // Ring buffers for stability RMS jitter and live raw-vs-damped waveform display
    private val stabilityWindow = ArrayDeque<Double>(40)
    private val rawWave = ArrayDeque<Float>(60)
    private val dampedWave = ArrayDeque<Float>(60)
    private var lastEmitNs: Long = 0L

    // Dedicated background thread so 200Hz hardware sensor callbacks never stall the Main Looper
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var isStarted: Boolean = false

    fun setDampingTau(tauSec: Double) {
        dampingTauSec = tauSec.coerceIn(0.15, 3.5)
        _telemetry.value = _telemetry.value.copy(dampingTauSec = dampingTauSec)
    }

    fun setMagneticDeclination(declinationDeg: Double) {
        magneticDeclinationDeg = declinationDeg.coerceIn(-45.0, 45.0)
    }

    @Synchronized
    fun start() {
        if (isStarted) return
        isStarted = true
        val thread = HandlerThread("SextantSensors", Process.THREAD_PRIORITY_MORE_FAVORABLE).apply {
            start()
        }
        val handler = Handler(thread.looper)
        sensorThread = thread
        sensorHandler = handler

        handler.post {
            lastGyroTimestampNs = 0L
            lastUpdateTimestampNs = 0L
            lastRotationVectorNs = 0L
            hasRotationSample = false
            rotationVector?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
            accelerometer?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
            gyroscope?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
            magnetometer?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
        }
    }

    @Synchronized
    fun stop() {
        if (!isStarted) return
        isStarted = false
        val handler = sensorHandler
        val thread = sensorThread
        sensorHandler = null
        sensorThread = null
        if (handler != null && thread != null) {
            handler.post {
                sensorManager.unregisterListener(this)
                thread.quitSafely()
            }
        } else {
            sensorManager.unregisterListener(this)
            thread?.quitSafely()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor == null) return
        if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD ||
            (sensor.type == Sensor.TYPE_ROTATION_VECTOR && compassAccuracy == CompassAccuracy.UNKNOWN)
        ) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(accuracy)
            _telemetry.value = _telemetry.value.copy(compassAccuracy = compassAccuracy)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> handleRotationVector(event)
            Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event)
            Sensor.TYPE_GYROSCOPE -> handleGyroscope(event)
            Sensor.TYPE_MAGNETIC_FIELD -> handleMagnetometer(event)
        }
    }

    private fun handleRotationVector(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
        val pose = BackCameraOrientationMath.extractFromRotationMatrix(rotMatrix, magneticDeclinationDeg)
        hasRotationSample = true
        lastRotationVectorNs = event.timestamp

        if (compassAccuracy == CompassAccuracy.UNKNOWN && event.accuracy >= 0) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(event.accuracy)
        }

        // If no accelerometer is present, fall back to rotation vector for raw trace
        if (!hasGravitySample) {
            latestRawAccelAltDeg = pose.altitudeDeg
        }

        fusedAltDeg = pose.altitudeDeg
        fusedRollDeg = pose.rollDeg
        fusedAzimuthDeg = pose.azimuthDeg

        stepFiltersAndEmit(event.timestamp)
    }

    private fun handleGyroscope(event: SensorEvent) {
        val wx = event.values[0].toDouble()
        val wy = event.values[1].toDouble()
        val wz = event.values[2].toDouble()

        val speedDegPerSec = sqrt(wx * wx + wy * wy + wz * wz) * RAD_TO_DEG
        // Fast attack so panning immediately lowers lag, medium decay so brief pauses don't flicker
        val speedAlpha = if (speedDegPerSec > smoothedAngularSpeedDegPerSec) 0.35 else 0.12
        smoothedAngularSpeedDegPerSec += speedAlpha * (speedDegPerSec - smoothedAngularSpeedDegPerSec)

        if (lastGyroTimestampNs == 0L) {
            lastGyroTimestampNs = event.timestamp
            return
        }
        val dt = (event.timestamp - lastGyroTimestampNs) * 1e-9
        lastGyroTimestampNs = event.timestamp
        if (dt <= 0.0 || dt > 0.5) return

        // Only integrate gyro directly when hardware TYPE_ROTATION_VECTOR is absent/stale
        val usingFallbackFusion = !hasRotationSample || (event.timestamp - lastRotationVectorNs) > 250_000_000L
        if (usingFallbackFusion && filterInitialized) {
            // Sign-matched with BackCameraOrientationMath.extractPitchAndRollFromGravity:
            // +wx pitches back camera (-Z) upward; -wz rolls phone clockwise.
            val pitchRateDegPerSec = wx * RAD_TO_DEG
            val rollRateDegPerSec = -wz * RAD_TO_DEG
            fusedAltDeg = (fusedAltDeg + pitchRateDegPerSec * dt).coerceIn(-89.5, 89.5)
            fusedRollDeg = (fusedRollDeg + rollRateDegPerSec * dt).coerceIn(-90.0, 90.0)
        }
    }

    private fun handleMagnetometer(event: SensorEvent) {
        System.arraycopy(event.values, 0, geomagnetic, 0, 3)
        hasMagSample = true
        if (event.accuracy >= 0) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(event.accuracy)
        }
    }

    private fun handleAccelerometer(event: SensorEvent) {
        val ax = event.values[0].toDouble()
        val ay = event.values[1].toDouble()
        val az = event.values[2].toDouble()

        gravity[0] = event.values[0]
        gravity[1] = event.values[1]
        gravity[2] = event.values[2]
        hasGravitySample = true

        val (rawAltDeg, rawRollDeg) = BackCameraOrientationMath.extractPitchAndRollFromGravity(ax, ay, az)
        latestRawAccelAltDeg = rawAltDeg

        // If hardware TYPE_ROTATION_VECTOR is actively driving pose, accelerometer only feeds raw trace
        val rotationVectorActive = hasRotationSample && (event.timestamp - lastRotationVectorNs) <= 250_000_000L
        if (rotationVectorActive) return

        // Fallback complementary fusion when device lacks TYPE_ROTATION_VECTOR
        val dt = if (lastUpdateTimestampNs == 0L) {
            0.02
        } else {
            ((event.timestamp - lastUpdateTimestampNs) * 1e-9).coerceIn(0.005, 0.25)
        }

        if (gyroscope == null) {
            // Estimate angular speed from accelerometer pitch change if gyro absent
            val estSpeed = abs(rawAltDeg - fusedAltDeg) / dt
            smoothedAngularSpeedDegPerSec += 0.2 * (estSpeed - smoothedAngularSpeedDegPerSec)
        }

        if (!filterInitialized) {
            fusedAltDeg = rawAltDeg
            fusedRollDeg = rawRollDeg
        } else {
            val gyroTrust = if (gyroscope != null) {
                // Fast gravity re-anchor (0.45s) prevents gyro drift while smoothing linear accel spikes
                0.45 / (0.45 + dt)
            } else {
                0.0
            }
            fusedAltDeg = gyroTrust * fusedAltDeg + (1.0 - gyroTrust) * rawAltDeg
            fusedRollDeg = gyroTrust * fusedRollDeg + (1.0 - gyroTrust) * rawRollDeg
        }

        if (hasMagSample && SensorManager.getRotationMatrix(rotMatrix, null, gravity, geomagnetic)) {
            val magPose = BackCameraOrientationMath.extractFromRotationMatrix(rotMatrix, magneticDeclinationDeg)
            fusedAzimuthDeg = magPose.azimuthDeg
        }

        stepFiltersAndEmit(event.timestamp)
    }

    private fun stepFiltersAndEmit(timestampNs: Long) {
        val dt = if (lastUpdateTimestampNs == 0L) {
            0.02
        } else {
            ((timestampNs - lastUpdateTimestampNs) * 1e-9).coerceIn(0.005, 0.25)
        }
        lastUpdateTimestampNs = timestampNs

        if (!filterInitialized) {
            trackingAltDeg = fusedAltDeg
            trackingRollDeg = fusedRollDeg
            dampedAltDeg = fusedAltDeg
            filterInitialized = true
        }
        if (!azInitialized && (hasRotationSample || hasMagSample)) {
            trackingAzimuthDeg = fusedAzimuthDeg
            dampedAzimuthDeg = fusedAzimuthDeg
            azInitialized = true
        }

        // Compute angular gap between live fused orientation and damped state
        val altErrorDeg = fusedAltDeg - dampedAltDeg
        val azErrorDeg = BackCameraOrientationMath.wrapSignedDegrees(fusedAzimuthDeg - dampedAzimuthDeg)
        val combinedErrorDeg = hypot(altErrorDeg, azErrorDeg * 0.65)

        val (effectiveTau, isSlewing) = BackCameraOrientationMath.computeAdaptiveTauSec(
            userTauSec = dampingTauSec,
            angularSpeedDegPerSec = smoothedAngularSpeedDegPerSec,
            trackingErrorDeg = combinedErrorDeg
        )

        // Path 1: Fast AR Viewfinder Tracking (0.05s while slewing, 0.20s light tremor smoothing when steady)
        val trackTau = if (isSlewing) 0.05 else 0.20
        val trackAlpha = dt / (trackTau + dt)
        trackingAltDeg += trackAlpha * (fusedAltDeg - trackingAltDeg)
        trackingRollDeg += trackAlpha * (fusedRollDeg - trackingRollDeg)
        if (azInitialized) {
            val dTrackAz = BackCameraOrientationMath.wrapSignedDegrees(fusedAzimuthDeg - trackingAzimuthDeg)
            trackingAzimuthDeg = BackCameraOrientationMath.normalizeAzimuth(trackingAzimuthDeg + trackAlpha * dTrackAz)
        }

        // Path 2: Adaptive Dampened Sighting Filter (full user tau when holding steady, zero DC bias)
        val dampAlpha = dt / (effectiveTau + dt)
        dampedAltDeg += dampAlpha * altErrorDeg
        if (azInitialized) {
            dampedAzimuthDeg = BackCameraOrientationMath.normalizeAzimuth(dampedAzimuthDeg + dampAlpha * azErrorDeg)
        }

        // Track RMS pitch stability over sliding window (in arcminutes)
        if (stabilityWindow.size >= 30) stabilityWindow.removeFirst()
        stabilityWindow.addLast(dampedAltDeg)
        val jitterArcMin = computeRmsArcMin(stabilityWindow)

        // Emit at ~30 Hz for smooth HUD & AR canvas rendering without main-thread churn
        if (timestampNs - lastEmitNs >= 33_000_000L) {
            lastEmitNs = timestampNs
            if (rawWave.size >= 60) rawWave.removeFirst()
            rawWave.addLast(latestRawAccelAltDeg.toFloat())
            if (dampedWave.size >= 60) dampedWave.removeFirst()
            dampedWave.addLast(dampedAltDeg.toFloat())

            _telemetry.value = SensorTelemetry(
                rawAltitudeDeg = latestRawAccelAltDeg,
                fusedAltitudeDeg = fusedAltDeg,
                trackingAltitudeDeg = trackingAltDeg,
                dampenedAltitudeDeg = dampedAltDeg,
                rollDeg = trackingRollDeg,
                trackingAzimuthDeg = trackingAzimuthDeg,
                azimuthDeg = dampedAzimuthDeg,
                jitterArcMin = jitterArcMin,
                isStable = !isSlewing && jitterArcMin < 4.5 && abs(trackingRollDeg) < 8.0,
                isSlewing = isSlewing,
                angularSpeedDegPerSec = smoothedAngularSpeedDegPerSec,
                effectiveTauSec = effectiveTau,
                compassAccuracy = compassAccuracy,
                hasRotationVector = rotationVector != null,
                hasAccelerometer = accelerometer != null,
                hasGyroscope = gyroscope != null,
                hasMagnetometer = magnetometer != null,
                dampingTauSec = dampingTauSec,
                rawHistory = rawWave.toList(),
                dampedHistory = dampedWave.toList()
            )
        }
    }

    private fun computeRmsArcMin(samples: ArrayDeque<Double>): Double {
        if (samples.size < 4) return 0.0
        val mean = samples.average()
        var sumSq = 0.0
        for (v in samples) {
            val diff = v - mean
            sumSq += diff * diff
        }
        val stdDevDeg = sqrt(sumSq / samples.size)
        return stdDevDeg * 60.0
    }

    companion object {
        private const val RAD_TO_DEG = 180.0 / PI
    }
}
