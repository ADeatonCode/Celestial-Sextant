package com.example.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Stores the phone's latest GPS spot (lat, lon, height above sea level, and accuracy).
data class PhoneLocationState(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitudeMeters: Double = 0.0,
    val hasAltitude: Boolean = false,
    val accuracyMeters: Float = 0f,
    val available: Boolean = false,
    val hasPermission: Boolean = false
)

/**
 * Asks Android's GPS/location chip where you are standing while the app is open,
 * so every star sight saves your real spot on Earth.
 */
class PhoneLocationTracker(context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient = LocationServices.getFusedLocationProviderClient(appContext)

    private val _locationState = MutableStateFlow(
        PhoneLocationState(hasPermission = hasLocationPermission())
    )
    val locationState: StateFlow<PhoneLocationState> = _locationState.asStateFlow()

    private var active = false

    // Runs every time the phone hears a fresh GPS spot and saves it cleanly.
    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            _locationState.value = PhoneLocationState(
                latitude = loc.latitude.coerceIn(-90.0, 90.0),
                longitude = loc.longitude.coerceIn(-180.0, 180.0),
                altitudeMeters = if (loc.hasAltitude()) loc.altitude.coerceIn(-500.0, 12_000.0) else 0.0,
                hasAltitude = loc.hasAltitude(),
                accuracyMeters = loc.accuracy,
                available = true,
                hasPermission = true
            )
        }
    }

    // Checks if the user said "yes" to sharing location (either exact or rough).
    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    // Starts listening for GPS updates every few seconds (only if allowed).
    @SuppressLint("MissingPermission")
    fun start() {
        val granted = hasLocationPermission()
        _locationState.value = _locationState.value.copy(hasPermission = granted)
        if (!granted || active) return

        active = true
        try {
            // Grab the last remembered spot right away so the screen doesn't start blank.
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) {
                    _locationState.value = PhoneLocationState(
                        latitude = loc.latitude.coerceIn(-90.0, 90.0),
                        longitude = loc.longitude.coerceIn(-180.0, 180.0),
                        altitudeMeters = if (loc.hasAltitude()) loc.altitude.coerceIn(-500.0, 12_000.0) else 0.0,
                        hasAltitude = loc.hasAltitude(),
                        accuracyMeters = loc.accuracy,
                        available = true,
                        hasPermission = true
                    )
                }
            }
            // Then ask for fresh high-accuracy GPS spots every ~3 seconds.
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
                .setMinUpdateIntervalMillis(1500L)
                .build()
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            active = false
            _locationState.value = _locationState.value.copy(hasPermission = false)
        }
    }

    // Stops listening for GPS updates to save battery when the app closes or pauses.
    fun stop() {
        if (!active) return
        active = false
        try {
            fusedClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
            // Harmless if Android already shut it down.
        }
    }
}
