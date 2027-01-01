package com.example.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import com.example.diagnostics.DiagnosticLogger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Tells the user how trustworthy the phone's built-in compass is right now.
// If it's low, waving the phone in a figure-8 usually wakes it up.
enum class CompassAccuracy(val shortLabel: String, val needsFigureEight: Boolean) {
    UNKNOWN("MAG —", false),
    UNRELIABLE("MAG CAL", true),
    LOW("MAG LOW", true),
    MEDIUM("MAG MED", false),
    HIGH("MAG OK", false);

    companion object {
        // Turns Android's number code into one of our easy labels above.
        fun fromSensorStatus(status: Int): CompassAccuracy = when (status) {
            SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> HIGH
            SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> MEDIUM
            SensorManager.SENSOR_STATUS_ACCURACY_LOW -> LOW
            SensorManager.SENSOR_STATUS_UNRELIABLE -> UNRELIABLE
            else -> UNKNOWN
        }
    }
}

// Where the back camera is pointing in 3D space:
// height above the horizon, true compass direction, and sideways tilt (roll).
data class BackCameraPose(
    val altitudeDeg: Double,
    val azimuthDeg: Double,
    val rollDeg: Double,
    // Full -180..+180° roll around the camera optical axis so 180° Shot B flips are never clamped.
    val opticalRollDeg: Double = rollDeg
)

// Small thread-safe history of recent phone tilts so Optical Lock can match
// each camera photo to the phone's exact angle at the moment the shutter fired.
class PoseHistoryBuffer(private val maxSamples: Int = 96) {
    private data class TimedPose(val timestampNs: Long, val pose: BackCameraPose)

    private val lock = Any()
    private val samples = ArrayDeque<TimedPose>(maxSamples)

    fun add(timestampNs: Long, pose: BackCameraPose) {
        synchronized(lock) {
            if (samples.isNotEmpty() && timestampNs <= samples.last().timestampNs) return
            if (samples.size >= maxSamples) samples.removeFirst()
            samples.addLast(TimedPose(timestampNs, pose))
        }
    }

    fun clear() {
        synchronized(lock) {
            samples.clear()
        }
    }

    fun latestTimestampNs(): Long? = synchronized(lock) {
        samples.lastOrNull()?.timestampNs
    }

    /**
     * Looks up (and smoothly blends between) the two nearest sensor poses around [targetTimestampNs].
     * Returns null if the camera uses a different clock base (> 2 seconds outside our buffer).
     */
    fun sampleAt(targetTimestampNs: Long): BackCameraPose? {
        synchronized(lock) {
            if (samples.isEmpty()) return null
            val first = samples.first()
            val last = samples.last()
            val maxClockGapNs = 2_000_000_000L
            if (targetTimestampNs < first.timestampNs - maxClockGapNs ||
                targetTimestampNs > last.timestampNs + maxClockGapNs
            ) {
                return null
            }
            if (targetTimestampNs <= first.timestampNs) return first.pose
            if (targetTimestampNs >= last.timestampNs) return last.pose

            var prev = first
            for (i in 1 until samples.size) {
                val curr = samples[i]
                if (curr.timestampNs >= targetTimestampNs) {
                    val span = (curr.timestampNs - prev.timestampNs).toDouble()
                    if (span <= 0.0) return curr.pose
                    val t = ((targetTimestampNs - prev.timestampNs) / span).coerceIn(0.0, 1.0)
                    val dAz = BackCameraOrientationMath.wrapSignedDegrees(curr.pose.azimuthDeg - prev.pose.azimuthDeg)
                    val dOptRoll = BackCameraOrientationMath.wrapSignedDegrees(curr.pose.opticalRollDeg - prev.pose.opticalRollDeg)
                    return BackCameraPose(
                        altitudeDeg = prev.pose.altitudeDeg + t * (curr.pose.altitudeDeg - prev.pose.altitudeDeg),
                        azimuthDeg = BackCameraOrientationMath.normalizeAzimuth(prev.pose.azimuthDeg + t * dAz),
                        rollDeg = prev.pose.rollDeg + t * (curr.pose.rollDeg - prev.pose.rollDeg),
                        opticalRollDeg = BackCameraOrientationMath.wrapSignedDegrees(prev.pose.opticalRollDeg + t * dOptRoll)
                    )
                }
                prev = curr
            }
            return last.pose
        }
    }
}

/**
 * Detects when camera frames come from a different clock base than the IMU
 * (e.g. non-REALTIME / UNKNOWN camera timestamp sources) and tracks a tightened
 * nanosecond offset to map camera shutter times into the IMU pose buffer.
 */
class CameraClockOffsetTracker(
    private val maxClockGapNs: Long = MAX_CLOCK_GAP_NS,
    private val estimatedPipelineLatencyNs: Long = ESTIMATED_PIPELINE_LATENCY_NS,
    private val relockMismatchStreak: Int = RELOCK_MISMATCH_STREAK
) {
    private val lock = Any()
    private var seenRealtime: Boolean = false
    private var offsetActiveInternal: Boolean = false
    private var offsetNsInternal: Long = 0L
    private var minObservedDeltaNs: Long = 0L
    private var mismatchStreak: Int = 0
    private var relockCountInternal: Int = 0

    val isOffsetActive: Boolean
        get() = synchronized(lock) { offsetActiveInternal }

    val offsetNs: Long
        get() = synchronized(lock) { offsetNsInternal }

    val relockCount: Int
        get() = synchronized(lock) { relockCountInternal }

    data class Snapshot(
        val offsetActive: Boolean,
        val offsetNs: Long,
        val relockCount: Int,
        val mismatchStreak: Int,
        val seenRealtime: Boolean
    ) {
        val mode: String get() = if (offsetActive) "locked_offset" else "pass_through"
    }

    fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(
            offsetActive = offsetActiveInternal,
            offsetNs = offsetNsInternal,
            relockCount = relockCountInternal,
            mismatchStreak = mismatchStreak,
            seenRealtime = seenRealtime
        )
    }

    fun alignToImuClock(cameraTimestampNs: Long, imuNowNs: Long): Long {
        if (cameraTimestampNs <= 0L || imuNowNs <= 0L) return cameraTimestampNs
        synchronized(lock) {
            val rawDeltaNs = imuNowNs - cameraTimestampNs

            if (!offsetActiveInternal) {
                if (abs(rawDeltaNs) <= maxClockGapNs) {
                    seenRealtime = true
                    mismatchStreak = 0
                    return cameraTimestampNs
                }
                if (!seenRealtime) {
                    lockOffset(rawDeltaNs)
                    return cameraTimestampNs + offsetNsInternal
                }
                mismatchStreak += 1
                if (mismatchStreak >= relockMismatchStreak) {
                    lockOffset(rawDeltaNs)
                    return cameraTimestampNs + offsetNsInternal
                }
                return cameraTimestampNs
            }

            val alignedTs = cameraTimestampNs + offsetNsInternal
            val alignedDeltaNs = imuNowNs - alignedTs
            if (abs(alignedDeltaNs) > maxClockGapNs) {
                mismatchStreak += 1
                if (mismatchStreak >= relockMismatchStreak) {
                    if (abs(rawDeltaNs) <= maxClockGapNs) {
                        clearOffsetLocked()
                        seenRealtime = true
                        return cameraTimestampNs
                    }
                    lockOffset(rawDeltaNs)
                    return cameraTimestampNs + offsetNsInternal
                }
                return alignedTs
            }

            mismatchStreak = 0
            if (rawDeltaNs < minObservedDeltaNs) {
                minObservedDeltaNs = rawDeltaNs
                offsetNsInternal = rawDeltaNs - estimatedPipelineLatencyNs
            }
            return cameraTimestampNs + offsetNsInternal
        }
    }

    fun reset() {
        synchronized(lock) {
            seenRealtime = false
            offsetActiveInternal = false
            offsetNsInternal = 0L
            minObservedDeltaNs = 0L
            mismatchStreak = 0
            relockCountInternal = 0
        }
    }

    private fun lockOffset(rawDeltaNs: Long) {
        offsetActiveInternal = true
        minObservedDeltaNs = rawDeltaNs
        offsetNsInternal = rawDeltaNs - estimatedPipelineLatencyNs
        mismatchStreak = 0
        relockCountInternal += 1
    }

    private fun clearOffsetLocked() {
        if (offsetActiveInternal) {
            relockCountInternal += 1
        }
        offsetActiveInternal = false
        offsetNsInternal = 0L
        minObservedDeltaNs = 0L
        mismatchStreak = 0
    }

    companion object {
        const val MAX_CLOCK_GAP_NS: Long = 2_000_000_000L
        const val ESTIMATED_PIPELINE_LATENCY_NS: Long = 65_000_000L
        const val RELOCK_MISMATCH_STREAK: Int = 2
    }
}

/**
 * Simple 3D direction math for pointing the back camera at the sky.
 * Also includes smart smoothing so the sky guide moves fast when you turn
 * and stays calm when your hands are holding still.
 */
object BackCameraOrientationMath {
    // Number we multiply by to turn radians into degrees.
    private const val RAD_TO_DEG = 180.0 / PI

    /**
     * Reads where the back camera is aiming out of Android's 3x3 tilt grid.
     * Turns magnetic north into true north by adding your area's declination.
     */
    fun extractFromRotationMatrix(
        rMat: FloatArray,
        magneticDeclinationDeg: Double
    ): BackCameraPose {
        require(rMat.size >= 9) { "Rotation matrix must have at least 9 elements" }
        // Point straight out the back camera lens and ask where it hits East, North, and Up.
        val east = -rMat[2].toDouble()
        val north = -rMat[5].toDouble()
        val up = -rMat[8].toDouble()

        val altitudeDeg = (asin(up.coerceIn(-1.0, 1.0)) * RAD_TO_DEG).coerceIn(-89.5, 89.5)

        // Find the compass direction of the back camera. If aiming almost straight up,
        // use the bottom edge of the phone so the compass doesn't spin wildly.
        val horizMag = hypot(east, north)
        val magAzimuthDeg = if (horizMag > 1e-4) {
            atan2(east, north) * RAD_TO_DEG
        } else {
            atan2(-rMat[1].toDouble(), -rMat[4].toDouble()) * RAD_TO_DEG
        }
        val trueAzimuthDeg = normalizeAzimuth(magAzimuthDeg + magneticDeclinationDeg)

        // Full -180..+180° roll around optical axis (0° upright, ±180° upside-down portrait for Shot B).
        val opticalRollDeg = wrapSignedDegrees(atan2(-rMat[6].toDouble(), rMat[7].toDouble()) * RAD_TO_DEG)
        // Clamped roll kept for legacy horizon-level warnings.
        val rollDeg = opticalRollDeg.coerceIn(-90.0, 90.0)

        return BackCameraPose(
            altitudeDeg = altitudeDeg,
            azimuthDeg = trueAzimuthDeg,
            rollDeg = rollDeg,
            opticalRollDeg = opticalRollDeg
        )
    }

    /**
     * Backup way to find tilt up/down and sideways roll using just gravity
     * (from the phone's accelerometer, like a digital bubble level).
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
     * Full -180..+180° optical-axis roll from gravity alone (0° upright, ±180° upside-down portrait).
     */
    fun extractOpticalRollFromGravity(ax: Double, ay: Double): Double =
        wrapSignedDegrees(atan2(-ax, ay) * RAD_TO_DEG)

    /**
     * Degrees away from the nearest portrait-level axis (0° upright OR ±180° upside-down).
     * Returns 0° when dead-level upright or inverted, and 90° when held sideways.
     */
    fun portraitLevelErrorDeg(opticalRollDeg: Double): Double {
        val wrapped = wrapSignedDegrees(opticalRollDeg)
        return min(abs(wrapped), abs(abs(wrapped) - 180.0))
    }

    /**
     * Hysteresis check for flipping the viewfinder display & AR text right-side up
     * when the user turns the phone upside-down (Shot B). Switches at >=120° / <=60°
     * so holding near sideways (90°) never flickers.
     */
    fun updateInvertedPortraitState(
        opticalRollDeg: Double,
        currentlyInverted: Boolean
    ): Boolean {
        val absRoll = abs(wrapSignedDegrees(opticalRollDeg))
        return when {
            absRoll >= 120.0 -> true
            absRoll <= 60.0 -> false
            else -> currentlyInverted
        }
    }

    /**
     * Smart shock-absorber math:
     * - When you swing the phone fast, smoothing drops way down so the screen keeps up.
     * - When you hold still on a star, full smoothing kicks in to calm shaky hands
     *   and gentle boat rocking without dragging the reading away from true level.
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
     * Figures out how many degrees tall the sky looks through your phone's back lens.
     * That way the overlay dots line up with the real stars on camera.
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
                // Tall screen: we see the full height of the camera chip, cropped on the sides.
                sensorVertMm
            } else {
                // Wider screen: we see the full width of the camera chip, cropped top and bottom.
                sensorHorizMm * viewAspect
            }
        } else {
            sensorVertMm
        }

        val vFovDeg = 2.0 * atan(effectiveVertMm / (2.0 * focalLengthMm.toDouble())) * RAD_TO_DEG
        return vFovDeg.coerceIn(20.0, 110.0)
    }

    /**
     * Exact 3D East-North-Up tangent-plane projection for placing a celestial body on the
     * camera's pinhole viewport without flat small-angle distortion at high altitudes.
     * Returns right/up dot products in camera frame (unrolled), forwardDot (cos of angular
     * separation), exact great-circle angular distance, and tangent ratios when in front.
     */
    data class SkyTangentProjection(
        val rightDot: Double,
        val upDot: Double,
        val forwardDot: Double,
        val angularDistanceDeg: Double,
        val xOverZ: Double,
        val yOverZ: Double
    ) {
        val isInFront: Boolean get() = forwardDot > 0.05
    }

    fun projectSkyBodyToTangentPlane(
        cameraAltDeg: Double,
        cameraAzDeg: Double,
        bodyAltDeg: Double,
        bodyAzDeg: Double
    ): SkyTangentProjection {
        val cAlt = cameraAltDeg * (PI / 180.0)
        val cAz = cameraAzDeg * (PI / 180.0)
        val bAlt = bodyAltDeg * (PI / 180.0)
        val bAz = bodyAzDeg * (PI / 180.0)

        val cosCAlt = cos(cAlt)
        val sinCAlt = sin(cAlt)
        val cosCAz = cos(cAz)
        val sinCAz = sin(cAz)

        // Camera forward, right (East when facing North), and up basis vectors in ENU frame.
        val fx = cosCAlt * sinCAz
        val fy = cosCAlt * cosCAz
        val fz = sinCAlt

        val rx = cosCAz
        val ry = -sinCAz
        val rz = 0.0

        val ux = -sinCAlt * sinCAz
        val uy = -sinCAlt * cosCAz
        val uz = cosCAlt

        val cosBAlt = cos(bAlt)
        val bx = cosBAlt * sin(bAz)
        val by = cosBAlt * cos(bAz)
        val bz = sin(bAlt)

        val rightDot = bx * rx + by * ry + bz * rz
        val upDot = bx * ux + by * uy + bz * uz
        val forwardDot = bx * fx + by * fy + bz * fz

        val angularDistanceDeg = acos(forwardDot.coerceIn(-1.0, 1.0)) * RAD_TO_DEG
        val safeZ = if (forwardDot > 0.05) forwardDot else 0.05
        return SkyTangentProjection(
            rightDot = rightDot,
            upDot = upDot,
            forwardDot = forwardDot,
            angularDistanceDeg = angularDistanceDeg,
            xOverZ = rightDot / safeZ,
            yOverZ = upDot / safeZ
        )
    }

    /**
     * Computes the exact angular radius (in degrees) of the drawn center aiming circle
     * (minDim * 0.24f) so Closest hit-testing matches the rendered ring pixel-for-pixel.
     */
    fun computeReticleAngularRadiusDeg(
        viewWidthPx: Float,
        viewHeightPx: Float,
        verticalFovDeg: Double,
        zoomRatio: Double
    ): Double {
        if (viewWidthPx <= 1f || viewHeightPx <= 1f) {
            return (verticalFovDeg.coerceIn(20.0, 110.0) * 0.18) / zoomRatio.coerceIn(1.0, 12.0)
        }
        val minDim = min(viewWidthPx, viewHeightPx).toDouble()
        val reticleRadiusPx = minDim * 0.24
        val halfVFovRad = (verticalFovDeg.coerceIn(20.0, 110.0) * 0.5) * (PI / 180.0)
        val focalLengthPx = (viewHeightPx.toDouble() * 0.5) * zoomRatio.coerceIn(1.0, 12.0) / tan(halfVFovRad)
        return atan(reticleRadiusPx / focalLengthPx.coerceAtLeast(1.0)) * RAD_TO_DEG
    }

    // Keeps any compass angle inside 0° to 360° (no -10° or 370°).
    fun normalizeAzimuth(deg: Double): Double {
        var a = deg % 360.0
        if (a < 0.0) a += 360.0
        return a
    }

    // Finds the shortest turn between two compass angles (between -180° and +180°).
    fun wrapSignedDegrees(delta: Double): Double {
        var d = delta % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }
}

// All live sensor readings bundled together for the screen to show.
data class SensorTelemetry(
    val rawAltitudeDeg: Double = 0.0,
    val fusedAltitudeDeg: Double = 0.0,
    val fusedRollDeg: Double = 0.0,
    val fusedAzimuthDeg: Double = 0.0,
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
    val hasGameRotationVector: Boolean = false,
    val hasGravitySensor: Boolean = false,
    val hasAccelerometer: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = false,
    val dampingTauSec: Double = 1.2,
    val magneticDeclinationDeg: Double = 0.0,
    val opticalRollDeg: Double = 0.0,
    // Circularly smoothed -180..+180° roll so the reticle & degree bars stay level upside-down.
    val trackingOpticalRollDeg: Double = opticalRollDeg,
    val accelNormMps2: Double = STANDARD_GRAVITY_MPS2,
    val gyroNormRadPerSec: Double = 0.0,
    val latestTimestampNs: Long = 0L,
    val rawHistory: List<Float> = emptyList(),
    val dampedHistory: List<Float> = emptyList()
)

/**
 * Listens to the phone's built-in tilt, spin, gravity, and compass sensors.
 * Combines them into two steady streams:
 *  1) Fast tracking so the AR star dots never lag while you move.
 *  2) Smooth damped readings so hand shake doesn't ruin your height shot.
 */
class SextantSensorEngine(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gameRotationVector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val gravitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val magnetometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val _telemetry = MutableStateFlow(
        SensorTelemetry(
            hasRotationVector = rotationVector != null,
            hasGameRotationVector = gameRotationVector != null,
            hasGravitySensor = gravitySensor != null,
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

    // Scratch arrays that hold the latest raw readings from each hardware chip.
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private val rotMatrix = FloatArray(9)
    private val gameRotMatrix = FloatArray(9)
    private var hasGravitySample = false
    private var hasMagSample = false
    private var hasRotationSample = false
    private var hasGameRotationSample = false
    private var lastRotationVectorNs: Long = 0L
    private var lastGameRotationNs: Long = 0L
    private var lastGravitySensorNs: Long = 0L
    private var gravityAltDeg: Double = 0.0
    private var gravityRollDeg: Double = 0.0
    private val poseHistory = PoseHistoryBuffer()
    private val cameraClockTracker = CameraClockOffsetTracker()
    @Volatile
    private var loggedClockOffsetActive: Boolean = false

    private var lastGyroTimestampNs: Long = 0L
    private var lastUpdateTimestampNs: Long = 0L
    private var lastMagUt: Double = Double.NaN
    private var lastLoggedRelockCount: Int = 0

    // How fast you are currently turning the phone (degrees per second).
    private var smoothedAngularSpeedDegPerSec: Double = 0.0

    // Latest un-smoothed readings from the sensors.
    private var latestRawAccelAltDeg: Double = 0.0
    private var latestAccelNormMps2: Double = STANDARD_GRAVITY_MPS2
    private var latestGyroNormRadPerSec: Double = 0.0
    private var fusedAltDeg: Double = 0.0
    private var fusedRollDeg: Double = 0.0
    private var fusedOpticalRollDeg: Double = 0.0
    private var fusedAzimuthDeg: Double = 0.0

    // Fast path used to draw the sky overlay smoothly while panning.
    private var trackingAltDeg: Double = 0.0
    private var trackingRollDeg: Double = 0.0
    private var trackingOpticalRollDeg: Double = 0.0
    private var trackingAzimuthDeg: Double = 0.0

    // Calm, smoothed path used when taking the actual sextant reading.
    private var dampedAltDeg: Double = 0.0
    private var dampedAzimuthDeg: Double = 0.0
    private var filterInitialized = false
    private var azInitialized = false

    // Short rolling lists for measuring hand steadiness and drawing the wiggle graph.
    private val stabilityWindow = ArrayDeque<Double>(40)
    private val rawWave = ArrayDeque<Float>(60)
    private val dampedWave = ArrayDeque<Float>(60)
    private var lastEmitNs: Long = 0L

    // Runs sensor math on its own helper lane so the screen stays buttery smooth.
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var isStarted: Boolean = false

    // Lets the user pick how strong the shake-smoothing should be (in seconds).
    fun setDampingTau(tauSec: Double) {
        dampingTauSec = tauSec.coerceIn(0.15, 3.5)
        _telemetry.value = _telemetry.value.copy(dampingTauSec = dampingTauSec)
    }

    // Stores the local gap between Magnetic North and True North.
    fun setMagneticDeclination(declinationDeg: Double) {
        magneticDeclinationDeg = declinationDeg.coerceIn(-45.0, 45.0)
    }

    // Turns on the phone sensors on a background lane.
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
            lastGameRotationNs = 0L
            lastGravitySensorNs = 0L
            hasRotationSample = false
            hasGameRotationSample = false
            poseHistory.clear()
            cameraClockTracker.reset()
            loggedClockOffsetActive = false
            gameRotationVector?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
            gravitySensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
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

    // Returns the phone's exact interpolated tilt at a camera frame's shutter timestamp.
    fun samplePoseAtTimestampNs(targetTimestampNs: Long): BackCameraPose? {
        val imuNowNs = poseHistory.latestTimestampNs() ?: return null
        val before = cameraClockTracker.snapshot()
        val alignedNs = cameraClockTracker.alignToImuClock(targetTimestampNs, imuNowNs)
        val after = cameraClockTracker.snapshot()
        val offsetActive = after.offsetActive
        val relocked = after.relockCount != lastLoggedRelockCount
        if (relocked) lastLoggedRelockCount = after.relockCount
        DiagnosticLogger.logCameraClock(after.mode, after.offsetNs, relocked)
        if (offsetActive != loggedClockOffsetActive) {
            loggedClockOffsetActive = offsetActive
            if (offsetActive) {
                Log.i(
                    DiagnosticLogger.TAG_CAMERA,
                    "Detected non-REALTIME camera clock; applying offset ${cameraClockTracker.offsetNs / 1_000_000L} ms"
                )
            } else {
                Log.i(DiagnosticLogger.TAG_CAMERA, "Camera clock returned to REALTIME base; cleared offset")
            }
        }
        val pose = poseHistory.sampleAt(alignedNs)
        if (pose == null) {
            DiagnosticLogger.logFallback(
                "pose_lookup_miss",
                "cameraTs=$targetTimestampNs alignedTs=$alignedNs imuNow=$imuNowNs mode=${after.mode} prev=${before.mode}"
            )
        }
        return pose
    }

    // Captures a single hardware-timestamped IMU snapshot for stillness gating and benchmark tests.
    fun currentBurstSample(): BurstImuSample {
        val snap = _telemetry.value
        return BurstImuSample(
            timestampNs = if (snap.latestTimestampNs > 0L) snap.latestTimestampNs else System.nanoTime(),
            altitudeDeg = snap.fusedAltitudeDeg,
            azimuthDeg = snap.fusedAzimuthDeg,
            opticalRollDeg = snap.opticalRollDeg,
            accelNormMps2 = snap.accelNormMps2,
            gyroNormRadPerSec = snap.gyroNormRadPerSec,
            hasAccel = snap.hasAccelerometer,
            hasGyro = snap.hasGyroscope,
            fromOpticalLock = false
        )
    }

    // Turns off the sensors and cleans up the background lane to save battery.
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

    // Android calls this whenever the compass accuracy gets better or worse.
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor == null) return
        if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD ||
            (sensor.type == Sensor.TYPE_ROTATION_VECTOR && compassAccuracy == CompassAccuracy.UNKNOWN)
        ) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(accuracy)
            _telemetry.value = _telemetry.value.copy(compassAccuracy = compassAccuracy)
            Log.d(DiagnosticLogger.TAG_SENSOR, "Compass accuracy ${compassAccuracy.shortLabel}")
        }
    }

    // Routes each fresh sensor chip update to its own helper below.
    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> handleGameRotationVector(event)
            Sensor.TYPE_GRAVITY -> handleGravity(event)
            Sensor.TYPE_ROTATION_VECTOR -> handleRotationVector(event)
            Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event)
            Sensor.TYPE_GYROSCOPE -> handleGyroscope(event)
            Sensor.TYPE_MAGNETIC_FIELD -> handleMagnetometer(event)
        }
    }

    // Magnet-free gyro + accelerometer tilt (immune to nearby metal, house wiring, or cases).
    // Uses true Earth gravity to cancel gyro drift whenever you hold steady.
    private fun handleGameRotationVector(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(gameRotMatrix, event.values)
        val pose = BackCameraOrientationMath.extractFromRotationMatrix(gameRotMatrix, 0.0)
        hasGameRotationSample = true
        lastGameRotationNs = event.timestamp

        var alt = pose.altitudeDeg
        var roll = pose.rollDeg
        var optRoll = pose.opticalRollDeg
        val freshGravity = (event.timestamp - lastGravitySensorNs) <= 250_000_000L
        if (freshGravity) {
            // Smoothly ramp gravity anchoring as motion slows so there's never a sudden jump.
            val stillWeight = ((3.5 - smoothedAngularSpeedDegPerSec) / 3.0).coerceIn(0.0, 1.0)
            val gBlend = 0.30 * stillWeight
            if (gBlend > 0.0) {
                alt = alt * (1.0 - gBlend) + gravityAltDeg * gBlend
                roll = roll * (1.0 - gBlend) + gravityRollDeg * gBlend
                val dOpt = BackCameraOrientationMath.wrapSignedDegrees(gravityOpticalRollDeg - optRoll)
                optRoll = BackCameraOrientationMath.wrapSignedDegrees(optRoll + dOpt * gBlend)
            }
        }
        fusedAltDeg = alt
        fusedRollDeg = roll
        fusedOpticalRollDeg = optRoll

        if (!hasGravitySample) {
            latestRawAccelAltDeg = alt
        }

        stepFiltersAndEmit(event.timestamp)
    }

    private var gravityOpticalRollDeg: Double = 0.0

    // Clean fused Earth gravity vector for anchoring altitude and roll when steady.
    private fun handleGravity(event: SensorEvent) {
        val gx = event.values[0].toDouble()
        val gy = event.values[1].toDouble()
        val gz = event.values[2].toDouble()
        val (gAlt, gRoll) = BackCameraOrientationMath.extractPitchAndRollFromGravity(gx, gy, gz)
        gravityAltDeg = gAlt
        gravityRollDeg = gRoll
        gravityOpticalRollDeg = BackCameraOrientationMath.extractOpticalRollFromGravity(gx, gy)
        lastGravitySensorNs = event.timestamp
    }

    // Handles Android's 9-axis sensor: always drives compass heading (azimuth),
    // and only drives altitude/roll if the magnet-free game rotation vector is unavailable.
    private fun handleRotationVector(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
        val pose = BackCameraOrientationMath.extractFromRotationMatrix(rotMatrix, magneticDeclinationDeg)
        hasRotationSample = true
        lastRotationVectorNs = event.timestamp

        if (compassAccuracy == CompassAccuracy.UNKNOWN && event.accuracy >= 0) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(event.accuracy)
        }

        fusedAzimuthDeg = pose.azimuthDeg

        val gameRotActive = hasGameRotationSample && (event.timestamp - lastGameRotationNs) <= 250_000_000L
        if (!gameRotActive) {
            if (!hasGravitySample) {
                latestRawAccelAltDeg = pose.altitudeDeg
            }
            fusedAltDeg = pose.altitudeDeg
            fusedRollDeg = pose.rollDeg
            fusedOpticalRollDeg = pose.opticalRollDeg
            stepFiltersAndEmit(event.timestamp)
        }
    }

    // Measures how fast the phone is spinning so our smart smoothing knows if you are panning.
    private fun handleGyroscope(event: SensorEvent) {
        val wx = event.values[0].toDouble()
        val wy = event.values[1].toDouble()
        val wz = event.values[2].toDouble()

        val gyroNorm = sqrt(wx * wx + wy * wy + wz * wz)
        latestGyroNormRadPerSec = gyroNorm
        val speedDegPerSec = gyroNorm * RAD_TO_DEG
        // React fast when you start moving, and calm down gradually when you stop.
        val speedAlpha = if (speedDegPerSec > smoothedAngularSpeedDegPerSec) 0.35 else 0.12
        smoothedAngularSpeedDegPerSec += speedAlpha * (speedDegPerSec - smoothedAngularSpeedDegPerSec)

        if (lastGyroTimestampNs == 0L) {
            lastGyroTimestampNs = event.timestamp
            return
        }
        val dt = (event.timestamp - lastGyroTimestampNs) * 1e-9
        lastGyroTimestampNs = event.timestamp
        if (dt <= 0.0 || dt > 0.5) return

        // Backup: only add up gyro spin directly if both rotation sensors are missing or quiet.
        val gameRotActive = hasGameRotationSample && (event.timestamp - lastGameRotationNs) <= 250_000_000L
        val rotActive = hasRotationSample && (event.timestamp - lastRotationVectorNs) <= 250_000_000L
        val usingFallbackFusion = !gameRotActive && !rotActive
        if (usingFallbackFusion && filterInitialized) {
            val pitchRateDegPerSec = wx * RAD_TO_DEG
            val rollRateDegPerSec = -wz * RAD_TO_DEG
            fusedAltDeg = (fusedAltDeg + pitchRateDegPerSec * dt).coerceIn(-89.5, 89.5)
            fusedRollDeg = (fusedRollDeg + rollRateDegPerSec * dt).coerceIn(-90.0, 90.0)
            fusedOpticalRollDeg = BackCameraOrientationMath.wrapSignedDegrees(fusedOpticalRollDeg + rollRateDegPerSec * dt)
        }
    }

    // Saves the latest compass/magnetic field sample and updates accuracy badge.
    private fun handleMagnetometer(event: SensorEvent) {
        System.arraycopy(event.values, 0, geomagnetic, 0, 3)
        hasMagSample = true
        if (event.accuracy >= 0) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(event.accuracy)
        }
        val bx = event.values[0]
        val by = event.values[1]
        val bz = event.values[2]
        lastMagUt = kotlin.math.sqrt((bx * bx + by * by + bz * bz).toDouble())
        DiagnosticLogger.offerMagSample(bx, by, bz, compassAccuracy)
    }

    // Reads which way gravity pulls. If the main rotation sensor is working, this just
    // draws the wiggly "raw" line; otherwise it acts as the backup tilt sensor.
    private fun handleAccelerometer(event: SensorEvent) {
        val ax = event.values[0].toDouble()
        val ay = event.values[1].toDouble()
        val az = event.values[2].toDouble()

        gravity[0] = event.values[0]
        gravity[1] = event.values[1]
        gravity[2] = event.values[2]
        latestAccelNormMps2 = sqrt(ax * ax + ay * ay + az * az)
        hasGravitySample = true

        val (rawAltDeg, rawRollDeg) = BackCameraOrientationMath.extractPitchAndRollFromGravity(ax, ay, az)
        val rawOptRollDeg = BackCameraOrientationMath.extractOpticalRollFromGravity(ax, ay)
        latestRawAccelAltDeg = rawAltDeg

        // Let the magnet-free game rotation or rotation vector stay in charge when fresh.
        val gameRotActive = hasGameRotationSample && (event.timestamp - lastGameRotationNs) <= 250_000_000L
        val rotationVectorActive = hasRotationSample && (event.timestamp - lastRotationVectorNs) <= 250_000_000L
        if (gameRotActive || rotationVectorActive) return

        // Backup blending when the phone lacks a built-in rotation sensor.
        val dt = if (lastUpdateTimestampNs == 0L) {
            0.02
        } else {
            ((event.timestamp - lastUpdateTimestampNs) * 1e-9).coerceIn(0.005, 0.25)
        }

        if (gyroscope == null) {
            // Guess turn speed from how fast gravity tilt is changing.
            val estSpeed = abs(rawAltDeg - fusedAltDeg) / dt
            smoothedAngularSpeedDegPerSec += 0.2 * (estSpeed - smoothedAngularSpeedDegPerSec)
        }

        if (!filterInitialized) {
            fusedAltDeg = rawAltDeg
            fusedRollDeg = rawRollDeg
            fusedOpticalRollDeg = rawOptRollDeg
        } else {
            val gyroTrust = if (gyroscope != null) {
                // Blend mostly gyro for smoothness, with gravity gently pulling it back to true level.
                0.45 / (0.45 + dt)
            } else {
                0.0
            }
            fusedAltDeg = gyroTrust * fusedAltDeg + (1.0 - gyroTrust) * rawAltDeg
            fusedRollDeg = gyroTrust * fusedRollDeg + (1.0 - gyroTrust) * rawRollDeg
            val dOpt = BackCameraOrientationMath.wrapSignedDegrees(rawOptRollDeg - fusedOpticalRollDeg)
            fusedOpticalRollDeg = BackCameraOrientationMath.wrapSignedDegrees(fusedOpticalRollDeg + (1.0 - gyroTrust) * dOpt)
        }

        if (hasMagSample && SensorManager.getRotationMatrix(rotMatrix, null, gravity, geomagnetic)) {
            val magPose = BackCameraOrientationMath.extractFromRotationMatrix(rotMatrix, magneticDeclinationDeg)
            fusedAzimuthDeg = magPose.azimuthDeg
        }

        stepFiltersAndEmit(event.timestamp)
    }

    // Updates both the fast AR overlay angles and the extra-calm sextant reading,
    // then sends a fresh bundle to the screen about 30 times every second.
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
            trackingOpticalRollDeg = fusedOpticalRollDeg
            dampedAltDeg = fusedAltDeg
            filterInitialized = true
        }
        if (!azInitialized && (hasRotationSample || hasMagSample)) {
            trackingAzimuthDeg = fusedAzimuthDeg
            dampedAzimuthDeg = fusedAzimuthDeg
            azInitialized = true
        }

        // Save exact timestamped pose before emitting so camera frames match shutter time.
        poseHistory.add(
            timestampNs = timestampNs,
            pose = BackCameraPose(
                altitudeDeg = fusedAltDeg,
                azimuthDeg = fusedAzimuthDeg,
                rollDeg = fusedRollDeg,
                opticalRollDeg = fusedOpticalRollDeg
            )
        )

        // Measure how far apart the live angle and the smoothed angle are.
        val altErrorDeg = fusedAltDeg - dampedAltDeg
        val azErrorDeg = BackCameraOrientationMath.wrapSignedDegrees(fusedAzimuthDeg - dampedAzimuthDeg)
        val combinedErrorDeg = hypot(altErrorDeg, azErrorDeg * 0.65)

        val (effectiveTau, isSlewing) = BackCameraOrientationMath.computeAdaptiveTauSec(
            userTauSec = dampingTauSec,
            angularSpeedDegPerSec = smoothedAngularSpeedDegPerSec,
            trackingErrorDeg = combinedErrorDeg
        )

        // Lane 1: Fast tracking for the star dots on the camera screen.
        val trackTau = if (isSlewing) 0.05 else 0.20
        val trackAlpha = dt / (trackTau + dt)
        trackingAltDeg += trackAlpha * (fusedAltDeg - trackingAltDeg)
        trackingRollDeg += trackAlpha * (fusedRollDeg - trackingRollDeg)
        val dTrackOptRoll = BackCameraOrientationMath.wrapSignedDegrees(fusedOpticalRollDeg - trackingOpticalRollDeg)
        trackingOpticalRollDeg = BackCameraOrientationMath.wrapSignedDegrees(trackingOpticalRollDeg + trackAlpha * dTrackOptRoll)
        if (azInitialized) {
            val dTrackAz = BackCameraOrientationMath.wrapSignedDegrees(fusedAzimuthDeg - trackingAzimuthDeg)
            trackingAzimuthDeg = BackCameraOrientationMath.normalizeAzimuth(trackingAzimuthDeg + trackAlpha * dTrackAz)
        }

        // Lane 2: Extra-calm smoothing for taking a steady reading.
        val dampAlpha = dt / (effectiveTau + dt)
        dampedAltDeg += dampAlpha * altErrorDeg
        if (azInitialized) {
            dampedAzimuthDeg = BackCameraOrientationMath.normalizeAzimuth(dampedAzimuthDeg + dampAlpha * azErrorDeg)
        }

        // Keep the last 30 height samples to measure how shaky the phone is (in arcminutes).
        if (stabilityWindow.size >= 30) stabilityWindow.removeFirst()
        stabilityWindow.addLast(dampedAltDeg)
        val jitterArcMin = computeRmsArcMin(stabilityWindow)

        // Only push updates to the screen ~30 times per second so the app stays fast and smooth.
        if (timestampNs - lastEmitNs >= 33_000_000L) {
            lastEmitNs = timestampNs
            if (rawWave.size >= 60) rawWave.removeFirst()
            rawWave.addLast(latestRawAccelAltDeg.toFloat())
            if (dampedWave.size >= 60) dampedWave.removeFirst()
            dampedWave.addLast(dampedAltDeg.toFloat())

            DiagnosticLogger.offerSensorSample(
                timestampNs = timestampNs,
                accelNormMps2 = latestAccelNormMps2,
                gyroNormRadPerSec = latestGyroNormRadPerSec,
                pitchDeg = fusedAltDeg,
                rollDeg = fusedOpticalRollDeg,
                fusedAltDeg = fusedAltDeg,
                dampedAltDeg = dampedAltDeg,
                magUtValue = lastMagUt,
                compass = compassAccuracy
            )

            _telemetry.value = SensorTelemetry(
                rawAltitudeDeg = latestRawAccelAltDeg,
                fusedAltitudeDeg = fusedAltDeg,
                fusedRollDeg = fusedRollDeg,
                fusedAzimuthDeg = fusedAzimuthDeg,
                trackingAltitudeDeg = trackingAltDeg,
                dampenedAltitudeDeg = dampedAltDeg,
                rollDeg = trackingRollDeg,
                trackingAzimuthDeg = trackingAzimuthDeg,
                azimuthDeg = dampedAzimuthDeg,
                jitterArcMin = jitterArcMin,
                isStable = !isSlewing && jitterArcMin < 4.5 && BackCameraOrientationMath.portraitLevelErrorDeg(trackingOpticalRollDeg) < 8.0,
                isSlewing = isSlewing,
                angularSpeedDegPerSec = smoothedAngularSpeedDegPerSec,
                effectiveTauSec = effectiveTau,
                compassAccuracy = compassAccuracy,
                hasRotationVector = rotationVector != null,
                hasGameRotationVector = gameRotationVector != null,
                hasGravitySensor = gravitySensor != null,
                hasAccelerometer = accelerometer != null,
                hasGyroscope = gyroscope != null,
                hasMagnetometer = magnetometer != null,
                dampingTauSec = dampingTauSec,
                magneticDeclinationDeg = magneticDeclinationDeg,
                opticalRollDeg = fusedOpticalRollDeg,
                trackingOpticalRollDeg = trackingOpticalRollDeg,
                accelNormMps2 = latestAccelNormMps2,
                gyroNormRadPerSec = latestGyroNormRadPerSec,
                latestTimestampNs = timestampNs,
                rawHistory = rawWave.toList(),
                dampedHistory = dampedWave.toList()
            )
        }
    }

    // Measures how bouncy the recent height readings are (lower number = steadier hands).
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
