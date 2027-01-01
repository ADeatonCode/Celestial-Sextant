package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.almanac.AlmanacStandard
import com.example.navigation.SextantAutomation
import com.example.sensors.SeaStateProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Creates a tiny settings box saved right on your phone so your choices survive closing the app.
private val Context.sextantDataStore: DataStore<Preferences> by preferencesDataStore(name = "sextant_calibration")

// Holds all of your saved calibration and display choices.
data class SextantSettings(
    val almanacStandard: AlmanacStandard = AlmanacStandard.USNO,
    val dampingTauSec: Double = 1.2,
    val indexErrorArcMin: Double = 0.0,
    val tiltNorthArcMin: Double = 0.0,
    val tiltEastArcMin: Double = 0.0,
    val azimuthBiasDeg: Double = 0.0,
    val temperatureCelsius: Double = SextantAutomation.STANDARD_TEMP_C,
    val pressureHpa: Double = SextantAutomation.STANDARD_PRESSURE_HPA,
    val observerElevationMeters: Double = 0.0,
    val drLatDeg: Double = 0.0,
    val drLonDeg: Double = 0.0,
    val assumedPositionSet: Boolean = false,
    val manualClockErrorSec: Double = 0.0,
    val nightVisionRed: Boolean = false,
    val isOpticallyCalibrated: Boolean = false,
    // Capture is always 3-point A–B–A; leftover keys are ignored on read.
    val abaCaptureEnabled: Boolean = true,
    val abaFlipPoints: Int = 3,
    val abaWindowSec: Int = 60,
    val burstSampleCount: Int = 18,
    val burstDurationMs: Long = 1000L,
    val seaStateProfile: SeaStateProfile = SeaStateProfile.CALM_ASHORE,
    val stillnessAccelThresholdMps2: Double = 0.08,
    val stillnessGyroThresholdRadPerSec: Double = 0.02
) {
    // Combines constant Index Error with any 3-star horizon tilt at the given true azimuth (Zn).
    fun effectiveIndexErrorArcMin(azDeg: Double): Double {
        val azRad = azDeg * (PI / 180.0)
        return indexErrorArcMin + tiltNorthArcMin * cos(azRad) + tiltEastArcMin * sin(azRad)
    }

    // Projects body-frame pitch Index Error by cos(opticalRollDeg) so live AR & HUD stay
    // aligned when the phone is flipped 180° upside-down for Shot B, while keeping
    // world-frame North/East horizon tilt fixed to the sky.
    fun effectiveIndexErrorForRollArcMin(azDeg: Double, opticalRollDeg: Double): Double {
        val azRad = azDeg * (PI / 180.0)
        val rollFactor = cos(opticalRollDeg * (PI / 180.0))
        return indexErrorArcMin * rollFactor + tiltNorthArcMin * cos(azRad) + tiltEastArcMin * sin(azRad)
    }
}

// Reads and saves your phone settings using Android DataStore.
class SextantPreferencesRepository(context: Context) {

    private val dataStore = context.applicationContext.sextantDataStore

    // Streams your latest settings to the rest of the app whenever anything changes.
    val settingsFlow: Flow<SextantSettings> = dataStore.data.map { prefs ->
        readSettings(prefs)
    }

    // Remembers whether you already tapped "Accept" on the first-time safety warning.
    val disclaimerAcceptedFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_DISCLAIMER_ACCEPTED] ?: false
    }

    // Marks the safety warning as accepted so it won't pop up again.
    suspend fun acceptNavigationDisclaimer() {
        dataStore.edit { prefs ->
            prefs[KEY_DISCLAIMER_ACCEPTED] = true
        }
    }

    // Obsolete offline-mode flag is ignored; the app always starts offline-first.
    val offlineLocalModeFlow: Flow<Boolean> = dataStore.data.map { true }

    suspend fun setOfflineLocalMode(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_OFFLINE_LOCAL_MODE] = enabled
        }
    }

    // Updates one or more settings and keeps every number inside safe limits.
    suspend fun updateSettings(transform: (SextantSettings) -> SextantSettings) {
        dataStore.edit { prefs ->
            val updated = transform(readSettings(prefs))
            prefs[KEY_ALMANAC] = AlmanacStandard.USNO.code
            prefs[KEY_DAMPING_TAU] = updated.dampingTauSec.coerceIn(0.15, 3.5)
            prefs[KEY_INDEX_ERROR] = updated.indexErrorArcMin.coerceIn(-600.0, 600.0)
            prefs[KEY_TILT_NORTH] = updated.tiltNorthArcMin.coerceIn(-180.0, 180.0)
            prefs[KEY_TILT_EAST] = updated.tiltEastArcMin.coerceIn(-180.0, 180.0)
            prefs[KEY_AZIMUTH_BIAS] = updated.azimuthBiasDeg.coerceIn(-180.0, 180.0)
            prefs[KEY_TEMP_C] = SextantAutomation.STANDARD_TEMP_C
            prefs[KEY_PRESSURE_HPA] = SextantAutomation.STANDARD_PRESSURE_HPA
            prefs[KEY_OBSERVER_ELEVATION_M] = updated.observerElevationMeters.coerceIn(-500.0, 12_000.0)
            prefs[KEY_DR_LAT] = updated.drLatDeg.coerceIn(-89.9, 89.9)
            prefs[KEY_DR_LON] = updated.drLonDeg.coerceIn(-180.0, 180.0)
            prefs[KEY_ASSUMED_POSITION_SET] = updated.assumedPositionSet
            prefs[KEY_CLOCK_ERROR_SEC] = updated.manualClockErrorSec.coerceIn(-120.0, 120.0)
            prefs[KEY_NIGHT_VISION] = updated.nightVisionRed
            prefs[KEY_OPTICALLY_CALIBRATED] = updated.isOpticallyCalibrated
            prefs[KEY_ABA_ENABLED] = true
            prefs[KEY_ABA_FLIP_POINTS] = 3.0
            prefs[KEY_ABA_WINDOW_SEC] = updated.abaWindowSec.coerceIn(20, 180).toDouble()
            prefs[KEY_BURST_SAMPLES] = updated.burstSampleCount.coerceIn(10, 30).toDouble()
            prefs[KEY_BURST_DURATION_MS] = updated.burstDurationMs.coerceIn(1000L, 10000L).toDouble()
            prefs[KEY_SEA_STATE_PROFILE] = updated.seaStateProfile.code
            prefs[KEY_STILLNESS_ACCEL] = updated.stillnessAccelThresholdMps2.coerceIn(0.02, 1.50)
            prefs[KEY_STILLNESS_GYRO] = updated.stillnessGyroThresholdRadPerSec.coerceIn(0.005, 0.40)
        }
    }

    private fun readSettings(prefs: Preferences): SextantSettings {
        val storedLat = prefs[KEY_DR_LAT]
        val storedLon = prefs[KEY_DR_LON]
        val explicitFlag = prefs[KEY_ASSUMED_POSITION_SET]
        val assumedSet = when {
            explicitFlag == true -> true
            storedLat == null || storedLon == null -> false
            SextantAutomation.isLegacySanFranciscoDefault(storedLat, storedLon) -> false
            else -> true
        }
        return SextantSettings(
            almanacStandard = AlmanacStandard.USNO,
            dampingTauSec = prefs[KEY_DAMPING_TAU] ?: 1.2,
            indexErrorArcMin = prefs[KEY_INDEX_ERROR] ?: 0.0,
            tiltNorthArcMin = prefs[KEY_TILT_NORTH] ?: 0.0,
            tiltEastArcMin = prefs[KEY_TILT_EAST] ?: 0.0,
            azimuthBiasDeg = prefs[KEY_AZIMUTH_BIAS] ?: 0.0,
            temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
            pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
            observerElevationMeters = prefs[KEY_OBSERVER_ELEVATION_M] ?: 0.0,
            drLatDeg = storedLat ?: 0.0,
            drLonDeg = storedLon ?: 0.0,
            assumedPositionSet = assumedSet,
            manualClockErrorSec = (prefs[KEY_CLOCK_ERROR_SEC] ?: 0.0).coerceIn(-120.0, 120.0),
            nightVisionRed = prefs[KEY_NIGHT_VISION] ?: false,
            isOpticallyCalibrated = prefs[KEY_OPTICALLY_CALIBRATED] ?: false,
            abaCaptureEnabled = true,
            abaFlipPoints = 3,
            abaWindowSec = (prefs[KEY_ABA_WINDOW_SEC] ?: 60.0).toInt().coerceIn(20, 180),
            burstSampleCount = (prefs[KEY_BURST_SAMPLES] ?: 18.0).toInt().coerceIn(10, 30),
            burstDurationMs = (prefs[KEY_BURST_DURATION_MS] ?: 1000.0).toLong().coerceIn(1000L, 10000L),
            seaStateProfile = SeaStateProfile.fromCode(prefs[KEY_SEA_STATE_PROFILE]),
            stillnessAccelThresholdMps2 = (prefs[KEY_STILLNESS_ACCEL] ?: 0.08).coerceIn(0.02, 1.50),
            stillnessGyroThresholdRadPerSec = (prefs[KEY_STILLNESS_GYRO] ?: 0.02).coerceIn(0.005, 0.40)
        )
    }

    private companion object {
        val KEY_ALMANAC = stringPreferencesKey("almanac_standard")
        val KEY_DAMPING_TAU = doublePreferencesKey("damping_tau_sec")
        val KEY_INDEX_ERROR = doublePreferencesKey("index_error_arcmin")
        val KEY_TILT_NORTH = doublePreferencesKey("tilt_north_arcmin")
        val KEY_TILT_EAST = doublePreferencesKey("tilt_east_arcmin")
        val KEY_AZIMUTH_BIAS = doublePreferencesKey("azimuth_bias_deg")
        val KEY_TEMP_C = doublePreferencesKey("temp_c")
        val KEY_PRESSURE_HPA = doublePreferencesKey("pressure_hpa")
        val KEY_OBSERVER_ELEVATION_M = doublePreferencesKey("observer_elevation_m")
        val KEY_DR_LAT = doublePreferencesKey("dr_lat")
        val KEY_DR_LON = doublePreferencesKey("dr_lon")
        val KEY_ASSUMED_POSITION_SET = booleanPreferencesKey("assumed_position_set")
        val KEY_CLOCK_ERROR_SEC = doublePreferencesKey("manual_clock_error_sec")
        val KEY_NIGHT_VISION = booleanPreferencesKey("night_vision_red")
        val KEY_OPTICALLY_CALIBRATED = booleanPreferencesKey("optically_calibrated")
        val KEY_DISCLAIMER_ACCEPTED = booleanPreferencesKey("navigation_disclaimer_accepted")
        val KEY_OFFLINE_LOCAL_MODE = booleanPreferencesKey("offline_local_mode")
        val KEY_ABA_ENABLED = booleanPreferencesKey("aba_capture_enabled")
        val KEY_ABA_FLIP_POINTS = doublePreferencesKey("aba_flip_points")
        val KEY_ABA_WINDOW_SEC = doublePreferencesKey("aba_window_sec")
        val KEY_BURST_SAMPLES = doublePreferencesKey("burst_sample_count")
        val KEY_BURST_DURATION_MS = doublePreferencesKey("burst_duration_ms")
        val KEY_SEA_STATE_PROFILE = stringPreferencesKey("sea_state_profile")
        val KEY_STILLNESS_ACCEL = doublePreferencesKey("stillness_accel_threshold_mps2")
        val KEY_STILLNESS_GYRO = doublePreferencesKey("stillness_gyro_threshold_rad_s")
    }
}
