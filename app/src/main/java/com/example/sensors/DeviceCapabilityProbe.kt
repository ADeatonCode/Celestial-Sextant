package com.example.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import java.util.Locale

data class SensorCapabilityInfo(
    val typeName: String,
    val present: Boolean,
    val sensorName: String = "Unavailable",
    val vendor: String = "",
    val maxRateHz: Double = 0.0,
    val resolution: Float = 0f,
    val powerMa: Float = 0f
)

data class CameraCapabilityInfo(
    val available: Boolean = false,
    val cameraId: String = "—",
    val hardwareLevelLabel: String = "UNKNOWN",
    val oisSupported: Boolean = false,
    val oisCanDisable: Boolean = false,
    val manualFocusInfinitySupported: Boolean = false,
    val aeLockSupported: Boolean = false,
    val manualExposureSupported: Boolean = false,
    val isoRangeLabel: String = "N/A",
    val exposureRangeLabel: String = "N/A",
    val intrinsicCalibrationAvailable: Boolean = false,
    val intrinsicSummary: String = "Unavailable",
    val lensPoseAvailable: Boolean = false,
    val distortionAvailable: Boolean = false,
    val sensorTimestampSourceLabel: String = "UNKNOWN"
)

data class DeviceCapabilityReport(
    val probed: Boolean = false,
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    val sensors: List<SensorCapabilityInfo> = emptyList(),
    val camera: CameraCapabilityInfo = CameraCapabilityInfo()
) {
    val hasAccelerometer: Boolean get() = sensors.any { it.typeName == "TYPE_ACCELEROMETER" && it.present }
    val hasGyroscope: Boolean get() = sensors.any { it.typeName == "TYPE_GYROSCOPE" && it.present }
    val hasGravity: Boolean get() = sensors.any { it.typeName == "TYPE_GRAVITY" && it.present }
}

/**
 * Startup hardware capability probe inspecting SensorManager sensors and Camera2
 * optical/calibration features so guardrails and the Debug Benchmark screen show real hardware data.
 */
object DeviceCapabilityProbe {

    fun probe(context: Context): DeviceCapabilityReport {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensors = listOf(
            probeSensor(sensorManager, Sensor.TYPE_ACCELEROMETER, "TYPE_ACCELEROMETER"),
            probeSensor(sensorManager, Sensor.TYPE_GYROSCOPE, "TYPE_GYROSCOPE"),
            probeSensor(sensorManager, Sensor.TYPE_GRAVITY, "TYPE_GRAVITY"),
            probeSensor(sensorManager, Sensor.TYPE_GAME_ROTATION_VECTOR, "TYPE_GAME_ROTATION_VECTOR"),
            probeSensor(sensorManager, Sensor.TYPE_ROTATION_VECTOR, "TYPE_ROTATION_VECTOR"),
            probeSensor(sensorManager, Sensor.TYPE_MAGNETIC_FIELD, "TYPE_MAGNETIC_FIELD")
        )
        val cameraInfo = probeBackCamera(context)
        return DeviceCapabilityReport(
            probed = true,
            sensors = sensors,
            camera = cameraInfo
        )
    }

    private fun probeSensor(
        manager: SensorManager?,
        type: Int,
        label: String
    ): SensorCapabilityInfo {
        val sensor = manager?.getDefaultSensor(type) ?: return SensorCapabilityInfo(
            typeName = label,
            present = false
        )
        val maxHz = if (sensor.minDelay > 0) 1_000_000.0 / sensor.minDelay.toDouble() else 0.0
        return SensorCapabilityInfo(
            typeName = label,
            present = true,
            sensorName = sensor.name ?: label,
            vendor = sensor.vendor ?: "",
            maxRateHz = maxHz,
            resolution = sensor.resolution,
            powerMa = sensor.power
        )
    }

    private fun probeBackCamera(context: Context): CameraCapabilityInfo {
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return CameraCapabilityInfo(available = false)
            val backId = manager.cameraIdList.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: return CameraCapabilityInfo(available = false)

            val chars = manager.getCameraCharacteristics(backId)
            val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> "UNKNOWN"
            }

            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            val oisSupported = oisModes != null &&
                oisModes.any { it == CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON }
            val oisCanDisable = oisModes == null ||
                oisModes.any { it == CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_OFF }

            val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val manualAfInfinity = (afModes?.any { it == CameraCharacteristics.CONTROL_AF_MODE_OFF } == true) &&
                minFocusDist >= 0f

            val aeLockSupported = chars.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true
            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val manualExp = isoRange != null && expRange != null &&
                (chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true)

            val isoLabel = if (isoRange != null) "ISO ${isoRange.lower}–${isoRange.upper}" else "N/A"
            val expLabel = if (expRange != null) {
                String.format(
                    Locale.US,
                    "%.3f–%.0f ms",
                    expRange.lower / 1e6,
                    expRange.upper / 1e6
                )
            } else "N/A"

            val intrinsics = chars.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)
            val intrinsicOk = intrinsics != null && intrinsics.size >= 5 && intrinsics[0] > 0f
            val intrinsicSummary = if (intrinsicOk && intrinsics != null) {
                String.format(
                    Locale.US,
                    "fx=%.1f fy=%.1f cx=%.1f cy=%.1f s=%.3f",
                    intrinsics[0], intrinsics[1], intrinsics[2], intrinsics[3], intrinsics[4]
                )
            } else {
                "Unavailable"
            }

            val poseRot = chars.get(CameraCharacteristics.LENS_POSE_ROTATION)
            val poseTrans = chars.get(CameraCharacteristics.LENS_POSE_TRANSLATION)
            val lensPoseOk = poseRot != null && poseTrans != null

            val distortion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                chars.get(CameraCharacteristics.LENS_DISTORTION)
            } else {
                @Suppress("DEPRECATION")
                chars.get(CameraCharacteristics.LENS_RADIAL_DISTORTION)
            }
            val distortionOk = distortion != null && distortion.any { it != 0f }

            val tsSource = when (chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)) {
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME -> "REALTIME (matches IMU)"
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN -> "UNKNOWN (check sync)"
                else -> "UNKNOWN"
            }

            CameraCapabilityInfo(
                available = true,
                cameraId = backId,
                hardwareLevelLabel = hwLevel,
                oisSupported = oisSupported,
                oisCanDisable = oisCanDisable,
                manualFocusInfinitySupported = manualAfInfinity,
                aeLockSupported = aeLockSupported,
                manualExposureSupported = manualExp,
                isoRangeLabel = isoLabel,
                exposureRangeLabel = expLabel,
                intrinsicCalibrationAvailable = intrinsicOk,
                intrinsicSummary = intrinsicSummary,
                lensPoseAvailable = lensPoseOk,
                distortionAvailable = distortionOk,
                sensorTimestampSourceLabel = tsSource
            )
        } catch (_: Exception) {
            CameraCapabilityInfo(available = false)
        }
    }
}
