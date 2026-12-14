package com.example.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SensorTelemetry(
    val rawAltitudeDeg: Double = 0.0,
    val fusedAltitudeDeg: Double = 0.0,
    val dampenedAltitudeDeg: Double = 0.0,
    val rollDeg: Double = 0.0,
    val azimuthDeg: Double = 0.0,
    val jitterArcMin: Double = 0.0,
    val isStable: Boolean = false,
    val hasAccelerometer: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = false,
    val dampingTauSec: Double = 1.2,
    val rawHistory: List<Float> = emptyList(),
    val dampedHistory: List<Float> = emptyList()
)

/**
 * Real hardware Accelerometer + Gyroscope + Magnetometer sensor fusion engine with
 * adaptive marine swell dampening.
 *
 * 1. Complementary Fusion: Integrates high-frequency gyroscope pitch/roll rate (rad/s)
 *    with low-frequency accelerometer gravity vector tilt so sudden vessel heave or hand
 *    acceleration does not corrupt the horizon reference.
 * 2. Second-Stage Dampening Filter: Applies a configurable first-order exponential
 *    dampening filter (time constant tau: 0.15s Light -> 3.0s Heavy Swell) to suppress
 *    residual hand tremor and deck roll oscillations, while tracking RMS jitter in arcminutes.
 */
class SextantSensorEngine(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val magnetometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val _telemetry = MutableStateFlow(
        SensorTelemetry(
            hasAccelerometer = accelerometer != null,
            hasGyroscope = gyroscope != null,
            hasMagnetometer = magnetometer != null
        )
    )
    val telemetry: StateFlow<SensorTelemetry> = _telemetry.asStateFlow()

    @Volatile
    private var dampingTauSec: Double = 1.2

    // Complementary filter & smoothing state
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravitySample = false
    private var hasMagSample = false

    private var lastGyroTimestampNs: Long = 0L
    private var lastAccelTimestampNs: Long = 0L

    private var fusedAltDeg: Double = 0.0
    private var fusedRollDeg: Double = 0.0
    private var dampedAltDeg: Double = 0.0
    private var dampedRollDeg: Double = 0.0
    private var dampedAzimuthSin: Double = 0.0
    private var dampedAzimuthCos: Double = 1.0
    private var filterInitialized = false

    // Ring buffers for stability RMS jitter and live raw-vs-damped waveform display
    private val stabilityWindow = ArrayDeque<Double>(40)
    private val rawWave = ArrayDeque<Float>(60)
    private val dampedWave = ArrayDeque<Float>(60)
    private var lastEmitNs: Long = 0L

    fun setDampingTau(tauSec: Double) {
        dampingTauSec = tauSec.coerceIn(0.15, 3.5)
        _telemetry.value = _telemetry.value.copy(dampingTauSec = dampingTauSec)
    }

    fun start() {
        lastGyroTimestampNs = 0L
        lastAccelTimestampNs = 0L
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        magnetometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event)
            Sensor.TYPE_GYROSCOPE -> handleGyroscope(event)
            Sensor.TYPE_MAGNETIC_FIELD -> handleMagnetometer(event)
        }
    }

    private fun handleGyroscope(event: SensorEvent) {
        if (lastGyroTimestampNs == 0L) {
            lastGyroTimestampNs = event.timestamp
            return
        }
        val dt = (event.timestamp - lastGyroTimestampNs) * 1e-9
        lastGyroTimestampNs = event.timestamp
        if (dt <= 0.0 || dt > 0.5) return

        // In portrait camera sighting orientation (holding phone upright looking through back camera):
        // X-axis rotation pitches the back camera up/down (altitude change)
        // Z-axis rotation rolls the horizon left/right
        val pitchRateDegPerSec = event.values[0] * RAD_TO_DEG
        val rollRateDegPerSec = event.values[2] * RAD_TO_DEG

        if (filterInitialized) {
            fusedAltDeg = (fusedAltDeg + pitchRateDegPerSec * dt).coerceIn(-89.5, 89.5)
            fusedRollDeg = (fusedRollDeg - rollRateDegPerSec * dt).coerceIn(-90.0, 90.0)
        }
    }

    private fun handleMagnetometer(event: SensorEvent) {
        System.arraycopy(event.values, 0, geomagnetic, 0, 3)
        hasMagSample = true
    }

    private fun handleAccelerometer(event: SensorEvent) {
        val ax = event.values[0].toDouble()
        val ay = event.values[1].toDouble()
        val az = event.values[2].toDouble()

        gravity[0] = event.values[0]
        gravity[1] = event.values[1]
        gravity[2] = event.values[2]
        hasGravitySample = true

        val dt = if (lastAccelTimestampNs == 0L) {
            0.02
        } else {
            ((event.timestamp - lastAccelTimestampNs) * 1e-9).coerceIn(0.005, 0.25)
        }
        lastAccelTimestampNs = event.timestamp

        // Back camera points along -Z in Android device coordinates:
        // When device is vertical facing horizon: ay ≈ +9.81, az ≈ 0 -> altitude = 0°
        // When tilted upward toward sky (top tilts back): az > 0, ay > 0 -> altitude > 0°
        // When flat face-up looking straight at zenith: az ≈ +9.81, ay ≈ 0 -> altitude = +90°
        val horizontalProj = sqrt(ax * ax + ay * ay)
        val rawAltDeg = (atan2(az, horizontalProj) * RAD_TO_DEG).coerceIn(-89.5, 89.5)
        val rawRollDeg = (atan2(ax, ay) * RAD_TO_DEG).coerceIn(-90.0, 90.0)

        if (!filterInitialized) {
            fusedAltDeg = rawAltDeg
            fusedRollDeg = rawRollDeg
            dampedAltDeg = rawAltDeg
            dampedRollDeg = rawRollDeg
            filterInitialized = true
        } else {
            // Complementary fusion coefficient:
            // If gyroscope is present, trust gyro short-term (alpha ~0.94..0.985 scaled by damping)
            // and let accelerometer slowly correct gyro drift.
            val gyroTrust = if (gyroscope != null) {
                val gyroTau = (dampingTauSec * 1.4).coerceIn(0.3, 4.0)
                gyroTau / (gyroTau + dt)
            } else {
                0.0
            }
            fusedAltDeg = gyroTrust * fusedAltDeg + (1.0 - gyroTrust) * rawAltDeg
            fusedRollDeg = gyroTrust * fusedRollDeg + (1.0 - gyroTrust) * rawRollDeg
        }

        // Second-stage adaptive dampening exponential filter (suppresses wave swell & hand tremor)
        val dampAlpha = dt / (dampingTauSec + dt)
        dampedAltDeg += dampAlpha * (fusedAltDeg - dampedAltDeg)
        dampedRollDeg += dampAlpha * (fusedRollDeg - dampedRollDeg)

        // Compute damped compass azimuth using remapped camera coordinate axes
        val rawAzimuthDeg = computeCameraAzimuthDeg()
        if (rawAzimuthDeg != null) {
            val azRad = rawAzimuthDeg * DEG_TO_RAD
            val azAlpha = (dt / (dampingTauSec * 0.6 + dt)).coerceIn(0.02, 0.5)
            dampedAzimuthSin += azAlpha * (sin(azRad) - dampedAzimuthSin)
            dampedAzimuthCos += azAlpha * (cos(azRad) - dampedAzimuthCos)
        }
        val smoothAzimuthDeg = normalizeAzimuth(atan2(dampedAzimuthSin, dampedAzimuthCos) * RAD_TO_DEG)

        // Track RMS pitch stability over sliding window (in arcminutes)
        if (stabilityWindow.size >= 30) stabilityWindow.removeFirst()
        stabilityWindow.addLast(dampedAltDeg)
        val jitterArcMin = computeRmsArcMin(stabilityWindow)

        // Update waveform buffers (~30 Hz cap to keep Compose recomposition buttery)
        if (event.timestamp - lastEmitNs >= 33_000_000L) {
            lastEmitNs = event.timestamp
            if (rawWave.size >= 60) rawWave.removeFirst()
            rawWave.addLast(rawAltDeg.toFloat())
            if (dampedWave.size >= 60) dampedWave.removeFirst()
            dampedWave.addLast(dampedAltDeg.toFloat())

            _telemetry.value = SensorTelemetry(
                rawAltitudeDeg = rawAltDeg,
                fusedAltitudeDeg = fusedAltDeg,
                dampenedAltitudeDeg = dampedAltDeg,
                rollDeg = dampedRollDeg,
                azimuthDeg = smoothAzimuthDeg,
                jitterArcMin = jitterArcMin,
                isStable = jitterArcMin < 4.5 && abs(dampedRollDeg) < 8.0,
                hasAccelerometer = accelerometer != null,
                hasGyroscope = gyroscope != null,
                hasMagnetometer = magnetometer != null,
                dampingTauSec = dampingTauSec,
                rawHistory = rawWave.toList(),
                dampedHistory = dampedWave.toList()
            )
        }
    }

    private fun computeCameraAzimuthDeg(): Double? {
        if (!hasGravitySample || !hasMagSample) return null
        val rMat = FloatArray(9)
        val remappedR = FloatArray(9)
        val orientation = FloatArray(3)
        if (!SensorManager.getRotationMatrix(rMat, null, gravity, geomagnetic)) return null
        // Remap for portrait upright camera sighting (looking out along back camera -Z)
        SensorManager.remapCoordinateSystem(
            rMat,
            SensorManager.AXIS_X,
            SensorManager.AXIS_Z,
            remappedR
        )
        SensorManager.getOrientation(remappedR, orientation)
        return normalizeAzimuth(orientation[0] * RAD_TO_DEG)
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

    private fun normalizeAzimuth(deg: Double): Double {
        var a = deg % 360.0
        if (a < 0.0) a += 360.0
        return a
    }

    companion object {
        private const val DEG_TO_RAD = PI / 180.0
        private const val RAD_TO_DEG = 180.0 / PI
    }
}
