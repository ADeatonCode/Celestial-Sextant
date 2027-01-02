package com.example.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.diagnostics.DiagnosticLogger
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
    val hasPermission: Boolean = false,
    val satelliteCount: Int = 0,
    val gpsTimeMs: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val speedKnots: Double = 0.0,
    val hasSpeed: Boolean = false,
    val bearingDeg: Double = 0.0,
    val hasBearing: Boolean = false
)

/**
 * Asks Android's GPS/location chip where you are standing while the app is open,
 * so every star sight saves your real spot on Earth.
 */
class PhoneLocationTracker(context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient = LocationServices.getFusedLocationProviderClient(appContext)
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _locationState = MutableStateFlow(
        PhoneLocationState(hasPermission = hasLocationPermission())
    )
    val locationState: StateFlow<PhoneLocationState> = _locationState.asStateFlow()

    private var active = false
    @Volatile private var satellitesUsedInFix: Int = 0

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
            }
            satellitesUsedInFix = used
            val cur = _locationState.value
            if (cur.available) {
                _locationState.value = cur.copy(satelliteCount = used)
            }
        }
    }

    // Runs every time the phone hears a fresh GPS spot and saves it cleanly.
    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            publishLocation(loc)
        }
    }

    private fun publishLocation(loc: android.location.Location) {
        val gpsTime = loc.time
        val clockOffset = if (gpsTime > 0L) gpsTime - System.currentTimeMillis() else 0L
        val extrasSats = loc.extras?.getInt("satellites", 0) ?: 0
        val sats = if (satellitesUsedInFix > 0) satellitesUsedInFix else extrasSats
        val speedKt = if (loc.hasSpeed()) (loc.speed * 1.943844).toDouble().coerceIn(0.0, 80.0) else 0.0
        val bearing = if (loc.hasBearing()) loc.bearing.toDouble() else 0.0
        val state = PhoneLocationState(
            latitude = loc.latitude.coerceIn(-90.0, 90.0),
            longitude = loc.longitude.coerceIn(-180.0, 180.0),
            altitudeMeters = if (loc.hasAltitude()) loc.altitude.coerceIn(-500.0, 12_000.0) else 0.0,
            hasAltitude = loc.hasAltitude(),
            accuracyMeters = loc.accuracy,
            available = true,
            hasPermission = true,
            satelliteCount = sats,
            gpsTimeMs = gpsTime,
            clockOffsetMs = clockOffset,
            speedKnots = speedKt,
            hasSpeed = loc.hasSpeed(),
            bearingDeg = bearing,
            hasBearing = loc.hasBearing()
        )
        _locationState.value = state
        DiagnosticLogger.logGps(
            accuracyM = state.accuracyMeters,
            satelliteCount = state.satelliteCount,
            gpsTimeMs = state.gpsTimeMs,
            clockOffsetMs = state.clockOffsetMs,
            lat = state.latitude,
            lon = state.longitude,
            available = true
        )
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
                    publishLocation(loc)
                }
            }
            // Then ask for fresh high-accuracy GPS spots every ~3 seconds.
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
                .setMinUpdateIntervalMillis(1500L)
                .build()
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            try {
                locationManager?.registerGnssStatusCallback(gnssCallback, null)
            } catch (_: Exception) {
                // Satellite counts stay at 0 if GNSS status is unavailable.
            }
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
        try {
            locationManager?.unregisterGnssStatusCallback(gnssCallback)
        } catch (_: Exception) {
            // Harmless if already unregistered.
        }
    }
}
