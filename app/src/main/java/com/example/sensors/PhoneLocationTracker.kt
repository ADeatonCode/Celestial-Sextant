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
 * Captures the phone's foreground GPS/network latitude and longitude so every logged
 * sight records the phone's exact coordinates at the moment of observation.
 */
class PhoneLocationTracker(context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient = LocationServices.getFusedLocationProviderClient(appContext)

    private val _locationState = MutableStateFlow(
        PhoneLocationState(hasPermission = hasLocationPermission())
    )
    val locationState: StateFlow<PhoneLocationState> = _locationState.asStateFlow()

    private var active = false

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

    @SuppressLint("MissingPermission")
    fun start() {
        val granted = hasLocationPermission()
        _locationState.value = _locationState.value.copy(hasPermission = granted)
        if (!granted || active) return

        active = true
        try {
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
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
                .setMinUpdateIntervalMillis(1500L)
                .build()
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            active = false
            _locationState.value = _locationState.value.copy(hasPermission = false)
        }
    }

    fun stop() {
        if (!active) return
        active = false
        try {
            fusedClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
            // Safe ignore on teardown
        }
    }
}
