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
    val rollDeg: Double
)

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

        // Check if the phone is leaning left or right (positive = tilted clockwise).
        val rollDeg = (atan2(-rMat[6].toDouble(), rMat[7].toDouble()) * RAD_TO_DEG).coerceIn(-90.0, 90.0)

        return BackCameraPose(
            altitudeDeg = altitudeDeg,
            azimuthDeg = trueAzimuthDeg,
            rollDeg = rollDeg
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
 * Listens to the phone's built-in tilt, spin, gravity, and compass sensors.
 * Combines them into two steady streams:
 *  1) Fast tracking so the AR star dots never lag while you move.
 *  2) Smooth damped readings so hand shake doesn't ruin your height shot.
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

    // Scratch arrays that hold the latest raw readings from each hardware chip.
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private val rotMatrix = FloatArray(9)
    private var hasGravitySample = false
    private var hasMagSample = false
    private var hasRotationSample = false
    private var lastRotationVectorNs: Long = 0L

    private var lastGyroTimestampNs: Long = 0L
    private var lastUpdateTimestampNs: Long = 0L

    // How fast you are currently turning the phone (degrees per second).
    private var smoothedAngularSpeedDegPerSec: Double = 0.0

    // Latest un-smoothed readings from the sensors.
    private var latestRawAccelAltDeg: Double = 0.0
    private var fusedAltDeg: Double = 0.0
    private var fusedRollDeg: Double = 0.0
    private var fusedAzimuthDeg: Double = 0.0

    // Fast path used to draw the sky overlay smoothly while panning.
    private var trackingAltDeg: Double = 0.0
    private var trackingRollDeg: Double = 0.0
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
        }
    }

    // Routes each fresh sensor chip update to its own helper below.
    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> handleRotationVector(event)
            Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event)
            Sensor.TYPE_GYROSCOPE -> handleGyroscope(event)
            Sensor.TYPE_MAGNETIC_FIELD -> handleMagnetometer(event)
        }
    }

    // Handles Android's best all-in-one tilt+compass sensor.
    private fun handleRotationVector(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
        val pose = BackCameraOrientationMath.extractFromRotationMatrix(rotMatrix, magneticDeclinationDeg)
        hasRotationSample = true
        lastRotationVectorNs = event.timestamp

        if (compassAccuracy == CompassAccuracy.UNKNOWN && event.accuracy >= 0) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(event.accuracy)
        }

        // If the phone doesn't have a separate gravity sensor, use this for the raw graph line.
        if (!hasGravitySample) {
            latestRawAccelAltDeg = pose.altitudeDeg
        }

        fusedAltDeg = pose.altitudeDeg
        fusedRollDeg = pose.rollDeg
        fusedAzimuthDeg = pose.azimuthDeg

        stepFiltersAndEmit(event.timestamp)
    }

    // Measures how fast the phone is spinning so our smart smoothing knows if you are panning.
    private fun handleGyroscope(event: SensorEvent) {
        val wx = event.values[0].toDouble()
        val wy = event.values[1].toDouble()
        val wz = event.values[2].toDouble()

        val speedDegPerSec = sqrt(wx * wx + wy * wy + wz * wz) * RAD_TO_DEG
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

        // Backup: only add up gyro spin directly if the main rotation sensor is missing or quiet.
        val usingFallbackFusion = !hasRotationSample || (event.timestamp - lastRotationVectorNs) > 250_000_000L
        if (usingFallbackFusion && filterInitialized) {
            val pitchRateDegPerSec = wx * RAD_TO_DEG
            val rollRateDegPerSec = -wz * RAD_TO_DEG
            fusedAltDeg = (fusedAltDeg + pitchRateDegPerSec * dt).coerceIn(-89.5, 89.5)
            fusedRollDeg = (fusedRollDeg + rollRateDegPerSec * dt).coerceIn(-90.0, 90.0)
        }
    }

    // Saves the latest compass/magnetic field sample and updates accuracy badge.
    private fun handleMagnetometer(event: SensorEvent) {
        System.arraycopy(event.values, 0, geomagnetic, 0, 3)
        hasMagSample = true
        if (event.accuracy >= 0) {
            compassAccuracy = CompassAccuracy.fromSensorStatus(event.accuracy)
        }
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
        hasGravitySample = true

        val (rawAltDeg, rawRollDeg) = BackCameraOrientationMath.extractPitchAndRollFromGravity(ax, ay, az)
        latestRawAccelAltDeg = rawAltDeg

        // Let the main rotation sensor stay in charge when it's sending fresh updates.
        val rotationVectorActive = hasRotationSample && (event.timestamp - lastRotationVectorNs) <= 250_000_000L
        if (rotationVectorActive) return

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
        } else {
            val gyroTrust = if (gyroscope != null) {
                // Blend mostly gyro for smoothness, with gravity gently pulling it back to true level.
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
            dampedAltDeg = fusedAltDeg
            filterInitialized = true
        }
        if (!azInitialized && (hasRotationSample || hasMagSample)) {
            trackingAzimuthDeg = fusedAzimuthDeg
            dampedAzimuthDeg = fusedAzimuthDeg
            azInitialized = true
        }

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
