package com.example.ui

import android.hardware.GeomagneticField
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.AltitudeCorrectionBreakdown
import com.example.almanac.CelestialBody
import com.example.almanac.EphemerisData
import com.example.almanac.ObservedLimb
import com.example.data.FixSessionRecord
import com.example.data.SextantPreferencesRepository
import com.example.data.SextantSettings
import com.example.data.SightRecord
import com.example.data.SightRepository
import com.example.navigation.CelestialFixSolution
import com.example.navigation.ManualAlmanacInputs
import com.example.navigation.ManualAlmanacResult
import com.example.navigation.ManualAlmanacWorksheet
import com.example.navigation.CelestialFixSolver
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.OpticalLockState
import com.example.sensors.PhoneLocationState
import com.example.sensors.PhoneLocationTracker
import com.example.sensors.SensorTelemetry
import com.example.sensors.SextantSensorEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Loading / Ready / Oops states for the saved sight logbook.
sealed interface SightsUiState {
    data object Loading : SightsUiState
    data class Success(val sights: List<SightRecord>) : SightsUiState
    data class Error(val message: String) : SightsUiState
}

// Loading / Ready / Oops states for the list of Fix Session folders.
sealed interface FixSessionsUiState {
    data object Loading : FixSessionsUiState
    data class Success(val sessions: List<FixSessionRecord>) : FixSessionsUiState
    data class Error(val message: String) : FixSessionsUiState
}

// Remembers boat speed/course when you are looking at unassigned sights.
data class UnassignedMotionParams(
    val runningFix: Boolean = false,
    val speedKnots: Double = 0.0,
    val trueCourseDeg: Double = 0.0
)

// Everything the Fix & Log screen needs in one tidy bundle.
data class ActiveFixUiState(
    val sessions: List<FixSessionRecord> = emptyList(),
    val selectedFixId: String = "",
    val activeSession: FixSessionRecord? = null,
    val sightsInActiveFix: List<SightRecord> = emptyList(),
    val sightCountByFixId: Map<String, Int> = emptyMap(),
    val unassignedSightCount: Int = 0,
    val totalSightCount: Int = 0,
    val runningFix: Boolean = false,
    val speedKnots: Double = 0.0,
    val trueCourseDeg: Double = 0.0,
    val assumedLatDeg: Double = 37.7749,
    val assumedLonDeg: Double = -122.4194,
    val fixSolution: CelestialFixSolution? = null
)

// Progress info shown while taking a multi-sample sight or aligning on a star.
data class BurstCaptureState(
    val capturing: Boolean = false,
    val progress: Float = 0f,
    val sampleCount: Int = 0,
    val label: String = ""
)

// One star, planet, Sun, or Moon ready to be drawn on the camera screen.
data class SkyOverlayBody(
    val id: String,
    val displayName: String,
    val hcDeg: Double,
    val apparentAltDeg: Double,
    val znDeg: Double,
    val magnitude: Double,
    val angularDiameterArcMin: Double,
    val isDisk: Boolean,
    val isSelectedTarget: Boolean,
    val angularDistanceDeg: Double = 180.0
)

// Live dashboard snapshot holding the clock, sensors, GPS, selected star, and math results.
data class LiveSextantUiState(
    val utcEpochMs: Long = System.currentTimeMillis(),
    val selectedBody: CelestialBody = AlmanacEngine.catalog.first(),
    val selectedLimb: ObservedLimb = ObservedLimb.LOWER,
    val micrometerTrimDeg: Double = 0.0,
    val cameraVerticalFovDeg: Double = 54.0,
    val calibratedTrackingAltDeg: Double = 0.0,
    val calibratedTrackingAzimuthDeg: Double = 0.0,
    val calibratedDampedAzimuthDeg: Double = 0.0,
    val settings: SextantSettings = SextantSettings(),
    val sensor: SensorTelemetry = SensorTelemetry(),
    val phoneLocation: PhoneLocationState = PhoneLocationState(),
    val ephemeris: EphemerisData = EphemerisData(
        body = AlmanacEngine.catalog.first(),
        epochMs = 0L,
        standard = AlmanacStandard.USNO,
        julianDate = 2451545.0,
        ghaAriesDeg = 0.0,
        ghaDeg = 0.0,
        decDeg = 0.0,
        shaDeg = null,
        semiDiameterArcMin = 16.0,
        horizontalParallaxArcMin = 0.15,
        vCorrectionArcMinPerHr = 0.0,
        dCorrectionArcMinPerHr = 0.0,
        equationOfTimeMin = 0.0
    ),
    val altitudeCorrection: AltitudeCorrectionBreakdown = AltitudeCorrectionBreakdown(
        sextantAltDeg = 0.0,
        indexErrorArcMin = 0.0,
        dipArcMin = 0.0,
        apparentAltDeg = 0.0,
        refractionArcMin = 0.0,
        semiDiameterArcMin = 0.0,
        parallaxArcMin = 0.0,
        observedAltDeg = 0.0
    ),
    val predictedHcDeg: Double = 0.0,
    val predictedZnDeg: Double = 0.0,
    val skyOverlayBodies: List<SkyOverlayBody> = emptyList(),
    val opticalLock: OpticalLockState = OpticalLockState(),
    val burstCapture: BurstCaptureState = BurstCaptureState(),
    val statusBanner: String? = null
)

// The "brain" of the app: glues together the sensors, GPS, Almanac math,
// phone settings, and cloud database so every screen stays automatically in sync.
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
    private val _cameraVerticalFovDeg = MutableStateFlow(54.0)
    private val _opticalLockState = MutableStateFlow(OpticalLockState())
    private val _burstCapture = MutableStateFlow(BurstCaptureState())
    private val _statusBanner = MutableStateFlow<String?>(null)

    // null = auto-pick latest saved Fix Session (or "" unassigned if no sessions exist)
    private val _selectedFixId = MutableStateFlow<String?>(null)
    private val _unassignedMotion = MutableStateFlow(UnassignedMotionParams())

    // Remember the local Magnetic-to-True North gap so we don't recalculate it every split second.
    private var cachedDeclinationLat = Double.NaN
    private var cachedDeclinationLon = Double.NaN
    private var cachedDeclinationEpochMs = 0L
    private var cachedDeclinationDeg = 0.0

    // Save the 64-body sky map for 1 full second so the phone stays cool and fast.
    private data class SkyCacheKey(
        val utcEpochMs: Long,
        val latQuantized: Int,
        val lonQuantized: Int,
        val standard: AlmanacStandard,
        val tempQuantized: Int,
        val pressQuantized: Int,
        val elevQuantized: Int,
        val selectedBodyId: String
    )
    private data class CachedSkySnapshot(
        val key: SkyCacheKey,
        val selectedEphemeris: EphemerisData,
        val predictedHcDeg: Double,
        val predictedZnDeg: Double,
        val visibleBodies: List<SkyOverlayBody>
    )
    private var cachedSky: CachedSkySnapshot? = null

    val settings: StateFlow<SextantSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SextantSettings()
        )

    // Live stream of your saved Fix Session folders from the cloud.
    val fixSessionsState: StateFlow<FixSessionsUiState> = sightRepository.observeFixSessions(currentUserId)
        .map<List<FixSessionRecord>, FixSessionsUiState> { FixSessionsUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing fix sessions", rootError)
            emit(FixSessionsUiState.Error(rootError.message ?: "Failed to load fix sessions."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = FixSessionsUiState.Loading
        )

    // Live stream of your saved star sights from the cloud (with friendly error handling).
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

    private data class CameraCaptureState(
        val fovDeg: Double,
        val opticalLock: OpticalLockState,
        val burst: BurstCaptureState,
        val banner: String?
    )

    private val cameraAndCapture = combine(
        _cameraVerticalFovDeg,
        _opticalLockState,
        _burstCapture,
        _statusBanner
    ) { fov, optLock, burst, banner ->
        CameraCaptureState(fov, optLock, burst, banner)
    }

    val liveState: StateFlow<LiveSextantUiState> = combine(
        baseInputs,
        sensorEngine.telemetry,
        locationTracker.locationState,
        cameraAndCapture
    ) { inputs, sensor, phoneLoc, camState ->
        val vFovDeg = camState.fovDeg
        val optLock = camState.opticalLock
        val burst = camState.burst
        val banner = camState.banner
        val effectiveLimb = if (inputs.body.hasDiskLimb) inputs.limb else ObservedLimb.CENTER

        val refLat = if (phoneLoc.available) phoneLoc.latitude else inputs.prefs.drLatDeg
        val refLon = if (phoneLoc.available) phoneLoc.longitude else inputs.prefs.drLonDeg
        if (cachedDeclinationLat.isNaN() ||
            kotlin.math.abs(refLat - cachedDeclinationLat) > 0.1 ||
            kotlin.math.abs(refLon - cachedDeclinationLon) > 0.1 ||
            kotlin.math.abs(inputs.utc - cachedDeclinationEpochMs) > 3_600_000L
        ) {
            val geoField = GeomagneticField(
                refLat.toFloat(),
                refLon.toFloat(),
                0f,
                inputs.utc
            )
            cachedDeclinationLat = refLat
            cachedDeclinationLon = refLon
            cachedDeclinationEpochMs = inputs.utc
            cachedDeclinationDeg = geoField.declination.toDouble()
            sensorEngine.setMagneticDeclination(cachedDeclinationDeg)
        }

        // Refresh the whole 64-body sky catalog only once a second (or if you move / change settings).
        val skyKey = SkyCacheKey(
            utcEpochMs = inputs.utc,
            latQuantized = (refLat * 10_000.0).toInt(),
            lonQuantized = (refLon * 10_000.0).toInt(),
            standard = inputs.prefs.almanacStandard,
            tempQuantized = (inputs.prefs.temperatureCelsius * 10.0).toInt(),
            pressQuantized = (inputs.prefs.pressureHpa * 10.0).toInt(),
            elevQuantized = (inputs.prefs.observerElevationMeters * 10.0).toInt(),
            selectedBodyId = inputs.body.id
        )
        val skySnapshot = cachedSky?.takeIf { it.key == skyKey } ?: run {
            val selectedEp = AlmanacEngine.computeEphemeris(
                body = inputs.body,
                epochMs = inputs.utc,
                standard = inputs.prefs.almanacStandard
            )
            val (_, pHc, pZn) = CelestialFixSolver.computeHcAndZn(
                latDeg = refLat,
                lonDeg = refLon,
                ghaDeg = selectedEp.ghaDeg,
                decDeg = selectedEp.decDeg
            )
            val visible = AlmanacEngine.catalog.mapNotNull { body ->
                val ep = if (body.id == inputs.body.id) {
                    selectedEp
                } else {
                    AlmanacEngine.computeEphemeris(body, inputs.utc, inputs.prefs.almanacStandard)
                }
                val (_, bHc, bZn) = CelestialFixSolver.computeHcAndZn(
                    latDeg = refLat,
                    lonDeg = refLon,
                    ghaDeg = ep.ghaDeg,
                    decDeg = ep.decDeg
                )
                val isTarget = body.id == inputs.body.id
                if (bHc >= -3.0 || isTarget) {
                    val apparentAlt = AlmanacEngine.apparentSkyAltitudeDeg(
                        hcDeg = bHc,
                        ephemeris = ep,
                        standard = inputs.prefs.almanacStandard,
                        temperatureCelsius = inputs.prefs.temperatureCelsius,
                        pressureHpa = inputs.prefs.pressureHpa,
                        observerLatDeg = refLat,
                        observerElevationMeters = inputs.prefs.observerElevationMeters
                    )
                    SkyOverlayBody(
                        id = body.id,
                        displayName = body.displayName(inputs.prefs.almanacStandard),
                        hcDeg = bHc,
                        apparentAltDeg = apparentAlt,
                        znDeg = bZn,
                        magnitude = body.magnitude,
                        angularDiameterArcMin = if (body.hasDiskLimb) ep.semiDiameterArcMin * 2.0 else 0.0,
                        isDisk = body.hasDiskLimb,
                        isSelectedTarget = isTarget,
                        angularDistanceDeg = 180.0
                    )
                } else {
                    null
                }
            }
            CachedSkySnapshot(
                key = skyKey,
                selectedEphemeris = selectedEp,
                predictedHcDeg = pHc,
                predictedZnDeg = pZn,
                visibleBodies = visible
            ).also { cachedSky = it }
        }

        val ephemeris = skySnapshot.selectedEphemeris
        val hsDeg = (sensor.dampenedAltitudeDeg + inputs.trim).coerceIn(-89.5, 90.0)
        val correction = AlmanacEngine.correctAltitude(
            sextantAltDeg = hsDeg,
            limb = effectiveLimb,
            ephemeris = ephemeris,
            standard = inputs.prefs.almanacStandard,
            indexErrorArcMin = inputs.prefs.indexErrorArcMin,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = inputs.prefs.temperatureCelsius,
            pressureHpa = inputs.prefs.pressureHpa,
            observerLatDeg = refLat,
            observerElevationMeters = inputs.prefs.observerElevationMeters
        )

        // Calibrated optical pointing (applies saved Index Error & Compass Bias)
        val calibratedTrackingAltDeg = (
            sensor.trackingAltitudeDeg + inputs.trim + inputs.prefs.indexErrorArcMin / 60.0
            ).coerceIn(-89.5, 89.5)
        val calibratedTrackingAzDeg = BackCameraOrientationMath.normalizeAzimuth(
            sensor.trackingAzimuthDeg + inputs.prefs.azimuthBiasDeg
        )
        val calibratedDampedAltDeg = correction.apparentAltDeg.coerceIn(-89.5, 89.5)
        val calibratedDampedAzDeg = BackCameraOrientationMath.normalizeAzimuth(
            sensor.azimuthDeg + inputs.prefs.azimuthBiasDeg
        )

        // Measure "Closest" using calm damped aim so tapping the button doesn't jolt onto another star.
        val cosAlt = cos(calibratedDampedAltDeg.coerceIn(-80.0, 80.0) * (PI / 180.0)).coerceAtLeast(0.18)
        val skyOverlay = skySnapshot.visibleBodies.map { body ->
            val dAz = BackCameraOrientationMath.wrapSignedDegrees(body.znDeg - calibratedDampedAzDeg)
            val dAlt = body.apparentAltDeg - calibratedDampedAltDeg
            val horizDeg = dAz * cosAlt
            val angDist = sqrt(horizDeg * horizDeg + dAlt * dAlt)
            body.copy(angularDistanceDeg = angDist)
        }

        LiveSextantUiState(
            utcEpochMs = inputs.utc,
            selectedBody = inputs.body,
            selectedLimb = effectiveLimb,
            micrometerTrimDeg = inputs.trim,
            cameraVerticalFovDeg = vFovDeg,
            calibratedTrackingAltDeg = calibratedTrackingAltDeg,
            calibratedTrackingAzimuthDeg = calibratedTrackingAzDeg,
            calibratedDampedAzimuthDeg = calibratedDampedAzDeg,
            settings = inputs.prefs,
            sensor = sensor,
            phoneLocation = phoneLoc,
            ephemeris = ephemeris,
            altitudeCorrection = correction,
            predictedHcDeg = skySnapshot.predictedHcDeg,
            predictedZnDeg = skySnapshot.predictedZnDeg,
            skyOverlayBodies = skyOverlay,
            opticalLock = optLock,
            burstCapture = burst,
            statusBanner = banner
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = LiveSextantUiState()
    )

    private val fixInputs = combine(
        fixSessionsState,
        sightsState,
        _selectedFixId,
        _unassignedMotion
    ) { sessionsUi, sightsUi, requestedFixId, unassignedMotion ->
        FixSelectionInputs(sessionsUi, sightsUi, requestedFixId, unassignedMotion)
    }

    val activeFixState: StateFlow<ActiveFixUiState> = combine(
        fixInputs,
        settings,
        locationTracker.locationState
    ) { inputs, prefs, phoneLoc ->
        val sessions = (inputs.sessionsUi as? FixSessionsUiState.Success)?.sessions.orEmpty()
        val allSights = (inputs.sightsUi as? SightsUiState.Success)?.sights.orEmpty()
        val sessionIds = sessions.map { it.id }.toSet()

        val resolvedFixId = when {
            inputs.requestedFixId == "" -> ""
            inputs.requestedFixId != null && inputs.requestedFixId in sessionIds -> inputs.requestedFixId
            sessions.isNotEmpty() -> sessions.first().id
            else -> ""
        }
        val activeSession = sessions.firstOrNull { it.id == resolvedFixId }

        val countsByFix = mutableMapOf<String, Int>()
        var unassignedCount = 0
        for (s in allSights) {
            if (s.fixId.isBlank() || s.fixId !in sessionIds) {
                unassignedCount++
            } else {
                countsByFix[s.fixId] = (countsByFix[s.fixId] ?: 0) + 1
            }
        }

        val sightsInFix = if (resolvedFixId.isBlank()) {
            allSights.filter { it.fixId.isBlank() || it.fixId !in sessionIds }
        } else {
            allSights.filter { it.fixId == resolvedFixId }
        }

        val runningFix = activeSession?.runningFix ?: inputs.unassignedMotion.runningFix
        val speedKnots = activeSession?.speedKnots ?: inputs.unassignedMotion.speedKnots
        val trueCourseDeg = activeSession?.trueCourseDeg ?: inputs.unassignedMotion.trueCourseDeg
        val assumedLat = activeSession?.assumedLatDeg
            ?: if (prefs.drLatDeg == 0.0 && prefs.drLonDeg == 0.0 && phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg
        val assumedLon = activeSession?.assumedLonDeg
            ?: if (prefs.drLatDeg == 0.0 && prefs.drLonDeg == 0.0 && phoneLoc.available) phoneLoc.longitude else prefs.drLonDeg

        val includedSights = sightsInFix.filter { it.includedInFix }
        val solution = if (includedSights.isEmpty()) {
            null
        } else {
            CelestialFixSolver.solveFix(
                sights = includedSights,
                drLatDeg = assumedLat,
                drLonDeg = assumedLon,
                runningFix = runningFix,
                speedKnots = speedKnots,
                trueCourseDeg = trueCourseDeg
            )
        }

        ActiveFixUiState(
            sessions = sessions,
            selectedFixId = resolvedFixId,
            activeSession = activeSession,
            sightsInActiveFix = sightsInFix,
            sightCountByFixId = countsByFix,
            unassignedSightCount = unassignedCount,
            totalSightCount = allSights.size,
            runningFix = runningFix,
            speedKnots = speedKnots,
            trueCourseDeg = trueCourseDeg,
            assumedLatDeg = assumedLat,
            assumedLonDeg = assumedLon,
            fixSolution = solution
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = ActiveFixUiState()
    )

    init {
        // Keep the sensor engine matched to whatever shake-smoothing value you saved.
        viewModelScope.launch {
            preferencesRepository.settingsFlow.collect { prefs ->
                sensorEngine.setDampingTau(prefs.dampingTauSec)
            }
        }
        // Tick the UTC clock 5 times a second so time reads crisp and live.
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

    fun updateCameraVerticalFov(fovDeg: Double) {
        val clamped = fovDeg.coerceIn(20.0, 110.0)
        if (kotlin.math.abs(_cameraVerticalFovDeg.value - clamped) > 0.2) {
            _cameraVerticalFovDeg.value = clamped
        }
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

    // --- Fix Sessions Management (Unlimited named fixes) ---

    fun selectFixSession(fixId: String) {
        _selectedFixId.value = fixId
    }

    fun createFixSession(
        name: String,
        runningFix: Boolean,
        speedKnots: Double,
        trueCourseDeg: Double,
        assumedLatDeg: Double,
        assumedLonDeg: Double,
        notes: String
    ) {
        viewModelScope.launch {
            val session = FixSessionRecord(
                userId = currentUserId,
                name = name,
                runningFix = runningFix,
                speedKnots = speedKnots,
                trueCourseDeg = trueCourseDeg,
                assumedLatDeg = assumedLatDeg,
                assumedLonDeg = assumedLonDeg,
                notes = notes
            )
            val result = sightRepository.createFixSession(session)
            result.onSuccess { newId ->
                _selectedFixId.value = newId
                _statusBanner.value = "Created fix session: $name"
            }.onFailure { err ->
                _statusBanner.value = "Could not create fix: ${err.localizedMessage ?: "Unknown error"}"
            }
        }
    }

    fun updateFixSession(
        fixId: String,
        name: String,
        runningFix: Boolean,
        speedKnots: Double,
        trueCourseDeg: Double,
        assumedLatDeg: Double,
        assumedLonDeg: Double,
        notes: String
    ) {
        if (fixId.isBlank()) {
            _unassignedMotion.value = UnassignedMotionParams(
                runningFix = runningFix,
                speedKnots = speedKnots.coerceIn(0.0, 60.0),
                trueCourseDeg = AlmanacEngine.normalizeDegrees(trueCourseDeg)
            )
            viewModelScope.launch {
                preferencesRepository.updateSettings {
                    it.copy(
                        drLatDeg = assumedLatDeg.coerceIn(-90.0, 90.0),
                        drLonDeg = assumedLonDeg.coerceIn(-180.0, 180.0)
                    )
                }
            }
            return
        }
        viewModelScope.launch {
            val res = sightRepository.updateFixSession(
                fixId = fixId,
                name = name,
                runningFix = runningFix,
                speedKnots = speedKnots,
                trueCourseDeg = trueCourseDeg,
                assumedLatDeg = assumedLatDeg,
                assumedLonDeg = assumedLonDeg,
                notes = notes
            )
            if (res.isFailure) {
                _statusBanner.value = "Update failed: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    fun applyActiveFixMotion(
        runningFix: Boolean,
        speedKnots: Double,
        trueCourseDeg: Double,
        assumedLatDeg: Double,
        assumedLonDeg: Double
    ) {
        val current = activeFixState.value
        val activeSession = current.activeSession
        if (activeSession == null) {
            _unassignedMotion.value = UnassignedMotionParams(
                runningFix = runningFix,
                speedKnots = speedKnots.coerceIn(0.0, 60.0),
                trueCourseDeg = AlmanacEngine.normalizeDegrees(trueCourseDeg)
            )
            viewModelScope.launch {
                preferencesRepository.updateSettings {
                    it.copy(
                        drLatDeg = assumedLatDeg.coerceIn(-90.0, 90.0),
                        drLonDeg = assumedLonDeg.coerceIn(-180.0, 180.0)
                    )
                }
            }
        } else {
            updateFixSession(
                fixId = activeSession.id,
                name = activeSession.name,
                runningFix = runningFix,
                speedKnots = speedKnots,
                trueCourseDeg = trueCourseDeg,
                assumedLatDeg = assumedLatDeg,
                assumedLonDeg = assumedLonDeg,
                notes = activeSession.notes
            )
        }
    }

    fun syncActiveFixAssumedFromGps() {
        val loc = locationTracker.locationState.value
        if (!loc.available) {
            _statusBanner.value = "Phone GPS fix not yet acquired."
            return
        }
        val current = activeFixState.value
        applyActiveFixMotion(
            runningFix = current.runningFix,
            speedKnots = current.speedKnots,
            trueCourseDeg = current.trueCourseDeg,
            assumedLatDeg = loc.latitude,
            assumedLonDeg = loc.longitude
        )
        _statusBanner.value = "Assumed position synced to Phone GPS."
    }

    fun deleteFixSession(fixId: String) {
        if (fixId.isBlank()) return
        viewModelScope.launch {
            // Preserve all observations by moving any linked sights back to unassigned ("")
            val allSights = (sightsState.value as? SightsUiState.Success)?.sights.orEmpty()
            allSights.filter { it.fixId == fixId && it.id.isNotBlank() }.forEach { sight ->
                sightRepository.assignSightToFix(sight.id, "")
            }
            val res = sightRepository.deleteFixSession(fixId)
            if (res.isSuccess) {
                if (_selectedFixId.value == fixId) {
                    _selectedFixId.value = null
                }
                _statusBanner.value = "Fix session deleted (sights kept in Unassigned)."
            } else {
                _statusBanner.value = "Could not delete fix: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    fun assignSightToFix(sightId: String, targetFixId: String) {
        if (sightId.isBlank()) return
        viewModelScope.launch {
            val res = sightRepository.assignSightToFix(sightId, targetFixId)
            if (res.isFailure) {
                _statusBanner.value = "Could not move sight: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    /**
     * One-tap camera alignment:
     * Point at a star, planet, Moon, or filtered Sun, and we average 10 quick readings
     * over 1 second to cancel out both lens tilt error (IE) and compass offset.
     */
    fun calibrateOnKnownTarget(
        body: CelestialBody,
        limb: ObservedLimb
    ) {
        if (_burstCapture.value.capturing) return
        val effectiveLimb = if (body.hasDiskLimb) limb else ObservedLimb.CENTER
        selectBody(body)
        selectLimb(effectiveLimb)

        viewModelScope.launch {
            val totalSamples = 10
            val altSamples = mutableListOf<Double>()
            val azSinSamples = mutableListOf<Double>()
            val azCosSamples = mutableListOf<Double>()
            val startEpoch = System.currentTimeMillis()
            val prefs = settings.value
            val limbTag = if (body.hasDiskLimb) " (${effectiveLimb.label(prefs.almanacStandard)})" else ""

            _burstCapture.value = BurstCaptureState(
                capturing = true,
                progress = 0f,
                sampleCount = 0,
                label = "Aligning ${body.displayName(prefs.almanacStandard)}$limbTag…"
            )
            try {
                for (i in 1..totalSamples) {
                    val snap = sensorEngine.telemetry.value
                    altSamples += (snap.dampenedAltitudeDeg + _micrometerTrimDeg.value).coerceIn(-89.5, 89.5)
                    val azRad = snap.azimuthDeg * (PI / 180.0)
                    azSinSamples += sin(azRad)
                    azCosSamples += cos(azRad)
                    _burstCapture.value = BurstCaptureState(
                        capturing = true,
                        progress = i.toFloat() / totalSamples.toFloat(),
                        sampleCount = i,
                        label = "Aligning ${body.displayName(prefs.almanacStandard)}$limbTag…"
                    )
                    delay(100L)
                }

                val midEpoch = (startEpoch + System.currentTimeMillis()) / 2L
                val measuredHsDeg = altSamples.average()
                val measuredUnbiasedAzDeg = BackCameraOrientationMath.normalizeAzimuth(
                    atan2(azSinSamples.average(), azCosSamples.average()) * (180.0 / PI)
                )

                val phoneLoc = locationTracker.locationState.value
                val refLat = if (phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg
                val refLon = if (phoneLoc.available) phoneLoc.longitude else prefs.drLonDeg

                val ephemeris = AlmanacEngine.computeEphemeris(body, midEpoch, prefs.almanacStandard)
                val (_, trueHcDeg, trueZnDeg) = CelestialFixSolver.computeHcAndZn(
                    latDeg = refLat,
                    lonDeg = refLon,
                    ghaDeg = ephemeris.ghaDeg,
                    decDeg = ephemeris.decDeg
                )

                val solvedIeArcMin = AlmanacEngine.solveIndexErrorForKnownTarget(
                    measuredHsDeg = measuredHsDeg,
                    trueHcDeg = trueHcDeg,
                    limb = effectiveLimb,
                    ephemeris = ephemeris,
                    standard = prefs.almanacStandard,
                    heightOfEyeMeters = 0.0,
                    artificialHorizon = true,
                    temperatureCelsius = prefs.temperatureCelsius,
                    pressureHpa = prefs.pressureHpa,
                    observerLatDeg = refLat,
                    observerElevationMeters = prefs.observerElevationMeters
                )
                val solvedAzBiasDeg = BackCameraOrientationMath.wrapSignedDegrees(
                    trueZnDeg - measuredUnbiasedAzDeg
                )

                preferencesRepository.updateSettings {
                    it.copy(
                        indexErrorArcMin = solvedIeArcMin,
                        azimuthBiasDeg = solvedAzBiasDeg,
                        isOpticallyCalibrated = true
                    )
                }

                _statusBanner.value = String.format(
                    Locale.US,
                    "Aligned to %s%s • IE %+.1f' • Compass %+.1f° (Labels only)",
                    body.displayName(prefs.almanacStandard),
                    limbTag,
                    solvedIeArcMin,
                    solvedAzBiasDeg
                )
            } finally {
                _burstCapture.value = BurstCaptureState()
            }
        }
    }

    fun resetOpticalCalibration() {
        _micrometerTrimDeg.value = 0.0
        viewModelScope.launch {
            preferencesRepository.updateSettings {
                it.copy(
                    indexErrorArcMin = 0.0,
                    azimuthBiasDeg = 0.0,
                    isOpticallyCalibrated = false
                )
            }
            _statusBanner.value = "Optical calibration reset (IE 0.0' • Compass Bias 0.0°)."
        }
    }

    fun syncDrFromPhoneGps() {
        val loc = locationTracker.locationState.value
        if (!loc.available) {
            _statusBanner.value = "Phone GPS fix not yet acquired."
            return
        }
        viewModelScope.launch {
            val gpsElevMeters = if (loc.hasAltitude) loc.altitudeMeters.coerceIn(0.0, 9000.0) else null
            preferencesRepository.updateSettings {
                it.copy(
                    drLatDeg = loc.latitude,
                    drLonDeg = loc.longitude,
                    observerElevationMeters = gpsElevMeters ?: it.observerElevationMeters
                )
            }
            val elevNote = gpsElevMeters?.let { String.format(Locale.US, " • Elev %.0f m", it) } ?: ""
            _statusBanner.value = "DR synced to Phone GPS (${AlmanacEngine.formatLat(loc.latitude)}, ${AlmanacEngine.formatLon(loc.longitude)}$elevNote)."
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun toggleOpticalLock() {
        val next = !_opticalLockState.value.enabled
        _opticalLockState.value = OpticalLockState(enabled = next)
        _statusBanner.value = if (next) {
            "Optical Lock ON: place a bright star or planet inside the reticle and tap Shoot. Hand sway is compensated frame-by-frame."
        } else {
            "Optical Lock OFF: using standard damped sensor capture."
        }
    }

    fun onOpticalLockFrame(frame: OpticalLockState) {
        if (!_opticalLockState.value.enabled) return
        _opticalLockState.value = frame.copy(enabled = true)
    }

    /**
     * Finds whichever star or planet sits closest inside the aiming ring
     * and shoots a calm sight for it right away.
     */
    fun captureClosestInHudCircle(zoomRatio: Float, lockedBodyId: String? = null) {
        if (_burstCapture.value.capturing) return
        if (!lockedBodyId.isNullOrBlank()) {
            val lockedBody = AlmanacEngine.bodyById(lockedBodyId)
            selectBody(lockedBody)
            captureDampedSight(overrideBody = lockedBody)
            return
        }

        val hudRadiusDeg = (liveState.value.cameraVerticalFovDeg * 0.14) / zoomRatio.coerceIn(1f, 12f)
        val bodies = liveState.value.skyOverlayBodies
        val closestInCircle = bodies
            .filter { it.angularDistanceDeg <= hudRadiusDeg }
            .minByOrNull { it.angularDistanceDeg }

        if (closestInCircle != null) {
            val matchedBody = AlmanacEngine.bodyById(closestInCircle.id)
            selectBody(matchedBody)
            captureDampedSight(overrideBody = matchedBody)
        } else {
            val nearestOverall = bodies.minByOrNull { it.angularDistanceDeg }
            _statusBanner.value = if (nearestOverall != null) {
                "No object inside HUD ring (nearest is ${nearestOverall.displayName}, ${String.format(Locale.US, "%.1f°", nearestOverall.angularDistanceDeg)} away). Center target in the ring or tap its chip."
            } else {
                "No celestial body currently inside the HUD ring."
            }
        }
    }

    /**
     * Takes a steady 20-sample sight (using Optical Lock frames if turned on,
     * or smooth sensor readings otherwise), saves your GPS spot and Almanac math,
     * and uploads the finished SightRecord to the cloud.
     */
    fun captureDampedSight(notes: String = "", overrideBody: CelestialBody? = null) {
        if (_burstCapture.value.capturing) return
        val lockedBody = overrideBody ?: _selectedBody.value
        val lockedLimb = if (lockedBody.hasDiskLimb) {
            _selectedLimb.value
        } else {
            ObservedLimb.CENTER
        }
        val activeFix = activeFixState.value
        val targetFixId = activeFix.selectedFixId
        val targetFixLabel = activeFix.activeSession?.name

        viewModelScope.launch {
            val totalSamples = 20
            val altSamples = mutableListOf<Double>()
            val azSinSamples = mutableListOf<Double>()
            val azCosSamples = mutableListOf<Double>()
            val jitterSamples = mutableListOf<Double>()
            val startEpoch = System.currentTimeMillis()

            val bodyLabel = lockedBody.displayName(settings.value.almanacStandard)
            val useOpticalLock = _opticalLockState.value.enabled
            _burstCapture.value = BurstCaptureState(
                capturing = true,
                progress = 0f,
                sampleCount = 0,
                label = if (useOpticalLock) "Lock $bodyLabel (0/$totalSamples)…" else "$bodyLabel (0/$totalSamples)…"
            )
            try {
                var usedOpticalFrames = 0
                if (useOpticalLock) {
                    // Wait for up to ~2.8s of crisp, low-motion optically tracked camera frames
                    // where Ha(t) = Alt_sensor(t) + optical pixel offset(t).
                    val deadlineMs = startEpoch + 2800L
                    var lastFrameTs = -1L
                    while (altSamples.size < totalSamples && System.currentTimeMillis() < deadlineMs) {
                        val lock = _opticalLockState.value
                        if (lock.enabled && lock.isLocked && !lock.frameRejectedFastMotion && lock.timestampMs > lastFrameTs) {
                            lastFrameTs = lock.timestampMs
                            altSamples += lock.compensatedAltDeg.coerceIn(-5.0, 90.0)
                            val azRad = lock.compensatedAzDeg * (PI / 180.0)
                            azSinSamples += sin(azRad)
                            azCosSamples += cos(azRad)
                            jitterSamples += sensorEngine.telemetry.value.jitterArcMin
                            usedOpticalFrames = altSamples.size
                            _burstCapture.value = BurstCaptureState(
                                capturing = true,
                                progress = usedOpticalFrames.toFloat() / totalSamples.toFloat(),
                                sampleCount = usedOpticalFrames,
                                label = "Lock $bodyLabel ($usedOpticalFrames/$totalSamples)…"
                            )
                        }
                        delay(40L)
                    }
                }

                val fellBackToSensors = useOpticalLock && usedOpticalFrames < 5
                if (!useOpticalLock || fellBackToSensors) {
                    if (fellBackToSensors) {
                        altSamples.clear()
                        azSinSamples.clear()
                        azCosSamples.clear()
                        jitterSamples.clear()
                        usedOpticalFrames = 0
                    }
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
                            sampleCount = i,
                            label = "$bodyLabel ($i/$totalSamples)…"
                        )
                        delay(100L)
                    }
                }

                val midEpoch = (startEpoch + System.currentTimeMillis()) / 2L
                val meanHsDeg = altSamples.average()
                val prefs = settings.value
                val meanUnbiasedAzDeg = AlmanacEngine.normalizeDegrees(
                    atan2(azSinSamples.average(), azCosSamples.average()) * (180.0 / PI)
                )
                val calibratedAzDeg = AlmanacEngine.normalizeDegrees(
                    meanUnbiasedAzDeg + prefs.azimuthBiasDeg
                )
                val meanJitter = jitterSamples.average()

                val phoneLoc = locationTracker.locationState.value
                val refLat = if (phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg
                val body = lockedBody
                val limb = lockedLimb
                val ephemeris = AlmanacEngine.computeEphemeris(body, midEpoch, prefs.almanacStandard)
                val correction = AlmanacEngine.correctAltitude(
                    sextantAltDeg = meanHsDeg,
                    limb = limb,
                    ephemeris = ephemeris,
                    standard = prefs.almanacStandard,
                    indexErrorArcMin = prefs.indexErrorArcMin,
                    heightOfEyeMeters = 0.0,
                    artificialHorizon = true,
                    temperatureCelsius = prefs.temperatureCelsius,
                    pressureHpa = prefs.pressureHpa,
                    observerLatDeg = refLat,
                    observerElevationMeters = prefs.observerElevationMeters
                )
                val autoNote = when {
                    usedOpticalFrames >= 5 -> if (notes.isBlank()) "Optical Lock ($usedOpticalFrames frames)" else "$notes • Optical Lock ($usedOpticalFrames frames)"
                    fellBackToSensors -> if (notes.isBlank()) "Sensor fallback (lock lost)" else "$notes • Sensor fallback"
                    else -> notes
                }
                val record = SightRecord(
                    userId = currentUserId,
                    fixId = targetFixId,
                    bodyId = body.id,
                    bodyName = body.displayName(prefs.almanacStandard),
                    limb = limb.code,
                    almanacStandard = prefs.almanacStandard.code,
                    observedAtEpochMs = midEpoch,
                    sextantAltDeg = correction.apparentAltDeg,
                    observedAltDeg = correction.observedAltDeg,
                    azimuthDeg = calibratedAzDeg,
                    phoneLat = if (phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg,
                    phoneLon = if (phoneLoc.available) phoneLoc.longitude else prefs.drLonDeg,
                    phoneLocationAvailable = phoneLoc.available,
                    ghaDeg = ephemeris.ghaDeg,
                    decDeg = ephemeris.decDeg,
                    dampingTauSec = prefs.dampingTauSec,
                    jitterArcMin = meanJitter,
                    includedInFix = true,
                    notes = autoNote
                )

                val saveResult = sightRepository.saveSight(record)
                if (saveResult.isSuccess) {
                    val fixSuffix = if (!targetFixLabel.isNullOrBlank()) " → $targetFixLabel" else ""
                    val modeTag = when {
                        usedOpticalFrames >= 5 -> " [Optical Lock $usedOpticalFrames]"
                        fellBackToSensors -> " [Sensor Fallback]"
                        else -> ""
                    }
                    _statusBanner.value = "Sight logged$fixSuffix$modeTag: ${record.bodyName} Ho ${AlmanacEngine.formatDegMin(record.observedAltDeg)} • Az ${String.format(Locale.US, "%05.1f°", record.azimuthDeg)}"
                } else {
                    _statusBanner.value = "Could not save sight: ${saveResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                }
            } finally {
                _burstCapture.value = BurstCaptureState()
            }
        }
    }

    /**
     * Saves a sight typed in by hand (like from a real brass sextant)
     * and adds it to your active Fix Session folder.
     */
    fun logManualSight(
        body: CelestialBody,
        limb: ObservedLimb,
        sextantAltDeg: Double,
        azimuthDeg: Double,
        notes: String,
        minutesAgo: Double = 0.0
    ) {
        viewModelScope.launch {
            val offsetMs = (minutesAgo.coerceIn(0.0, 1440.0) * 60_000.0).toLong()
            val sightEpochMs = (System.currentTimeMillis() - offsetMs).coerceAtLeast(1_000L)
            val prefs = settings.value
            val effectiveLimb = if (body.hasDiskLimb) limb else ObservedLimb.CENTER
            val phoneLoc = locationTracker.locationState.value
            val refLat = if (phoneLoc.available) phoneLoc.latitude else prefs.drLatDeg
            val ephemeris = AlmanacEngine.computeEphemeris(body, sightEpochMs, prefs.almanacStandard)
            val correction = AlmanacEngine.correctAltitude(
                sextantAltDeg = sextantAltDeg,
                limb = effectiveLimb,
                ephemeris = ephemeris,
                standard = prefs.almanacStandard,
                indexErrorArcMin = 0.0,
                heightOfEyeMeters = 0.0,
                artificialHorizon = true,
                temperatureCelsius = prefs.temperatureCelsius,
                pressureHpa = prefs.pressureHpa,
                observerLatDeg = refLat,
                observerElevationMeters = prefs.observerElevationMeters
            )
            val activeFix = activeFixState.value
            val record = SightRecord(
                userId = currentUserId,
                fixId = activeFix.selectedFixId,
                bodyId = body.id,
                bodyName = body.displayName(prefs.almanacStandard),
                limb = effectiveLimb.code,
                almanacStandard = prefs.almanacStandard.code,
                observedAtEpochMs = sightEpochMs,
                sextantAltDeg = correction.apparentAltDeg,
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
                val fixSuffix = activeFix.activeSession?.name?.let { " → $it" } ?: ""
                "Manual sight saved$fixSuffix: ${record.bodyName} Ho ${AlmanacEngine.formatDegMin(record.observedAltDeg)}"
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

    /**
     * Switches a saved sight to a different star or planet and re-does its Almanac
     * numbers and true height (Ho) at the exact moment you originally shot it.
     */
    fun reassignSightBody(
        sight: SightRecord,
        newBody: CelestialBody,
        newLimb: ObservedLimb
    ) {
        if (sight.id.isBlank()) return
        viewModelScope.launch {
            val prefs = settings.value
            val standard = AlmanacStandard.fromCode(sight.almanacStandard)
            val effectiveLimb = if (newBody.hasDiskLimb) newLimb else ObservedLimb.CENTER
            val ephemeris = AlmanacEngine.computeEphemeris(
                body = newBody,
                epochMs = sight.observedAtEpochMs,
                standard = standard
            )
            val correction = AlmanacEngine.correctAltitude(
                sextantAltDeg = sight.sextantAltDeg,
                limb = effectiveLimb,
                ephemeris = ephemeris,
                standard = standard,
                indexErrorArcMin = 0.0,
                heightOfEyeMeters = 0.0,
                artificialHorizon = true,
                temperatureCelsius = prefs.temperatureCelsius,
                pressureHpa = prefs.pressureHpa,
                observerLatDeg = if (sight.phoneLocationAvailable) sight.phoneLat else prefs.drLatDeg,
                observerElevationMeters = prefs.observerElevationMeters
            )
            val displayName = newBody.displayName(standard)
            val res = sightRepository.reassignSightBody(
                sightId = sight.id,
                bodyId = newBody.id,
                bodyName = displayName,
                limb = effectiveLimb.code,
                observedAltDeg = correction.observedAltDeg,
                ghaDeg = ephemeris.ghaDeg,
                decDeg = ephemeris.decDeg
            )
            _statusBanner.value = if (res.isSuccess) {
                "Reassigned sight to $displayName • Ho ${AlmanacEngine.formatDegMin(correction.observedAltDeg)}"
            } else {
                "Could not reassign body: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    /**
     * Saves hand-typed Nautical Almanac values (and optional new body name) onto a sight.
     * The saved clock time, location, Ha, Ho, and compass heading stay locked untouched.
     */
    fun updateSightManualAlmanac(
        sight: SightRecord,
        inputs: ManualAlmanacInputs,
        result: ManualAlmanacResult
    ) {
        if (sight.id.isBlank()) return
        viewModelScope.launch {
            val encoded = ManualAlmanacWorksheet.encode(inputs)
            val displayName = inputs.bodyName.trim().take(60).ifBlank { sight.bodyName }
            val res = sightRepository.updateSightManualAlmanac(
                sightId = sight.id,
                bodyId = inputs.bodyId,
                bodyName = displayName,
                limb = inputs.limb.code,
                ghaDeg = result.ghaTotalDeg,
                decDeg = result.decTotalDeg,
                manualAlmanac = encoded
            )
            _statusBanner.value = if (res.isSuccess) {
                "Saved Almanac data for $displayName • GHA ${
                    AlmanacEngine.formatDegMin(result.ghaTotalDeg)
                } • Doffset ${String.format(java.util.Locale.US, "%+.1f nm", result.dOffsetNm)}"
            } else {
                "Could not save Almanac form: ${res.exceptionOrNull()?.localizedMessage}"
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

    private data class FixSelectionInputs(
        val sessionsUi: FixSessionsUiState,
        val sightsUi: SightsUiState,
        val requestedFixId: String?,
        val unassignedMotion: UnassignedMotionParams
    )

    private companion object {
        const val TAG = "SextantVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
