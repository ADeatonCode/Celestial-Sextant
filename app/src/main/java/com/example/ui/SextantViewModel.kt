package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.AltitudeCorrectionBreakdown
import com.example.almanac.CelestialBody
import com.example.almanac.EphemerisData
import com.example.almanac.ObservedLimb
import com.example.data.SextantPreferencesRepository
import com.example.data.SextantSettings
import com.example.data.SightRecord
import com.example.data.SightRepository
import com.example.navigation.CelestialFixSolution
import com.example.navigation.CelestialFixSolver
import com.example.sensors.PhoneLocationState
import com.example.sensors.PhoneLocationTracker
import com.example.sensors.SensorTelemetry
import com.example.sensors.SextantSensorEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SightsUiState {
    data object Loading : SightsUiState
    data class Success(val sights: List<SightRecord>) : SightsUiState
    data class Error(val message: String) : SightsUiState
}

data class BurstCaptureState(
    val capturing: Boolean = false,
    val progress: Float = 0f,
    val sampleCount: Int = 0
)

data class LiveSextantUiState(
    val utcEpochMs: Long = System.currentTimeMillis(),
    val selectedBody: CelestialBody = AlmanacEngine.catalog.first(),
    val selectedLimb: ObservedLimb = ObservedLimb.LOWER,
    val micrometerTrimDeg: Double = 0.0,
    val settings: SextantSettings = SextantSettings(),
    val sensor: SensorTelemetry = SensorTelemetry(),
    val phoneLocation: PhoneLocationState = PhoneLocationState(),
    val ephemeris: EphemerisData = AlmanacEngine.computeEphemeris(
        AlmanacEngine.catalog.first(),
        System.currentTimeMillis(),
        AlmanacStandard.USNO
    ),
    val altitudeCorrection: AltitudeCorrectionBreakdown = AlmanacEngine.correctAltitude(
        sextantAltDeg = 0.0,
        limb = ObservedLimb.LOWER,
        ephemeris = AlmanacEngine.computeEphemeris(
            AlmanacEngine.catalog.first(),
            System.currentTimeMillis(),
            AlmanacStandard.USNO
        ),
        standard = AlmanacStandard.USNO,
        indexErrorArcMin = 0.0,
        heightOfEyeMeters = 2.0,
        artificialHorizon = true
    ),
    val predictedHcDeg: Double = 0.0,
    val predictedZnDeg: Double = 0.0,
    val burstCapture: BurstCaptureState = BurstCaptureState(),
    val statusBanner: String? = null
)

class SextantViewModel(
    private val sightRepository: SightRepository,
    private val preferencesRepository: SextantPreferencesRepository,
    private val sensorEngine: SextantSensorEngine,
    private val locationTracker: PhoneLocationTracker,
    private val currentUserId: String
) : ViewModel() {

    private val _utcEpochMs = MutableStateFlow(System.currentTimeMillis())
    private val _selectedBody = MutableStateFlow(AlmanacEngine.catalog.first())
    private val _selectedLimb = MutableStateFlow(ObservedLimb.LOWER)
    private val _micrometerTrimDeg = MutableStateFlow(0.0)
    private val _burstCapture = MutableStateFlow(BurstCaptureState())
    private val _statusBanner = MutableStateFlow<String?>(null)

    val settings: StateFlow<SextantSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SextantSettings()
        )

    // Two-tier Flow error handling for real-time Cloud Firestore sight logbook
    val sightsState: StateFlow<SightsUiState> = sightRepository.observeSights(currentUserId)
        .map<List<SightRecord>, SightsUiState> { SightsUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing sights", rootError)
            emit(SightsUiState.Error(rootError.message ?: "Failed to load sight logbook."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SightsUiState.Loading
        )

    private val baseInputs = combine(
        _utcEpochMs,
        _selectedBody,
        _selectedLimb,
        _micrometerTrimDeg,
        settings
    ) { utc, body, limb, trim, prefs ->
        BaseInputs(utc, body, limb, trim, prefs)
    }

    val liveState: StateFlow<LiveSextantUiState> = combine(
        baseInputs,
        sensorEngine.telemetry,
        locationTracker.locationState,
        _burstCapture,
        _statusBanner
    ) { inputs, sensor, phoneLoc, burst, banner ->
        val effectiveLimb = if (inputs.body.hasDiskLimb) inputs.limb else ObservedLimb.CENTER
        val ephemeris = AlmanacEngine.computeEphemeris(
            body = inputs.body,
            epochMs = inputs.utc,
            standard = inputs.prefs.almanacStandard
        )
        val hsDeg = (sensor.dampenedAltitudeDeg + inputs.trim).coerceIn(-5.0, 90.0)
        val correction = AlmanacEngine.correctAltitude(
            sextantAltDeg = hsDeg,
            limb = effectiveLimb,
            ephemeris = ephemeris,
            standard = inputs.prefs.almanacStandard,
            indexErrorArcMin = inputs.prefs.indexErrorArcMin,
            heightOfEyeMeters = inputs.prefs.heightOfEyeMeters,
            artificialHorizon = inputs.prefs.artificialHorizon,
            temperatureCelsius = inputs.prefs.temperatureCelsius,
            pressureHpa = inputs.prefs.pressureHpa
        )
        val refLat = if (phoneLoc.available) phoneLoc.latitude else inputs.prefs.drLatDeg
        val refLon = if (phoneLoc.available) phoneLoc.longitude else inputs.prefs.drLonDeg
        val (_, predHc, predZn) = CelestialFixSolver.computeHcAndZn(
            latDeg = refLat,
            lonDeg = refLon,
            ghaDeg = ephemeris.ghaDeg,
            decDeg = ephemeris.decDeg
        )
        LiveSextantUiState(
            utcEpochMs = inputs.utc,
            selectedBody = inputs.body,
            selectedLimb = effectiveLimb,
            micrometerTrimDeg = inputs.trim,
            settings = inputs.prefs,
            sensor = sensor,
            phoneLocation = phoneLoc,
            ephemeris = ephemeris,
            altitudeCorrection = correction,
            predictedHcDeg = predHc,
            predictedZnDeg = predZn,
            burstCapture = burst,
            statusBanner = banner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = LiveSextantUiState()
    )

    val fixSolution: StateFlow<CelestialFixSolution?> = combine(
        sightsState,
        settings,
        locationTracker.locationState
    ) { sightsUi, prefs, phoneLoc ->
        val allSights = (sightsUi as? SightsUiState.Success)?.sights.orEmpty()
        val activeSights = allSights.filter { it.includedInFix }
        if (activeSights.isEmpty()) {
            null
        } else {
            val drLat = prefs.drLatDeg
            val drLon = prefs.drLonDeg
            val startLat = if (drLat == 0.0 && drLon == 0.0 && phoneLoc.available) phoneLoc.latitude else drLat
            val startLon = if (drLat == 0.0 && drLon == 0.0 && phoneLoc.available) phoneLoc.longitude else drLon
            CelestialFixSolver.solveFix(activeSights, startLat, startLon)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
    )

    init {
        // Sync DataStore damping constant into live hardware sensor engine
        viewModelScope.launch {
            preferencesRepository.settingsFlow.collect { prefs ->
                sensorEngine.setDampingTau(prefs.dampingTauSec)
            }
        }
        // High-precision 5 Hz UTC chronometer clock
        viewModelScope.launch {
            while (true) {
                _utcEpochMs.value = System.currentTimeMillis()
                delay(200L)
            }
        }
    }

    fun startHardwareSensors() {
        sensorEngine.start()
        locationTracker.start()
    }

    fun stopHardwareSensors() {
        sensorEngine.stop()
        locationTracker.stop()
    }

    fun refreshLocationPermission() {
        locationTracker.start()
    }

    fun selectBody(body: CelestialBody) {
        _selectedBody.value = body
        if (!body.hasDiskLimb) {
            _selectedLimb.value = ObservedLimb.CENTER
        } else if (_selectedLimb.value == ObservedLimb.CENTER) {
            _selectedLimb.value = ObservedLimb.LOWER
        }
    }

    fun selectLimb(limb: ObservedLimb) {
        _selectedLimb.value = limb
    }

    fun setMicrometerTrim(trimDeg: Double) {
        _micrometerTrimDeg.value = trimDeg.coerceIn(-45.0, 45.0)
    }

    fun updateAlmanacStandard(standard: AlmanacStandard) {
        viewModelScope.launch {
            preferencesRepository.updateSettings { it.copy(almanacStandard = standard) }
        }
    }

    fun updateDampingTau(tauSec: Double) {
        sensorEngine.setDampingTau(tauSec)
        viewModelScope.launch {
            preferencesRepository.updateSettings { it.copy(dampingTauSec = tauSec) }
        }
    }

    fun toggleNightVision() {
        viewModelScope.launch {
            preferencesRepository.updateSettings { it.copy(nightVisionRed = !it.nightVisionRed) }
        }
    }

    fun updateCalibration(transform: (SextantSettings) -> SextantSettings) {
        viewModelScope.launch {
            preferencesRepository.updateSettings(transform)
        }
    }

    fun syncDrFromPhoneGps() {
        val loc = locationTracker.locationState.value
        if (!loc.available) {
            _statusBanner.value = "Phone GPS fix not yet acquired."
            return
        }
        viewModelScope.launch {
            preferencesRepository.updateSettings {
                it.copy(drLatDeg = loc.latitude, drLonDeg = loc.longitude)
            }
            _statusBanner.value = "DR synced to Phone GPS (${AlmanacEngine.formatLat(loc.latitude)}, ${AlmanacEngine.formatLon(loc.longitude)})."
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    /**
     * Captures a 2.0-second dampened sensor burst (20 averaged samples), computes exact
     * USNO/IMCCE ephemeris and corrected altitude (Ho), captures phone GPS lat/lon at
     * the exact time of sight, and persists the SightRecord to Cloud Firestore.
     */
    fun captureDampedSight(notes: String = "") {
        if (_burstCapture.value.capturing) return
        viewModelScope.launch {
            val totalSamples = 20
            val altSamples = mutableListOf<Double>()
            val azSinSamples = mutableListOf<Double>()
            val azCosSamples = mutableListOf<Double>()
            val jitterSamples = mutableListOf<Double>()
            val startEpoch = System.currentTimeMillis()

            _burstCapture.value = BurstCaptureState(capturing = true, progress = 0f, sampleCount = 0)
            try {
                for (i in 1..totalSamples) {
                    val snap = sensorEngine.telemetry.value
                    val hs = (snap.dampenedAltitudeDeg + _micrometerTrimDeg.value).coerceIn(-5.0, 90.0)
                    altSamples += hs
                    val azRad = snap.azimuthDeg * (PI / 180.0)
                    azSinSamples += sin(azRad)
                    azCosSamples += cos(azRad)
                    jitterSamples += snap.jitterArcMin
                    _burstCapture.value = BurstCaptureState(
                        capturing = true,
                        progress = i.toFloat() / totalSamples.toFloat(),
                        sampleCount = i
                    )
                    delay(100L)
                }

                val midEpoch = (startEpoch + System.currentTimeMillis()) / 2L
                val meanHsDeg = altSamples.average()
                val meanAzDeg = AlmanacEngine.normalizeDegrees(
                    atan2(azSinSamples.average(), azCosSamples.average()) * (180.0 / PI)
                )
                val meanJitter = jitterSamples.average()

                val prefs = settings.value
                val body = _selectedBody.value
                val limb = if (body.hasDiskLimb) _selectedLimb.value else ObservedLimb.CENTER
                val ephemeris = AlmanacEngine.computeEphemeris(body, midEpoch, prefs.almanacStandard)
                val correction = AlmanacEngine.correctAltitude(
                    sextantAltDeg = meanHsDeg,
                    limb = limb,
                    ephemeris = ephemeris,
                    standard = prefs.almanacStandard,
                    indexErrorArcMin = prefs.indexErrorArcMin,
                    heightOfEyeMeters = prefs.heightOfEyeMeters,
                    artificialHorizon = prefs.artificialHorizon,
                    temperatureCelsius = prefs.temperatureCelsius,
                    pressureHpa = prefs.pressureHpa
                )

                val phoneLoc = locationTracker.locationState.value
                val record = SightRecord(
                    userId = currentUserId,
                    bodyId = body.id,
                    bodyName = body.displayName(prefs.almanacStandard),
                    limb = limb.code,
                    almanacStandard = prefs.almanacStandard.code,
                    observedAtEpochMs = midEpoch,
                    sextantAltDeg = meanHsDeg,
                    observedAltDeg = correction.observedAltDeg,
                    azimuthDeg = meanAzDeg,
                    phoneLat = if (phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg,
                    phoneLon = if (phoneLoc.available) phoneLoc.longitude else prefs.drLonDeg,
                    phoneLocationAvailable = phoneLoc.available,
                    ghaDeg = ephemeris.ghaDeg,
                    decDeg = ephemeris.decDeg,
                    dampingTauSec = prefs.dampingTauSec,
                    jitterArcMin = meanJitter,
                    includedInFix = true,
                    notes = notes
                )

                val saveResult = sightRepository.saveSight(record)
                if (saveResult.isSuccess) {
                    _statusBanner.value = "Sight logged: ${record.bodyName} Ho ${AlmanacEngine.formatDegMin(record.observedAltDeg)} • Az ${String.format("%05.1f°", record.azimuthDeg)}"
                } else {
                    _statusBanner.value = "Could not save sight: ${saveResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                }
            } finally {
                _burstCapture.value = BurstCaptureState(capturing = false, progress = 0f, sampleCount = 0)
            }
        }
    }

    /**
     * Logs a manually entered or marine-sextant sight using current USNO/IMCCE ephemeris
     * and the phone's current GPS latitude/longitude.
     */
    fun logManualSight(
        body: CelestialBody,
        limb: ObservedLimb,
        sextantAltDeg: Double,
        azimuthDeg: Double,
        notes: String
    ) {
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val prefs = settings.value
            val effectiveLimb = if (body.hasDiskLimb) limb else ObservedLimb.CENTER
            val ephemeris = AlmanacEngine.computeEphemeris(body, nowMs, prefs.almanacStandard)
            val correction = AlmanacEngine.correctAltitude(
                sextantAltDeg = sextantAltDeg,
                limb = effectiveLimb,
                ephemeris = ephemeris,
                standard = prefs.almanacStandard,
                indexErrorArcMin = prefs.indexErrorArcMin,
                heightOfEyeMeters = prefs.heightOfEyeMeters,
                artificialHorizon = prefs.artificialHorizon,
                temperatureCelsius = prefs.temperatureCelsius,
                pressureHpa = prefs.pressureHpa
            )
            val phoneLoc = locationTracker.locationState.value
            val record = SightRecord(
                userId = currentUserId,
                bodyId = body.id,
                bodyName = body.displayName(prefs.almanacStandard),
                limb = effectiveLimb.code,
                almanacStandard = prefs.almanacStandard.code,
                observedAtEpochMs = nowMs,
                sextantAltDeg = sextantAltDeg,
                observedAltDeg = correction.observedAltDeg,
                azimuthDeg = AlmanacEngine.normalizeDegrees(azimuthDeg),
                phoneLat = if (phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg,
                phoneLon = if (phoneLoc.available) phoneLoc.longitude else prefs.drLonDeg,
                phoneLocationAvailable = phoneLoc.available,
                ghaDeg = ephemeris.ghaDeg,
                decDeg = ephemeris.decDeg,
                dampingTauSec = prefs.dampingTauSec,
                jitterArcMin = 0.0,
                includedInFix = true,
                notes = notes
            )
            val res = sightRepository.saveSight(record)
            _statusBanner.value = if (res.isSuccess) {
                "Manual sight saved to logbook: ${record.bodyName} Ho ${AlmanacEngine.formatDegMin(record.observedAltDeg)}"
            } else {
                "Failed to save sight: ${res.exceptionOrNull()?.localizedMessage ?: "Error"}"
            }
        }
    }

    fun toggleSightInFix(sight: SightRecord) {
        if (sight.id.isBlank()) return
        viewModelScope.launch {
            val res = sightRepository.toggleIncludedInFix(sight.id, !sight.includedInFix)
            if (res.isFailure) {
                _statusBanner.value = "Update failed: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    fun updateSightNotes(sightId: String, notes: String) {
        if (sightId.isBlank()) return
        viewModelScope.launch {
            val res = sightRepository.updateSightNotes(sightId, notes)
            if (res.isFailure) {
                _statusBanner.value = "Could not update note: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    fun deleteSight(sightId: String) {
        if (sightId.isBlank()) return
        viewModelScope.launch {
            val res = sightRepository.deleteSight(sightId)
            if (res.isFailure) {
                _statusBanner.value = "Could not delete sight: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        sensorEngine.stop()
        locationTracker.stop()
    }

    private data class BaseInputs(
        val utc: Long,
        val body: CelestialBody,
        val limb: ObservedLimb,
        val trim: Double,
        val prefs: SextantSettings
    )

    private companion object {
        const val TAG = "SextantVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
