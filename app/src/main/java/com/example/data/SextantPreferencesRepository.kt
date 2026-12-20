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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Creates a tiny settings box saved right on your phone so your choices survive closing the app.
private val Context.sextantDataStore: DataStore<Preferences> by preferencesDataStore(name = "sextant_calibration")

// Holds all of your saved calibration and display choices.
data class SextantSettings(
    val almanacStandard: AlmanacStandard = AlmanacStandard.USNO,
    val dampingTauSec: Double = 1.2,
    val indexErrorArcMin: Double = 0.0,
    val azimuthBiasDeg: Double = 0.0,
    val temperatureCelsius: Double = 10.0,
    val pressureHpa: Double = 1010.0,
    val observerElevationMeters: Double = 0.0,
    val drLatDeg: Double = 37.7749,
    val drLonDeg: Double = -122.4194,
    val nightVisionRed: Boolean = false,
    val isOpticallyCalibrated: Boolean = false
)

// Reads and saves your phone settings using Android DataStore.
class SextantPreferencesRepository(context: Context) {

    private val dataStore = context.applicationContext.sextantDataStore

    // Streams your latest settings to the rest of the app whenever anything changes.
    val settingsFlow: Flow<SextantSettings> = dataStore.data.map { prefs ->
        SextantSettings(
            almanacStandard = AlmanacStandard.fromCode(prefs[KEY_ALMANAC]),
            dampingTauSec = prefs[KEY_DAMPING_TAU] ?: 1.2,
            indexErrorArcMin = prefs[KEY_INDEX_ERROR] ?: 0.0,
            azimuthBiasDeg = prefs[KEY_AZIMUTH_BIAS] ?: 0.0,
            temperatureCelsius = prefs[KEY_TEMP_C] ?: 10.0,
            pressureHpa = prefs[KEY_PRESSURE_HPA] ?: 1010.0,
            observerElevationMeters = prefs[KEY_OBSERVER_ELEVATION_M] ?: 0.0,
            drLatDeg = prefs[KEY_DR_LAT] ?: 37.7749,
            drLonDeg = prefs[KEY_DR_LON] ?: -122.4194,
            nightVisionRed = prefs[KEY_NIGHT_VISION] ?: false,
            isOpticallyCalibrated = prefs[KEY_OPTICALLY_CALIBRATED] ?: false
        )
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

    // Updates one or more settings and keeps every number inside safe limits.
    suspend fun updateSettings(transform: (SextantSettings) -> SextantSettings) {
        dataStore.edit { prefs ->
            val current = SextantSettings(
                almanacStandard = AlmanacStandard.fromCode(prefs[KEY_ALMANAC]),
                dampingTauSec = prefs[KEY_DAMPING_TAU] ?: 1.2,
                indexErrorArcMin = prefs[KEY_INDEX_ERROR] ?: 0.0,
                azimuthBiasDeg = prefs[KEY_AZIMUTH_BIAS] ?: 0.0,
                temperatureCelsius = prefs[KEY_TEMP_C] ?: 10.0,
                pressureHpa = prefs[KEY_PRESSURE_HPA] ?: 1010.0,
                observerElevationMeters = prefs[KEY_OBSERVER_ELEVATION_M] ?: 0.0,
                drLatDeg = prefs[KEY_DR_LAT] ?: 37.7749,
                drLonDeg = prefs[KEY_DR_LON] ?: -122.4194,
                nightVisionRed = prefs[KEY_NIGHT_VISION] ?: false,
                isOpticallyCalibrated = prefs[KEY_OPTICALLY_CALIBRATED] ?: false
            )
            val updated = transform(current)
            prefs[KEY_ALMANAC] = updated.almanacStandard.code
            prefs[KEY_DAMPING_TAU] = updated.dampingTauSec.coerceIn(0.15, 3.5)
            prefs[KEY_INDEX_ERROR] = updated.indexErrorArcMin.coerceIn(-600.0, 600.0)
            prefs[KEY_AZIMUTH_BIAS] = updated.azimuthBiasDeg.coerceIn(-180.0, 180.0)
            prefs[KEY_TEMP_C] = updated.temperatureCelsius.coerceIn(-40.0, 60.0)
            prefs[KEY_PRESSURE_HPA] = updated.pressureHpa.coerceIn(850.0, 1080.0)
            prefs[KEY_OBSERVER_ELEVATION_M] = updated.observerElevationMeters.coerceIn(-500.0, 12_000.0)
            prefs[KEY_DR_LAT] = updated.drLatDeg.coerceIn(-89.9, 89.9)
            prefs[KEY_DR_LON] = updated.drLonDeg.coerceIn(-180.0, 180.0)
            prefs[KEY_NIGHT_VISION] = updated.nightVisionRed
            prefs[KEY_OPTICALLY_CALIBRATED] = updated.isOpticallyCalibrated
        }
    }

    private companion object {
        val KEY_ALMANAC = stringPreferencesKey("almanac_standard")
        val KEY_DAMPING_TAU = doublePreferencesKey("damping_tau_sec")
        val KEY_INDEX_ERROR = doublePreferencesKey("index_error_arcmin")
        val KEY_AZIMUTH_BIAS = doublePreferencesKey("azimuth_bias_deg")
        val KEY_TEMP_C = doublePreferencesKey("temp_c")
        val KEY_PRESSURE_HPA = doublePreferencesKey("pressure_hpa")
        val KEY_OBSERVER_ELEVATION_M = doublePreferencesKey("observer_elevation_m")
        val KEY_DR_LAT = doublePreferencesKey("dr_lat")
        val KEY_DR_LON = doublePreferencesKey("dr_lon")
        val KEY_NIGHT_VISION = booleanPreferencesKey("night_vision_red")
        val KEY_OPTICALLY_CALIBRATED = booleanPreferencesKey("optically_calibrated")
        val KEY_DISCLAIMER_ACCEPTED = booleanPreferencesKey("navigation_disclaimer_accepted")
    }
}
