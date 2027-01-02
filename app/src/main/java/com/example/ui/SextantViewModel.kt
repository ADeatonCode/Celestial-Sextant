package com.example.ui

import android.hardware.GeomagneticField
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.AltitudeCorrectionBreakdown
import com.example.almanac.BodyCategory
import com.example.almanac.CelestialBody
import com.example.almanac.EphemerisData
import com.example.almanac.ObservedLimb
import com.example.ui.components.ManualSightEntry
import com.example.diagnostics.DiagnosticLogger
import com.example.diagnostics.DiagnosticSightLog
import com.example.data.FixSessionRecord
import com.example.data.LocalOfflineSightStore
import com.example.data.SextantPreferencesRepository
import com.example.data.SextantSettings
import com.example.data.SightLogStore
import com.example.data.SightRecord
import com.example.data.SightRepository
import com.example.navigation.CelestialFixSolution
import com.example.navigation.CelestialFixSolver
import com.example.navigation.SextantAutomation
import com.example.navigation.ManualAlmanacInputs
import com.example.navigation.ManualAlmanacResult
import com.example.navigation.ManualAlmanacWorksheet
import com.example.navigation.ThreeBodyBiasFixSolution
import com.example.sensors.AbaReductionResult
import com.example.sensors.AbaShotResult
import com.example.sensors.AbaStep
import com.example.sensors.AlignMode
import com.example.sensors.AlignStarObservation
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.BurstEvaluationResult
import com.example.sensors.BurstImuSample
import com.example.sensors.DeviceCapabilityReport
import com.example.sensors.LifeboatAccuracyMath
import com.example.sensors.OneBodyAlignSolution
import com.example.sensors.OpticalLockState
import com.example.sensors.PhoneLocationState
import com.example.sensors.PhoneLocationTracker
import com.example.sensors.SeaStateProfile
import com.example.sensors.SensorTelemetry
import com.example.sensors.SextantSensorEngine
import com.example.sensors.SightConfidenceTier
import com.example.sensors.StillnessGateConfig
import com.example.sensors.ThreeStarAlignSolution
import com.example.sensors.ThreeStarAlignSolver
import com.example.sensors.TwoBodyAlignSolution
import com.example.ui.capture.BurstCaptureUseCase
import com.example.ui.capture.SightCaptureMath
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

// The "brain" of the app: glues together the sensors, GPS, Almanac math,
// phone settings, and cloud database so every screen stays automatically in sync.
class SextantViewModel(
    private val sightRepository: SightLogStore,
    private val preferencesRepository: SextantPreferencesRepository,
    private val sensorEngine: SextantSensorEngine,
    private val locationTracker: PhoneLocationTracker,
    private val currentUserId: String,
    val isOfflineMode: Boolean = false,
    private val offlineStore: LocalOfflineSightStore? = null,
    private val cloudSyncRepo: SightRepository? = null
) : ViewModel() {

    val pendingOfflineCounts: StateFlow<Pair<Int, Int>> = (
        if (!isOfflineMode && offlineStore != null) {
            offlineStore.pendingCountsFlow
        } else {
            kotlinx.coroutines.flow.flowOf(0 to 0)
        }
        ).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = 0 to 0
    )

    fun syncOfflineDataToCloud(silent: Boolean = false) {
        val local = offlineStore ?: return
        val cloud = cloudSyncRepo ?: return
        if (isOfflineMode) return
        viewModelScope.launch {
            val res = local.syncToCloud(cloud)
            if (silent && res.uploadedFixes == 0 && res.uploadedSights == 0) return@launch
            _statusBanner.value = when {
                res.uploadedFixes == 0 && res.uploadedSights == 0 && res.failedSights == 0 ->
                    if (silent) return@launch else "No offline data waiting to sync."
                res.failedSights > 0 ->
                    "Synced ${res.uploadedFixes} fix(es) & ${res.uploadedSights} sight(s); ${res.failedSights} left on device to retry."
                else ->
                    "Synced ${res.uploadedFixes} offline fix(es) & ${res.uploadedSights} sight(s) to Cloud."
            }
        }
    }

    private val _utcEpochMs = MutableStateFlow(System.currentTimeMillis())
    private val _selectedBody = MutableStateFlow(AlmanacEngine.catalog.first())
    private var hasAutoPickedInitialBody = false
    private val _selectedLimb = MutableStateFlow(ObservedLimb.CENTER)
    private val _micrometerTrimDeg = MutableStateFlow(0.0)
    private val _cameraVerticalFovDeg = MutableStateFlow(54.0)
    // Optical target locking is always active automatically whenever the camera sees a bright object.
    private val _opticalLockState = MutableStateFlow(OpticalLockState(enabled = true))
    private val _burstCapture = MutableStateFlow(BurstCaptureState())
    private val _autoSelectClosest = MutableStateFlow(true)
    private val _threeStarAlignPoints = MutableStateFlow<List<AlignStarObservation>>(emptyList())
    private val _lastOneBodySolution = MutableStateFlow<OneBodyAlignSolution?>(null)
    private val _lastTwoBodySolution = MutableStateFlow<TwoBodyAlignSolution?>(null)
    private val _lastThreeStarSolution = MutableStateFlow<ThreeStarAlignSolution?>(null)
    private val _abaState = MutableStateFlow(AbaSequenceUiState())
    private val _deviceCapabilities = MutableStateFlow(DeviceCapabilityReport())
    private val _unidentifiedFlashId = MutableStateFlow(0L)
    private val _pendingIdentifySight = MutableStateFlow<SightRecord?>(null)
    private val _statusBanner = MutableStateFlow<String?>(null)

    // null = auto-pick latest saved Fix Session (or "" unassigned if no sessions exist)
    private val _selectedFixId = MutableStateFlow<String?>(null)
    private val _unassignedMotion = MutableStateFlow(UnassignedMotionParams())
    private val burstCaptureUseCase = BurstCaptureUseCase(
        readOpticalLock = { _opticalLockState.value },
        readTelemetry = { sensorEngine.telemetry.value },
        readCurrentBurstSample = { sensorEngine.currentBurstSample() },
        readMicrometerTrimDeg = { _micrometerTrimDeg.value },
        onProgress = { _burstCapture.value = it }
    )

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

    private data class ExtraAlignState(
        val alignPoints: List<AlignStarObservation>,
        val lastOneBody: OneBodyAlignSolution?,
        val lastTwoBody: TwoBodyAlignSolution?,
        val lastSolution: ThreeStarAlignSolution?,
        val abaState: AbaSequenceUiState,
        val deviceCapabilities: DeviceCapabilityReport,
        val unidentifiedFlashId: Long,
        val pendingIdentifySight: SightRecord?
    )

    private val alignSolutionsFlow = combine(
        _lastOneBodySolution,
        _lastTwoBodySolution,
        _lastThreeStarSolution
    ) { one, two, three -> Triple(one, two, three) }

    private val identifyMetaFlow = combine(
        _unidentifiedFlashId,
        _pendingIdentifySight
    ) { flashId, pending -> flashId to pending }

    private val lifeboatMetaFlow = combine(
        _abaState,
        _deviceCapabilities,
        identifyMetaFlow
    ) { aba, caps, idMeta -> Triple(aba, caps, idMeta) }

    private val avgStateFlow = combine(
        _threeStarAlignPoints,
        alignSolutionsFlow,
        lifeboatMetaFlow
    ) { alignPts, sols, meta ->
        ExtraAlignState(
            alignPoints = alignPts,
            lastOneBody = sols.first,
            lastTwoBody = sols.second,
            lastSolution = sols.third,
            abaState = meta.first,
            deviceCapabilities = meta.second,
            unidentifiedFlashId = meta.third.first,
            pendingIdentifySight = meta.third.second
        )
    }

    private data class CameraCaptureState(
        val fovDeg: Double,
        val opticalLock: OpticalLockState,
        val burst: BurstCaptureState,
        val autoSelectClosest: Boolean,
        val alignPoints: List<AlignStarObservation>,
        val lastOneBodySolution: OneBodyAlignSolution?,
        val lastTwoBodySolution: TwoBodyAlignSolution?,
        val lastAlignSolution: ThreeStarAlignSolution?,
        val abaState: AbaSequenceUiState,
        val deviceCapabilities: DeviceCapabilityReport,
        val unidentifiedFlashId: Long,
        val pendingIdentifySight: SightRecord?,
        val banner: String?
    )

    private val cameraAndCapture = combine(
        _cameraVerticalFovDeg,
        _opticalLockState,
        _burstCapture,
        _autoSelectClosest,
        avgStateFlow,
        _statusBanner
    ) { args ->
        val extra = args[4] as ExtraAlignState
        CameraCaptureState(
            fovDeg = args[0] as Double,
            opticalLock = args[1] as OpticalLockState,
            burst = args[2] as BurstCaptureState,
            autoSelectClosest = args[3] as Boolean,
            alignPoints = extra.alignPoints,
            lastOneBodySolution = extra.lastOneBody,
            lastTwoBodySolution = extra.lastTwoBody,
            lastAlignSolution = extra.lastSolution,
            abaState = extra.abaState,
            deviceCapabilities = extra.deviceCapabilities,
            unidentifiedFlashId = extra.unidentifiedFlashId,
            pendingIdentifySight = extra.pendingIdentifySight,
            banner = args[5] as String?
        )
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
        val effectiveLimb = SextantAutomation.cameraLimbFromLock(inputs.body, optLock.chosenLimb)
            ?: if (inputs.body.hasDiskLimb) ObservedLimb.LOWER else ObservedLimb.CENTER
        val assumed = SextantAutomation.resolveAssumedPosition(
            phoneLoc = phoneLoc,
            typedLatDeg = inputs.prefs.drLatDeg,
            typedLonDeg = inputs.prefs.drLonDeg,
            typedPositionSet = inputs.prefs.assumedPositionSet
        )
        val hasAssumedPosition = assumed != null
        val refLat = assumed?.latDeg ?: 0.0
        val refLon = assumed?.lonDeg ?: 0.0
        val clock = SextantAutomation.resolveClockCorrection(phoneLoc, inputs.prefs.manualClockErrorSec)
        val elevationM = SextantAutomation.observerElevationMeters(phoneLoc)
        val livePrefs = inputs.prefs.copy(
            temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
            pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
            observerElevationMeters = elevationM,
            abaCaptureEnabled = true,
            abaFlipPoints = 3
        )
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
            DiagnosticLogger.noteDeclination(
                cachedDeclinationDeg,
                if (phoneLoc.available) "gps" else "saved"
            )
        }

        // Refresh the whole 64-body sky catalog only once a second (or if you move / change settings).
        val skyKey = SkyCacheKey(
            utcEpochMs = inputs.utc,
            latQuantized = (refLat * 10_000.0).toInt(),
            lonQuantized = (refLon * 10_000.0).toInt(),
            standard = livePrefs.almanacStandard,
            tempQuantized = (livePrefs.temperatureCelsius * 10.0).toInt(),
            pressQuantized = (livePrefs.pressureHpa * 10.0).toInt(),
            elevQuantized = (livePrefs.observerElevationMeters * 10.0).toInt(),
            selectedBodyId = inputs.body.id
        )
        val skySnapshot = if (!hasAssumedPosition) {
            CachedSkySnapshot(
                key = skyKey,
                selectedEphemeris = AlmanacEngine.computeEphemeris(
                    body = inputs.body,
                    epochMs = inputs.utc,
                    standard = livePrefs.almanacStandard
                ),
                predictedHcDeg = 0.0,
                predictedZnDeg = 0.0,
                visibleBodies = emptyList()
            )
        } else cachedSky?.takeIf { it.key == skyKey } ?: run {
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

        // On first load at night (when default Sun is below the horizon), auto-select the brightest
        // sightable object instead of leaving Shoot stuck on a set Sun.
        if (!hasAutoPickedInitialBody && skySnapshot.visibleBodies.isNotEmpty()) {
            hasAutoPickedInitialBody = true
            val currentHc = skySnapshot.visibleBodies.firstOrNull { it.id == inputs.body.id }?.hcDeg ?: -90.0
            if (currentHc <= 0.0) {
                val brightestRisen = skySnapshot.visibleBodies
                    .filter { it.hcDeg > 0.0 }
                    .minByOrNull { it.magnitude }
                if (brightestRisen != null) {
                    _selectedBody.value = AlmanacEngine.bodyById(brightestRisen.id)
                }
            }
        }

        val ephemeris = skySnapshot.selectedEphemeris
        val hsDeg = sensor.dampenedAltitudeDeg.coerceIn(-89.5, 90.0)
        val liveEffIeArcMin = inputs.prefs.effectiveIndexErrorForRollArcMin(
            skySnapshot.predictedZnDeg,
            sensor.trackingOpticalRollDeg
        )
        val correction = AlmanacEngine.correctAltitude(
            sextantAltDeg = hsDeg,
            limb = effectiveLimb,
            ephemeris = ephemeris,
            standard = inputs.prefs.almanacStandard,
            indexErrorArcMin = liveEffIeArcMin,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = livePrefs.temperatureCelsius,
            pressureHpa = livePrefs.pressureHpa,
            observerLatDeg = refLat,
            observerElevationMeters = livePrefs.observerElevationMeters
        )
        // Instantaneous unlagged fused altitude matches the samples recorded during sensor bursts.
        val fusedHsDeg = sensor.fusedAltitudeDeg.coerceIn(-89.5, 90.0)
        val fusedCorrection = AlmanacEngine.correctAltitude(
            sextantAltDeg = fusedHsDeg,
            limb = effectiveLimb,
            ephemeris = ephemeris,
            standard = inputs.prefs.almanacStandard,
            indexErrorArcMin = liveEffIeArcMin,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = livePrefs.temperatureCelsius,
            pressureHpa = livePrefs.pressureHpa,
            observerLatDeg = refLat,
            observerElevationMeters = livePrefs.observerElevationMeters
        )

        // Calibrated optical pointing (applies roll-projected Index Error, 3-star horizon tilt & AR compass bias)
        val trackingEffIeArcMin = inputs.prefs.effectiveIndexErrorForRollArcMin(
            BackCameraOrientationMath.normalizeAzimuth(sensor.trackingAzimuthDeg + inputs.prefs.azimuthBiasDeg),
            sensor.trackingOpticalRollDeg
        )
        val calibratedTrackingAltDeg = (
            sensor.trackingAltitudeDeg + trackingEffIeArcMin / 60.0
            ).coerceIn(-89.5, 89.5)
        val calibratedTrackingAzDeg = BackCameraOrientationMath.normalizeAzimuth(
            sensor.trackingAzimuthDeg + inputs.prefs.azimuthBiasDeg
        )
        val calibratedDampedAltDeg = correction.apparentAltDeg.coerceIn(-89.5, 89.5)
        val calibratedDampedAzDeg = BackCameraOrientationMath.normalizeAzimuth(
            sensor.azimuthDeg + inputs.prefs.azimuthBiasDeg
        )

        // Measure "Closest" using exact 3D great-circle spherical separation from the fast tracking pose
        // so the Closest chip always matches the star physically inside the center aiming ring, even near zenith.
        val skyOverlay = skySnapshot.visibleBodies.map { body ->
            val angDist = ThreeStarAlignSolver.sphericalSeparationDeg(
                alt1Deg = calibratedTrackingAltDeg,
                az1Deg = calibratedTrackingAzDeg,
                alt2Deg = body.apparentAltDeg,
                az2Deg = body.znDeg
            )
            body.copy(angularDistanceDeg = angDist)
        }

        val sunHc = skySnapshot.visibleBodies.firstOrNull { it.id == "SUN" }?.hcDeg
            ?: if (hasAssumedPosition) {
                val sunEp = AlmanacEngine.computeEphemeris(
                    AlmanacEngine.bodyById("SUN"),
                    inputs.utc,
                    livePrefs.almanacStandard
                )
                CelestialFixSolver.computeHcAndZn(refLat, refLon, sunEp.ghaDeg, sunEp.decDeg).second
            } else {
                null
            }
        val localHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val nightRed = SextantAutomation.nightVisionFromSunAltitude(sunHc, localHour)

        LiveSextantUiState(
            utcEpochMs = inputs.utc,
            selectedBody = inputs.body,
            selectedLimb = effectiveLimb,
            micrometerTrimDeg = 0.0,
            hasAssumedPosition = hasAssumedPosition,
            assumedLatDeg = refLat,
            assumedLonDeg = refLon,
            clockCorrectionMs = clock.correctionMs,
            clockCorrectionSource = clock.source,
            nightVisionRed = nightRed,
            cameraVerticalFovDeg = vFovDeg,
            calibratedTrackingAltDeg = calibratedTrackingAltDeg,
            calibratedTrackingAzimuthDeg = calibratedTrackingAzDeg,
            calibratedDampedAzimuthDeg = calibratedDampedAzDeg,
            settings = livePrefs.copy(nightVisionRed = nightRed),
            sensor = sensor,
            phoneLocation = phoneLoc,
            ephemeris = ephemeris,
            altitudeCorrection = correction,
            fusedAltitudeCorrection = fusedCorrection,
            predictedHcDeg = skySnapshot.predictedHcDeg,
            predictedZnDeg = skySnapshot.predictedZnDeg,
            skyOverlayBodies = skyOverlay,
            opticalLock = optLock,
            burstCapture = burst,
            autoSelectClosest = camState.autoSelectClosest,
            threeStarAlignPoints = camState.alignPoints,
            lastOneBodySolution = camState.lastOneBodySolution,
            lastTwoBodySolution = camState.lastTwoBodySolution,
            lastThreeStarSolution = camState.lastAlignSolution,
            abaState = camState.abaState,
            deviceCapabilities = camState.deviceCapabilities,
            unidentifiedFlashId = camState.unidentifiedFlashId,
            pendingIdentifySight = camState.pendingIdentifySight,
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

        val motion = SextantAutomation.resolveVesselMotion(
            phoneLoc = phoneLoc,
            manualRunning = activeSession?.runningFix ?: inputs.unassignedMotion.runningFix,
            manualSpeedKnots = activeSession?.speedKnots ?: inputs.unassignedMotion.speedKnots,
            manualCourseDeg = activeSession?.trueCourseDeg ?: inputs.unassignedMotion.trueCourseDeg
        )
        val runningFix = motion.runningFix
        val speedKnots = motion.speedKnots
        val trueCourseDeg = motion.trueCourseDeg
        val assumed = SextantAutomation.resolveAssumedPosition(
            phoneLoc = phoneLoc,
            typedLatDeg = activeSession?.assumedLatDeg ?: prefs.drLatDeg,
            typedLonDeg = activeSession?.assumedLonDeg ?: prefs.drLonDeg,
            typedPositionSet = phoneLoc.available ||
                (activeSession != null && !SextantAutomation.isLegacySanFranciscoDefault(
                    activeSession.assumedLatDeg,
                    activeSession.assumedLonDeg
                )) ||
                prefs.assumedPositionSet
        )
        val assumedLat = assumed?.latDeg ?: 0.0
        val assumedLon = assumed?.lonDeg ?: 0.0

        val includedSights = sightsInFix.filter { it.includedInFix }
        val solution = if (includedSights.isEmpty() || assumed == null) {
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

        val threeBodySolution = if (includedSights.size >= 3 && assumed != null) {
            CelestialFixSolver.solveThreeBodyFix(
                sights = includedSights,
                assumedLatDeg = assumedLat,
                assumedLonDeg = assumedLon
            )
        } else null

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
            fixSolution = solution,
            threeBodyBiasSolution = threeBodySolution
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
                DiagnosticLogger.writeCapabilityHeader(
                    report = _deviceCapabilities.value,
                    settings = prefs,
                    fovDeg = _cameraVerticalFovDeg.value,
                    trimDeg = _micrometerTrimDeg.value
                )
            }
        }
        // Tick the UTC clock 5 times a second so time reads crisp and live.
        viewModelScope.launch {
            while (true) {
                _utcEpochMs.value = nowUtcMs()
                val tel = sensorEngine.telemetry.value
                sensorEngine.setDampingTau(
                    SextantAutomation.dampingTauFromMotion(
                        isSlewing = tel.isSlewing,
                        accelNormMps2 = tel.accelNormMps2,
                        gyroNormRadPerSec = tel.gyroNormRadPerSec
                    )
                )
                delay(200L)
            }
        }
        // Signed-in sessions sync any leftover local logbook in the background.
        if (!isOfflineMode) {
            viewModelScope.launch {
                syncOfflineDataToCloud(silent = true)
            }
        }
    }

    private fun correctedFromSystem(systemMs: Long): Long {
        val loc = locationTracker.locationState.value
        val clock = SextantAutomation.resolveClockCorrection(loc, settings.value.manualClockErrorSec)
        return SextantAutomation.applyClockCorrection(systemMs, clock.correctionMs)
    }

    private fun nowUtcMs(): Long {
        val loc = locationTracker.locationState.value
        val clock = SextantAutomation.resolveClockCorrection(loc, settings.value.manualClockErrorSec)
        return SextantAutomation.applyClockCorrection(System.currentTimeMillis(), clock.correctionMs)
    }

    private fun requireAssumedPosition(): SextantAutomation.AssumedPosition? {
        val prefs = settings.value
        val loc = locationTracker.locationState.value
        val assumed = SextantAutomation.resolveAssumedPosition(
            phoneLoc = loc,
            typedLatDeg = prefs.drLatDeg,
            typedLonDeg = prefs.drLonDeg,
            typedPositionSet = prefs.assumedPositionSet
        )
        if (assumed == null) {
            _statusBanner.value = "Set an assumed position on Calibrate, or wait for GPS, before reducing a sight."
            DiagnosticLogger.logFallback("assumed_position", "No GPS and no typed assumed position")
        }
        return assumed
    }

    private fun limbDiagnosticExtra(): Map<String, Any?> {
        val lock = _opticalLockState.value
        return mapOf(
            "chosenLimb" to (lock.chosenLimb ?: "NONE"),
            "limbDetected" to lock.limbDetected,
            "edgeContrast" to lock.edgeContrast,
            "edgeResidualPx" to lock.edgeResidualPx,
            "diskRadiusPx" to lock.diskRadiusPx,
            "expectedSdPx" to lock.expectedSdPx,
            "limbRejectReason" to lock.limbRejectReason
        )
    }

    private fun liveStillnessConfig(): StillnessGateConfig {
        val tel = sensorEngine.telemetry.value
        val profile = SextantAutomation.selectSeaState(tel.accelNormMps2, tel.gyroNormRadPerSec)
        return StillnessGateConfig(
            burstSampleCount = profile.burstSampleCount,
            accelThresholdMps2 = profile.accelThresholdMps2,
            gyroThresholdRadPerSec = profile.gyroThresholdRadPerSec,
            minQuietSamples = 5,
            abaWindowSec = profile.minAbaWindowSec,
            burstDurationMs = profile.burstDurationMs
        )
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

    fun samplePoseAtTimestampNs(targetTimestampNs: Long) =
        sensorEngine.samplePoseAtTimestampNs(targetTimestampNs)

    fun currentBurstSample(): BurstImuSample = sensorEngine.currentBurstSample()

    fun setDeviceCapabilities(report: DeviceCapabilityReport) {
        _deviceCapabilities.value = report
        DiagnosticLogger.noteTimestampSource(report.camera.sensorTimestampSourceLabel)
        DiagnosticLogger.writeCapabilityHeader(
            report = report,
            settings = settings.value,
            fovDeg = _cameraVerticalFovDeg.value,
            trimDeg = _micrometerTrimDeg.value
        )
    }

    fun cancelAbaSequence() {
        val history = _abaState.value.recentDeltaFlipHistoryArcMin
        val pts = if (settings.value.abaFlipPoints == 2) 2 else 3
        _abaState.value = AbaSequenceUiState(
            targetPoints = pts,
            pendingRollPrompt = null,
            recentDeltaFlipHistoryArcMin = history
        )
        val label = if (pts == 2) "A–B 2-pt" else "A–B–A 3-pt"
        _statusBanner.value = "$label sequence reset. Ready for Shot A (upright 0°)."
    }

    /**
     * Closes the roll-flip instruction popup after Shot A (flip 180°) or Shot B (right upright).
     * When [autoDetected] is true, the phone already reached the target orientation.
     */
    fun dismissRollPrompt(autoDetected: Boolean = false) {
        val prompt = _abaState.value.pendingRollPrompt ?: return
        _abaState.value = _abaState.value.copy(pendingRollPrompt = null)
        if (autoDetected) {
            _statusBanner.value = when (prompt) {
                AbaStep.SHOT_B -> "180° flip detected — center target and tap Shoot B."
                AbaStep.SHOT_A_PRIME -> "Phone upright detected — center target and tap Shoot A'."
                AbaStep.SHOT_A -> _statusBanner.value
            }
        }
    }

    fun dismissAbaRejection() {
        _abaState.value = _abaState.value.copy(lastRejectionMessage = null)
    }

    fun dismissPendingIdentifySight() {
        _pendingIdentifySight.value = null
    }

    fun updateCameraVerticalFov(fovDeg: Double) {
        val clamped = fovDeg.coerceIn(20.0, 110.0)
        if (kotlin.math.abs(_cameraVerticalFovDeg.value - clamped) > 0.2) {
            _cameraVerticalFovDeg.value = clamped
            DiagnosticLogger.noteFov(clamped)
        }
    }

    fun selectBody(body: CelestialBody) {
        _autoSelectClosest.value = false
        _selectedBody.value = body
        _selectedLimb.value = ObservedLimb.CENTER
    }

    fun selectLimb(limb: ObservedLimb) {
        // Camera sights always reduce the Optical Lock centroid as CENTER.
        _selectedLimb.value = ObservedLimb.CENTER
    }

    fun setMicrometerTrim(trimDeg: Double) {
        _micrometerTrimDeg.value = 0.0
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
        // Night mode follows sun altitude automatically.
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
                        drLonDeg = assumedLonDeg.coerceIn(-180.0, 180.0),
                        assumedPositionSet = true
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
                        drLonDeg = assumedLonDeg.coerceIn(-180.0, 180.0),
                        assumedPositionSet = true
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
     * Unified alignment entry point for 1-Body, 2-Body, and 3-Body modes.
     * - 1-Body: trims IE while optionally keeping the saved N/E tilt plane, or resets tilt to 0.
     * - 2-Body: computes lunar-style S1↔S2 separation check; either verifies/trims against saved
     *   tilt or fits a 1D tilt along the S1↔S2 axis when separated >= 45°.
     * - 3-Body: fits full 360° (IE, tiltN, tiltE) plane + all 3 pairwise separation checks.
     */
    fun recordAlignPoint(
        body: CelestialBody,
        limb: ObservedLimb,
        mode: AlignMode = AlignMode.THREE_BODY,
        keepTilt: Boolean = true
    ) {
        if (_burstCapture.value.capturing) return
        if (requireAssumedPosition() == null) return
        val resolvedAlignLimb = SextantAutomation.cameraLimbFromLock(body, _opticalLockState.value.chosenLimb)
        if (body.hasDiskLimb && resolvedAlignLimb == null) {
            val msg = SextantAutomation.limbRejectMessage(body.id, _opticalLockState.value.limbRejectReason)
            _statusBanner.value = msg
            DiagnosticLogger.logFallback("limb_edge", msg)
            return
        }
        val effectiveLimb = resolvedAlignLimb ?: ObservedLimb.CENTER
        selectBody(body)
        selectLimb(effectiveLimb)

        viewModelScope.launch {
            val prefs = settings.value
            val phoneLoc = locationTracker.locationState.value
            val limbTag = if (body.hasDiskLimb) " (${effectiveLimb.label(prefs.almanacStandard)})" else ""
            val prior = _threeStarAlignPoints.value
            val currentPoints = if (prior.size >= 3) emptyList() else prior
            val nextCount = currentPoints.size + 1
            val autoMode = when (nextCount) {
                1 -> AlignMode.ONE_BODY
                2 -> AlignMode.TWO_BODY
                else -> AlignMode.THREE_BODY
            }
            val autoKeepTilt = autoMode != AlignMode.THREE_BODY
            val nextIdx = nextCount
            val labelPrefix = "Align $nextIdx"

            try {
                val sample = sampleAlignObservation(
                    body = body,
                    limb = effectiveLimb,
                    prefs = prefs,
                    phoneLoc = phoneLoc,
                    labelPrefix = "$labelPrefix: ${body.displayName(prefs.almanacStandard)}$limbTag"
                )
                val newObs = sample.observation
                val locTag = if (phoneLoc.available) {
                    String.format(Locale.US, "GPS ±%.0fm", phoneLoc.accuracyMeters)
                } else {
                    "DR fallback — check Lat/Lon!"
                }
                val lockTag = if (sample.usedOpticalFrames >= 4) " [Locked]" else ""

                when (autoMode) {
                    AlignMode.ONE_BODY -> {
                        val sol = ThreeStarAlignSolver.solveOneBody(
                            obs = newObs,
                            existingIeArcMin = prefs.indexErrorArcMin,
                            existingTiltNorthArcMin = prefs.tiltNorthArcMin,
                            existingTiltEastArcMin = prefs.tiltEastArcMin,
                            keepTilt = autoKeepTilt
                        )
                        _micrometerTrimDeg.value = 0.0
                        _threeStarAlignPoints.value = listOf(newObs)
                        _lastOneBodySolution.value = sol
                        _lastTwoBodySolution.value = null
                        _lastThreeStarSolution.value = null
                        preferencesRepository.updateSettings {
                            it.copy(
                                indexErrorArcMin = sol.indexErrorArcMin,
                                tiltNorthArcMin = sol.tiltNorthArcMin,
                                tiltEastArcMin = sol.tiltEastArcMin,
                                azimuthBiasDeg = sol.azimuthBiasDeg,
                                isOpticallyCalibrated = true
                            )
                        }
                        val tiltTag = if (sol.keptExistingTilt) " (tilt kept)" else ""
                        val hugeIeWarn = if (kotlin.math.abs(sol.indexErrorArcMin) > 120.0) " • CHECK TARGET" else ""
                        val largeArWarn = if (kotlin.math.abs(sol.azimuthBiasDeg) > 12.0) " • LARGE AR SHIFT" else ""
                        _statusBanner.value = String.format(
                            Locale.US,
                            "%s%s%s • IE %+.1f'%s • AR %+.1f° • %s%s%s",
                            newObs.bodyName,
                            limbTag,
                            lockTag,
                            sol.indexErrorArcMin,
                            tiltTag,
                            sol.azimuthBiasDeg,
                            locTag,
                            hugeIeWarn,
                            largeArWarn
                        )
                    }

                    AlignMode.TWO_BODY -> {
                        val updated = currentPoints + newObs
                        _threeStarAlignPoints.value = updated
                        _lastOneBodySolution.value = null
                        _lastThreeStarSolution.value = null
                        if (updated.size < 2) {
                            _lastTwoBodySolution.value = null
                            _statusBanner.value = String.format(
                                Locale.US,
                                "2-Body Align 1/2 (%s%s • res %+.1f') • %s",
                                newObs.bodyName,
                                lockTag,
                                newObs.residualIeArcMin,
                                locTag
                            )
                            return@launch
                        }
                        val sol = ThreeStarAlignSolver.solveTwoBodies(
                            observations = updated,
                            existingIeArcMin = prefs.indexErrorArcMin,
                            existingTiltNorthArcMin = prefs.tiltNorthArcMin,
                            existingTiltEastArcMin = prefs.tiltEastArcMin,
                            keepTilt = autoKeepTilt
                        )
                        _lastTwoBodySolution.value = sol
                        _micrometerTrimDeg.value = 0.0
                        preferencesRepository.updateSettings {
                            it.copy(
                                indexErrorArcMin = sol.indexErrorArcMin,
                                tiltNorthArcMin = sol.tiltNorthArcMin,
                                tiltEastArcMin = sol.tiltEastArcMin,
                                azimuthBiasDeg = sol.azimuthBiasDeg,
                                isOpticallyCalibrated = true
                            )
                        }
                        val largeArWarn = if (kotlin.math.abs(sol.azimuthBiasDeg) > 12.0) " • LARGE AR SHIFT" else ""
                        _statusBanner.value = String.format(
                            Locale.US,
                            "2-Body Align: IE %+.1f' • AR %+.1f° • S1↔S2 Δ%+.2f° • spread %.1f'%s",
                            sol.indexErrorArcMin,
                            sol.azimuthBiasDeg,
                            sol.pairCheck.errorDeg,
                            sol.residualSpreadArcMin,
                            largeArWarn
                        )
                    }

                    AlignMode.THREE_BODY -> {
                        val updated = currentPoints + newObs
                        _threeStarAlignPoints.value = updated
                        _lastOneBodySolution.value = null
                        _lastTwoBodySolution.value = null
                        if (updated.size < 3) {
                            _lastThreeStarSolution.value = null
                            val sepHint = if (updated.size == 2) {
                                val mSep = ThreeStarAlignSolver.sphericalSeparationDeg(
                                    updated[0].measuredAltDeg, updated[0].measuredAzDeg,
                                    updated[1].measuredAltDeg, updated[1].measuredAzDeg
                                )
                                val tSep = ThreeStarAlignSolver.sphericalSeparationDeg(
                                    updated[0].trueApparentAltDeg, updated[0].trueZnDeg,
                                    updated[1].trueApparentAltDeg, updated[1].trueZnDeg
                                )
                                String.format(Locale.US, " • S1↔S2 Δ%+.2f°", mSep - tSep)
                            } else ""
                            _statusBanner.value = String.format(
                                Locale.US,
                                "3-Body Align %d/3 (%s%s • res %+.1f')%s",
                                updated.size,
                                newObs.bodyName,
                                lockTag,
                                newObs.residualIeArcMin,
                                sepHint
                            )
                            return@launch
                        }
                        val solution = ThreeStarAlignSolver.solve(updated)
                        _lastThreeStarSolution.value = solution
                        _micrometerTrimDeg.value = 0.0
                        preferencesRepository.updateSettings {
                            it.copy(
                                indexErrorArcMin = solution.indexErrorArcMin,
                                tiltNorthArcMin = solution.tiltNorthArcMin,
                                tiltEastArcMin = solution.tiltEastArcMin,
                                azimuthBiasDeg = solution.azimuthBiasDeg,
                                isOpticallyCalibrated = true
                            )
                        }
                        val tiltSummary = if (solution.tiltPlaneSolved) {
                            String.format(Locale.US, "N%+.1f' E%+.1f'", solution.tiltNorthArcMin, solution.tiltEastArcMin)
                        } else {
                            "mean IE (low spread)"
                        }
                        val largeArWarn = if (kotlin.math.abs(solution.azimuthBiasDeg) > 12.0) " • LARGE AR SHIFT" else ""
                        _statusBanner.value = String.format(
                            Locale.US,
                            "3-Body Align: IE %+.1f' • AR %+.1f° • %s • max sep err %.2f°%s",
                            solution.indexErrorArcMin,
                            solution.azimuthBiasDeg,
                            tiltSummary,
                            solution.maxPairSeparationErrorDeg,
                            largeArWarn
                        )
                    }
                }
            } finally {
                _burstCapture.value = BurstCaptureState()
            }
        }
    }

    private data class SampledAlignResult(
        val observation: AlignStarObservation,
        val usedOpticalFrames: Int
    )

    private suspend fun sampleAlignObservation(
        body: CelestialBody,
        limb: ObservedLimb,
        prefs: SextantSettings,
        phoneLoc: PhoneLocationState,
        labelPrefix: String
    ): SampledAlignResult {
        val totalSamples = 10
        val altSamples = mutableListOf<Double>()
        val azDegSamples = mutableListOf<Double>()
        val startEpoch = System.currentTimeMillis()
        val useOpticalLock = _opticalLockState.value.enabled
        var usedOpticalFrames = 0

        _burstCapture.value = BurstCaptureState(
            capturing = true,
            progress = 0f,
            sampleCount = 0,
            label = "$labelPrefix…"
        )

        if (useOpticalLock) {
            val deadlineMs = startEpoch + 1800L
            var lastFrameTs = -1L
            while (altSamples.size < totalSamples && System.currentTimeMillis() < deadlineMs) {
                val nowMs = System.currentTimeMillis()
                val lock = _opticalLockState.value
                val isFresh = (nowMs - lock.timestampMs) in 0L..350L
                if (lock.enabled && lock.isLocked && isFresh && !lock.frameRejectedFastMotion && lock.confidence >= 0.2f && lock.timestampMs > lastFrameTs) {
                    lastFrameTs = lock.timestampMs
                    altSamples += lock.compensatedAltDeg.coerceIn(-89.5, 89.5)
                    azDegSamples += lock.compensatedAzDeg
                    usedOpticalFrames = altSamples.size
                    _burstCapture.value = BurstCaptureState(
                        capturing = true,
                        progress = usedOpticalFrames.toFloat() / totalSamples.toFloat(),
                        sampleCount = usedOpticalFrames,
                        label = "$labelPrefix (Locked)…"
                    )
                }
                delay(40L)
            }
        }

        if (usedOpticalFrames < 4) {
            altSamples.clear()
            azDegSamples.clear()
            usedOpticalFrames = 0
            for (i in 1..totalSamples) {
                val snap = sensorEngine.telemetry.value
                altSamples += (snap.fusedAltitudeDeg + _micrometerTrimDeg.value).coerceIn(-89.5, 89.5)
                azDegSamples += snap.fusedAzimuthDeg
                _burstCapture.value = BurstCaptureState(
                    capturing = true,
                    progress = i.toFloat() / totalSamples.toFloat(),
                    sampleCount = i,
                    label = "$labelPrefix…"
                )
                delay(100L)
            }
        }

        val midEpoch = correctedFromSystem((startEpoch + System.currentTimeMillis()) / 2L)
        // Align observation time uses the same chronometer correction as sights.
        val measuredHsDeg = trimmedMean(altSamples)
        val measuredUnbiasedAzDeg = trimmedCircularMeanDeg(azDegSamples)

        val assumedNow = SextantAutomation.resolveAssumedPosition(
            phoneLoc, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
        ) ?: error("Assumed position required before alignment")
        val refLat = assumedNow.latDeg
        val refLon = assumedNow.lonDeg

        val ephemeris = AlmanacEngine.computeEphemeris(body, midEpoch, prefs.almanacStandard)
        val (_, trueHcDeg, trueZnDeg) = CelestialFixSolver.computeHcAndZn(
            latDeg = refLat,
            lonDeg = refLon,
            ghaDeg = ephemeris.ghaDeg,
            decDeg = ephemeris.decDeg
        )
        val trueApparentAltDeg = AlmanacEngine.apparentSkyAltitudeDeg(
            hcDeg = trueHcDeg,
            ephemeris = ephemeris,
            standard = prefs.almanacStandard,
            temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
            pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
            observerLatDeg = refLat,
            observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
        )
        val residualIeArcMin = AlmanacEngine.solveIndexErrorForKnownTarget(
            measuredHsDeg = measuredHsDeg,
            trueHcDeg = trueHcDeg,
            limb = limb,
            ephemeris = ephemeris,
            standard = prefs.almanacStandard,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
            pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
            observerLatDeg = refLat,
            observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
        )

        return SampledAlignResult(
            observation = AlignStarObservation(
                bodyId = body.id,
                bodyName = body.displayName(prefs.almanacStandard),
                trueApparentAltDeg = trueApparentAltDeg,
                trueZnDeg = trueZnDeg,
                measuredAltDeg = measuredHsDeg,
                measuredAzDeg = measuredUnbiasedAzDeg,
                residualIeArcMin = residualIeArcMin
            ),
            usedOpticalFrames = usedOpticalFrames
        )
    }

    fun clearThreeStarAlign() {
        _threeStarAlignPoints.value = emptyList()
        _lastOneBodySolution.value = null
        _lastTwoBodySolution.value = null
        _lastThreeStarSolution.value = null
    }

    // Clears only the horizontal AR compass shift so you can fix a bad azimuth offset without losing IE or tilt.
    fun resetAzimuthBias() {
        viewModelScope.launch {
            preferencesRepository.updateSettings {
                it.copy(azimuthBiasDeg = 0.0)
            }
            _statusBanner.value = "AR compass shift cleared to 0.0° (IE and horizon tilt kept)."
        }
    }

    /**
     * One-tap compass fix: slides the AR star labels left or right so your chosen star
     * sits right on the center ring. It does NOT change your up-and-down height calibration.
     */
    fun snapArAzimuthToSelectedTarget() {
        val prefs = settings.value
        val body = _selectedBody.value
        val nowMs = System.currentTimeMillis()
        val phoneLoc = locationTracker.locationState.value
        val assumedNow = SextantAutomation.resolveAssumedPosition(
            phoneLoc, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
        ) ?: return
        val refLat = assumedNow.latDeg
        val refLon = assumedNow.lonDeg
        val eph = AlmanacEngine.computeEphemeris(body, nowMs, prefs.almanacStandard)
        val (_, _, trueZnDeg) = CelestialFixSolver.computeHcAndZn(
            latDeg = refLat,
            lonDeg = refLon,
            ghaDeg = eph.ghaDeg,
            decDeg = eph.decDeg
        )
        val opt = _opticalLockState.value
        val opticalFresh = opt.enabled && opt.isLocked &&
            (nowMs - opt.timestampMs) in 0L..SightCaptureMath.MAX_OPTICAL_LOCK_AGE_MS
        val rawAzDeg = if (opticalFresh) opt.compensatedAzDeg else sensorEngine.telemetry.value.fusedAzimuthDeg
        val newBiasDeg = BackCameraOrientationMath.wrapSignedDegrees(trueZnDeg - rawAzDeg)
        val bodyLabel = body.displayName(prefs.almanacStandard)
        viewModelScope.launch {
            preferencesRepository.updateSettings {
                it.copy(azimuthBiasDeg = newBiasDeg.coerceIn(-180.0, 180.0))
            }
            _statusBanner.value = String.format(
                Locale.US,
                "AR snapped to %s (shift %+.1f°). Neighboring stars should line up now.",
                bodyLabel,
                newBiasDeg
            )
        }
    }

    /**
     * Switches between Calm, Swell, and Rough shake limits without throwing away Shot A,
     * so you can retry Shot B right away if your hands were shaking a little.
     */
    fun applySeaStateProfile(profile: SeaStateProfile) {
        viewModelScope.launch {
            preferencesRepository.updateSettings { cur ->
                cur.copy(
                    seaStateProfile = profile,
                    burstSampleCount = profile.burstSampleCount,
                    burstDurationMs = profile.burstDurationMs,
                    stillnessAccelThresholdMps2 = profile.accelThresholdMps2,
                    stillnessGyroThresholdRadPerSec = profile.gyroThresholdRadPerSec,
                    abaWindowSec = maxOf(cur.abaWindowSec, profile.minAbaWindowSec)
                )
            }
            _abaState.value = _abaState.value.copy(lastRejectionMessage = null)
            _statusBanner.value = "${profile.displayName} preset active — ready to shoot ${_abaState.value.nextStep.shortLabel}."
        }
    }

    fun resetOpticalCalibration() {
        _micrometerTrimDeg.value = 0.0
        _threeStarAlignPoints.value = emptyList()
        _lastOneBodySolution.value = null
        _lastTwoBodySolution.value = null
        _lastThreeStarSolution.value = null
        viewModelScope.launch {
            preferencesRepository.updateSettings {
                it.copy(
                    indexErrorArcMin = 0.0,
                    tiltNorthArcMin = 0.0,
                    tiltEastArcMin = 0.0,
                    azimuthBiasDeg = 0.0,
                    isOpticallyCalibrated = false
                )
            }
            _statusBanner.value = "Optical calibration reset (IE 0.0' • Tilt 0.0' • AR 0.0°)."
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

    // Always keep optical lock enabled automatically: bring the target into the reticle and tap Shoot.
    fun onOpticalLockFrame(frame: OpticalLockState) {
        _opticalLockState.value = frame.copy(enabled = true)
    }

    /**
     * Turns live "Closest" mode ON or OFF without locking onto a specific star.
     * While ON, whichever body sits closest inside the aiming ring at the moment
     * you press Shoot is the one that gets sighted.
     */
    fun toggleAutoSelectClosest() {
        enableClosestProposal()
    }

    fun enableClosestProposal() {
        if (_burstCapture.value.capturing) return
        _autoSelectClosest.value = true
        _statusBanner.value = "Nearest body in the reticle will be sighted. Pick a body to override."
    }

    /**
     * Captures either the chosen target, or (when Closest mode is ON) whichever
     * body is nearest inside the aiming ring right when the button is triggered.
     * Keeps Closest mode ON after the shot so you can keep moving to the next star.
     */
    fun captureActiveTarget(
        zoomRatio: Float,
        triggeredClosestId: String? = null,
        ringRadiusDeg: Double? = null
    ) {
        if (_burstCapture.value.capturing) return
        if (requireAssumedPosition() == null) return
        val prefs = settings.value

        // Capture is always 3-point A–B–A. Keep Shot A's target if a bracket is underway.
        if (_abaState.value.inProgress) {
            val lockedIsUnid = _abaState.value.isUnidentified
            val lockedBody = if (lockedIsUnid) null else _abaState.value.lockedBodyId?.let { AlmanacEngine.bodyById(it) }
            if (lockedIsUnid) {
                _unidentifiedFlashId.value = _unidentifiedFlashId.value + 1L
            }
            captureAbaStep(overrideBody = lockedBody, isUnidentified = lockedIsUnid)
            return
        }

        var isUnidentified = false
        val targetBody: CelestialBody? = if (!_autoSelectClosest.value) {
            _selectedBody.value
        } else if (!triggeredClosestId.isNullOrBlank()) {
            AlmanacEngine.bodyById(triggeredClosestId)
        } else {
            val hudRadiusDeg = ringRadiusDeg
                ?: ((liveState.value.cameraVerticalFovDeg * CLOSEST_RING_FOV_FRACTION) / zoomRatio.coerceIn(1f, 12f))
            val bodies = liveState.value.skyOverlayBodies
            val closestInCircle = bodies
                .filter { it.angularDistanceDeg <= hudRadiusDeg }
                .minByOrNull { it.angularDistanceDeg }
            if (closestInCircle != null) {
                AlmanacEngine.bodyById(closestInCircle.id)
            } else {
                // Allow sighting any object in the viewfinder even when missing from the Closest list.
                isUnidentified = true
                _unidentifiedFlashId.value = _unidentifiedFlashId.value + 1L
                _statusBanner.value = "Object must be manually identified after sighting."
                null
            }
        }

        captureAbaStep(overrideBody = targetBody, isUnidentified = isUnidentified)
    }

    /**
     * Executes one stillness-gated burst shot of the A–B–A (0° -> 180° -> 0°) roll-flip bracket.
     * - Shot A locks the celestial body, limb, and UTC start time.
     * - Shot B requires the phone rolled ~180° around the camera optical axis.
     * - Shot A' completes the bracket, checks the configurable window (default 60s),
     *   cancels perpendicular accelerometer & boresight bias, scores HIGH/MEDIUM/LOW,
     *   and saves the complete diagnostic record to Firestore.
     */
    fun captureAbaStep(
        overrideBody: CelestialBody? = null,
        isUnidentified: Boolean = false
    ) {
        if (_burstCapture.value.capturing) return
        if (requireAssumedPosition() == null) return
        val prefs = settings.value
        val curAba = _abaState.value
        val nowMs = nowUtcMs()
        val configPreview = liveStillnessConfig()

        // If an in-progress bracket expired past the configured window, restart cleanly at Shot A.
        val windowExpired = curAba.inProgress &&
            curAba.startedAtEpochMs > 0L &&
            (nowMs - curAba.startedAtEpochMs) > configPreview.abaWindowSec * 1000L
        val effectiveAba = if (windowExpired) {
            AbaSequenceUiState(recentDeltaFlipHistoryArcMin = curAba.recentDeltaFlipHistoryArcMin)
        } else {
            curAba
        }
        if (windowExpired) {
            _abaState.value = effectiveAba
            _statusBanner.value = "Previous A–B–A exceeded ${configPreview.abaWindowSec}s window — restarting at Shot A."
        }

        val step = effectiveAba.nextStep
        val stepIsUnidentified = if (step == AbaStep.SHOT_A) {
            isUnidentified
        } else {
            effectiveAba.isUnidentified || isUnidentified
        }
        val lockedBody = if (step == AbaStep.SHOT_A) {
            overrideBody ?: _selectedBody.value
        } else {
            effectiveAba.lockedBodyId?.takeIf { !stepIsUnidentified }?.let { AlmanacEngine.bodyById(it) }
                ?: overrideBody ?: _selectedBody.value
        }
        val resolvedLimb = if (stepIsUnidentified || !lockedBody.hasDiskLimb) {
            ObservedLimb.CENTER
        } else {
            SextantAutomation.cameraLimbFromLock(lockedBody, _opticalLockState.value.chosenLimb)
        }
        if (!stepIsUnidentified && lockedBody.hasDiskLimb && resolvedLimb == null) {
            val msg = SextantAutomation.limbRejectMessage(lockedBody.id, _opticalLockState.value.limbRejectReason)
            _abaState.value = effectiveAba.copy(lastRejectionMessage = msg)
            _statusBanner.value = msg
            DiagnosticLogger.logFallback("limb_edge", msg)
            return
        }
        if (step != AbaStep.SHOT_A && effectiveAba.lockedLimb != null && resolvedLimb != null &&
            lockedBody.hasDiskLimb && resolvedLimb != effectiveAba.lockedLimb
        ) {
            val msg = "A–B–A limb changed: keep the same ${effectiveAba.lockedLimb.code} limb"
            _abaState.value = effectiveAba.copy(lastRejectionMessage = msg)
            _statusBanner.value = msg
            DiagnosticLogger.logFallback("limb_edge", msg)
            return
        }
        val lockedLimb = if (step != AbaStep.SHOT_A && effectiveAba.lockedLimb != null) {
            effectiveAba.lockedLimb
        } else {
            resolvedLimb ?: ObservedLimb.CENTER
        }
        val config = liveStillnessConfig()

        // Check optical-axis roll alignment before starting the burst (scaled for high altitudes).
        val telemetryNow = sensorEngine.telemetry.value
        val liveRollDeg = telemetryNow.opticalRollDeg
        val liveAltDeg = telemetryNow.fusedAltitudeDeg
        val effRollTol = LifeboatAccuracyMath.effectiveRollToleranceDeg(liveAltDeg, config.rollToleranceDeg)
        if (!LifeboatAccuracyMath.isRollAligned(liveRollDeg, step, config.rollToleranceDeg, liveAltDeg)) {
            val err = LifeboatAccuracyMath.rollErrorFromTargetDeg(liveRollDeg, step.targetRollDeg)
            val msg = String.format(
                Locale.US,
                "%s: roll is %+.0f° (need ~%.0f° ±%.0f°). Rotate phone around the lens axis.",
                step.promptLabel,
                liveRollDeg,
                step.targetRollDeg,
                effRollTol
            )
            _abaState.value = effectiveAba.copy(lastRejectionMessage = msg)
            _statusBanner.value = msg + String.format(Locale.US, " (off by %+.0f°)", err)
            return
        }

        val activeFix = activeFixState.value
        val targetFixId = activeFix.selectedFixId
        val targetFixLabel = activeFix.activeSession?.name ?: "Default Fix"
        val bodyIdToSave = if (stepIsUnidentified) UNIDENTIFIED_BODY_ID else lockedBody.id
        val bodyLabel = if (stepIsUnidentified) UNIDENTIFIED_BODY_NAME else lockedBody.displayName(prefs.almanacStandard)
        val activeTargetPoints = 3

        viewModelScope.launch {
            _abaState.value = effectiveAba.copy(lastRejectionMessage = null)
            val totalReadings = config.recommendedReadingCount
            _burstCapture.value = BurstCaptureState(
                capturing = true,
                progress = 0f,
                sampleCount = 0,
                label = "${step.shortLabel} 1/$totalReadings: $bodyLabel (0/${config.burstSampleCount})…"
            )
            try {
                val startEpoch = System.currentTimeMillis()
                val eval = runThreeReadingStillnessBurst(
                    config = config,
                    labelPrefix = "${step.shortLabel}: $bodyLabel",
                    readingCount = totalReadings
                )
                val midUtcEpochMs = correctedFromSystem((startEpoch + System.currentTimeMillis()) / 2L)
                val clock = SextantAutomation.resolveClockCorrection(
                    locationTracker.locationState.value,
                    prefs.manualClockErrorSec
                )
                DiagnosticLogger.logEvent(
                    "clock_correction",
                    "source=${clock.source} correctionMs=${clock.correctionMs} sightUtc=$midUtcEpochMs"
                )
                DiagnosticLogger.logBurst(
                    label = "${step.shortLabel}: $bodyLabel",
                    samples = burstCaptureUseCase.lastBurstSamples,
                    config = config,
                    passed = eval.passed,
                    sigmaArcMin = eval.sigmaArcMin
                )
                DiagnosticLogger.logTiming("aba_${step.shortLabel}_burst", System.currentTimeMillis() - startEpoch)

                if (!eval.passed) {
                    val reason = eval.failureReason ?: "Stillness gate failed — hold steady and re-shoot ${step.shortLabel}."
                    DiagnosticLogger.logFallback(
                        if (reason.contains("limb", ignoreCase = true)) "limb_edge" else "stillness_gate",
                        reason
                    )
                    _abaState.value = _abaState.value.copy(lastRejectionMessage = reason)
                    _statusBanner.value = "Re-shoot ${step.shortLabel}: $reason"
                    return@launch
                }
                if (!stepIsUnidentified && lockedBody.hasDiskLimb) {
                    val afterLimb = SextantAutomation.cameraLimbFromLock(lockedBody, _opticalLockState.value.chosenLimb)
                    if (afterLimb == null || afterLimb != lockedLimb) {
                        val msg = SextantAutomation.limbRejectMessage(lockedBody.id, _opticalLockState.value.limbRejectReason)
                        DiagnosticLogger.logFallback("limb_edge", msg)
                        _abaState.value = _abaState.value.copy(lastRejectionMessage = msg)
                        _statusBanner.value = "Re-shoot ${step.shortLabel}: $msg"
                        return@launch
                    }
                }

                val shot = AbaShotResult(
                    step = step,
                    bodyId = bodyIdToSave,
                    limbCode = lockedLimb.code,
                    utcEpochMs = midUtcEpochMs,
                    monotonicTimestampNs = eval.medianTimestampNs,
                    thetaDeg = eval.meanAltitudeDeg,
                    azimuthDeg = eval.meanAzimuthDeg,
                    opticalRollDeg = eval.meanOpticalRollDeg,
                    sigmaArcMin = eval.sigmaArcMin,
                    quietSamples = eval.quietSamples,
                    totalSamples = eval.totalSamples,
                    usedOpticalFrames = eval.usedOpticalFrames,
                    passedStillness = eval.passed
                )

                when (step) {
                    AbaStep.SHOT_A -> {
                        _abaState.value = effectiveAba.copy(
                            nextStep = AbaStep.SHOT_B,
                            targetPoints = activeTargetPoints,
                            lockedBodyId = bodyIdToSave,
                            lockedBodyName = bodyLabel,
                            lockedLimb = lockedLimb,
                            shotA = shot,
                            shotB = null,
                            startedAtEpochMs = midUtcEpochMs,
                            lastRejectionMessage = null,
                            pendingRollPrompt = AbaStep.SHOT_B,
                            isUnidentified = stepIsUnidentified
                        )
                        val nextHint = if (activeTargetPoints == 2) {
                            "Flip 180° for Shot B to average & log to $targetFixLabel."
                        } else {
                            "Flip 180° around lens for Shot B (2 of 3)."
                        }
                        _statusBanner.value = String.format(
                            Locale.US,
                            "Shot A 3× avg OK (%.2f° • σ %.1f' • spread %.1f' • %d/%d quiet). %s",
                            shot.thetaDeg,
                            shot.sigmaArcMin,
                            eval.spreadArcMin,
                            shot.quietSamples,
                            shot.totalSamples,
                            nextHint
                        )
                    }

                    AbaStep.SHOT_B -> {
                        val shotA = effectiveAba.shotA
                        if (activeTargetPoints == 2 && shotA != null) {
                            // 2-point A–B flip complete: average A & B and log straight into the selected fix.
                            val abReduction = LifeboatAccuracyMath.reduceAbSequence(
                                shotA = shotA,
                                shotB = shot,
                                windowSec = liveStillnessConfig().abaWindowSec,
                                recentDeltaFlipArcMinHistory = effectiveAba.recentDeltaFlipHistoryArcMin
                            )
                            val phoneLoc = locationTracker.locationState.value
                            val assumedNow = SextantAutomation.resolveAssumedPosition(
                                phoneLoc, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
                            ) ?: return@launch
                            val refLat = assumedNow.latDeg
                            val refLon = assumedNow.lonDeg
                            val record = if (stepIsUnidentified) {
                                val avgAz = BackCameraOrientationMath.normalizeAzimuth(
                                    trimmedCircularMeanDeg(listOf(shotA.azimuthDeg, shot.azimuthDeg), trimFraction = 0.0) +
                                        prefs.azimuthBiasDeg
                                )
                                val altClamped = abReduction.thetaMidDeg.coerceIn(-10.0, 95.0)
                                val autoNote = String.format(
                                    Locale.US,
                                    "NEEDS ID • A–B 2-pt (3×/flip) %s • θA %.2f° θB %.2f° • Δflip %+.1f' • σ %.1f'",
                                    abReduction.confidenceTier.code,
                                    shotA.thetaDeg,
                                    shot.thetaDeg,
                                    abReduction.deltaFlipArcMin,
                                    abReduction.combinedSigmaArcMin
                                )
                                SightRecord(
                                    userId = currentUserId,
                                    fixId = targetFixId,
                                    bodyId = UNIDENTIFIED_BODY_ID,
                                    bodyName = UNIDENTIFIED_BODY_NAME,
                                    limb = ObservedLimb.CENTER.code,
                                    almanacStandard = prefs.almanacStandard.code,
                                    observedAtEpochMs = abReduction.tMidEpochMs,
                                    sextantAltDeg = altClamped,
                                    observedAltDeg = altClamped,
                                    azimuthDeg = avgAz,
                                    phoneLat = refLat,
                                    phoneLon = refLon,
                                    phoneLocationAvailable = phoneLoc.available,
                                    ghaDeg = 0.0,
                                    decDeg = 0.0,
                                    dampingTauSec = prefs.dampingTauSec,
                                    jitterArcMin = abReduction.combinedSigmaArcMin,
                                    includedInFix = false,
                                    notes = autoNote.take(200),
                                    captureMode = "ABA",
                                    confidenceTier = abReduction.confidenceTier.code,
                                    thetaADeg = shotA.thetaDeg,
                                    thetaBDeg = shot.thetaDeg,
                                    thetaAPrimeDeg = null,
                                    deltaFlipArcMin = abReduction.deltaFlipArcMin,
                                    driftAAArcMin = null,
                                    sigmaArcMin = abReduction.combinedSigmaArcMin,
                                    quietSamples = abReduction.totalQuietSamples,
                                    tMidEpochMs = abReduction.tMidEpochMs
                                )
                            } else {
                                val ephemeris = AlmanacEngine.computeEphemeris(lockedBody, abReduction.tMidEpochMs, prefs.almanacStandard)
                                val (_, _, calcZnDeg) = CelestialFixSolver.computeHcAndZn(
                                    latDeg = refLat,
                                    lonDeg = refLon,
                                    ghaDeg = ephemeris.ghaDeg,
                                    decDeg = ephemeris.decDeg
                                )
                                val correction = AlmanacEngine.correctAltitude(
                                    sextantAltDeg = abReduction.thetaMidDeg,
                                    limb = lockedLimb,
                                    ephemeris = ephemeris,
                                    standard = prefs.almanacStandard,
                                    indexErrorArcMin = prefs.effectiveIndexErrorArcMin(calcZnDeg),
                                    heightOfEyeMeters = 0.0,
                                    artificialHorizon = true,
                                    temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                                    pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                                    observerLatDeg = refLat,
                                    observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
                                )
                                val autoNote = String.format(
                                    Locale.US,
                                    "A–B 2-pt (3×/flip) %s • θA %.2f° θB %.2f° • Δflip %+.1f' • σ %.1f' • %s",
                                    abReduction.confidenceTier.code,
                                    shotA.thetaDeg,
                                    shot.thetaDeg,
                                    abReduction.deltaFlipArcMin,
                                    abReduction.combinedSigmaArcMin,
                                    abReduction.qualityReason
                                )
                                SightRecord(
                                    userId = currentUserId,
                                    fixId = targetFixId,
                                    bodyId = lockedBody.id,
                                    bodyName = bodyLabel,
                                    limb = lockedLimb.code,
                                    almanacStandard = prefs.almanacStandard.code,
                                    observedAtEpochMs = abReduction.tMidEpochMs,
                                    sextantAltDeg = correction.apparentAltDeg,
                                    observedAltDeg = correction.observedAltDeg,
                                    azimuthDeg = calcZnDeg,
                                    phoneLat = refLat,
                                    phoneLon = refLon,
                                    phoneLocationAvailable = phoneLoc.available,
                                    ghaDeg = ephemeris.ghaDeg,
                                    decDeg = ephemeris.decDeg,
                                    dampingTauSec = prefs.dampingTauSec,
                                    jitterArcMin = abReduction.combinedSigmaArcMin,
                                    includedInFix = true,
                                    notes = autoNote.take(200),
                                    captureMode = "ABA",
                                    confidenceTier = abReduction.confidenceTier.code,
                                    thetaADeg = shotA.thetaDeg,
                                    thetaBDeg = shot.thetaDeg,
                                    thetaAPrimeDeg = null,
                                    deltaFlipArcMin = abReduction.deltaFlipArcMin,
                                    driftAAArcMin = null,
                                    sigmaArcMin = abReduction.combinedSigmaArcMin,
                                    quietSamples = abReduction.totalQuietSamples,
                                    tMidEpochMs = abReduction.tMidEpochMs
                                )
                            }
                            val hcAb = if (stepIsUnidentified) null else {
                                DiagnosticSightLog.hcZn(refLat, refLon, record.ghaDeg, record.decDeg).first
                            }
                            DiagnosticSightLog.logSight(
                                record = record,
                                settings = prefs,
                                rawHsDeg = abReduction.thetaMidDeg,
                                trimDeg = _micrometerTrimDeg.value,
                                correction = if (stepIsUnidentified) null else AlmanacEngine.correctAltitude(
                                    sextantAltDeg = abReduction.thetaMidDeg,
                                    limb = lockedLimb,
                                    ephemeris = AlmanacEngine.computeEphemeris(lockedBody, abReduction.tMidEpochMs, prefs.almanacStandard),
                                    standard = prefs.almanacStandard,
                                    indexErrorArcMin = prefs.effectiveIndexErrorArcMin(record.azimuthDeg),
                                    heightOfEyeMeters = 0.0,
                                    artificialHorizon = true,
                                    temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                                    pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                                    observerLatDeg = refLat,
                                    observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
                                ),
                                hcDeg = hcAb,
                                znDeg = record.azimuthDeg,
                                utcSource = "system_clock",
                                gpsAvailable = phoneLoc.available,
                                burstSamples = burstCaptureUseCase.lastBurstSamples,
                                stillness = config,
                                extra = mapOf(
                                    "abaPoints" to 2,
                                    "shotA" to shotA.thetaDeg,
                                    "shotB" to shot.thetaDeg
                                )
                            )
                            val saveResult = sightRepository.saveSightWithStatus(record)
                            val nextHistory = (effectiveAba.recentDeltaFlipHistoryArcMin + abReduction.deltaFlipArcMin).takeLast(8)
                            _abaState.value = AbaSequenceUiState(
                                targetPoints = 2,
                                recentDeltaFlipHistoryArcMin = nextHistory
                            )
                            if (saveResult.isSuccess) {
                                val savedId = saveResult.getOrNull()?.id.orEmpty()
                                val syncSuffix = when {
                                    isOfflineMode -> " (saved locally)"
                                    saveResult.getOrNull()?.syncedToServer == false -> " (queued offline)"
                                    else -> ""
                                }
                                if (stepIsUnidentified) {
                                    _pendingIdentifySight.value = record.copy(id = savedId)
                                    _statusBanner.value = "Unidentified A–B sight saved$syncSuffix — select the object you sighted."
                                } else {
                                    _statusBanner.value = String.format(
                                        Locale.US,
                                        "[%s] A–B 2-pt logged to %s%s: %s Ho %s • σ %.1f' • Δflip %+.1f'",
                                        abReduction.confidenceTier.displayLabel,
                                        targetFixLabel,
                                        syncSuffix,
                                        bodyLabel,
                                        AlmanacEngine.formatDegMin(record.observedAltDeg),
                                        abReduction.combinedSigmaArcMin,
                                        abReduction.deltaFlipArcMin
                                    )
                                }
                            } else {
                                _statusBanner.value = "Could not save A–B sight: ${saveResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                            }
                        } else {
                            _abaState.value = effectiveAba.copy(
                                nextStep = AbaStep.SHOT_A_PRIME,
                                shotB = shot,
                                lastRejectionMessage = null,
                                pendingRollPrompt = AbaStep.SHOT_A_PRIME
                            )
                            val flipHint = if (shotA != null) {
                                String.format(Locale.US, " • Δflip %+.1f'", (shotA.thetaDeg - shot.thetaDeg) * 30.0)
                            } else ""
                            _statusBanner.value = String.format(
                                Locale.US,
                                "Shot B 3× avg OK (%.2f° • σ %.1f' • spread %.1f'%s). Return upright (0°) for Shot A' to log to %s.",
                                shot.thetaDeg,
                                shot.sigmaArcMin,
                                eval.spreadArcMin,
                                flipHint,
                                targetFixLabel
                            )
                        }
                    }

                    AbaStep.SHOT_A_PRIME -> {
                        val shotA = effectiveAba.shotA ?: return@launch
                        val shotB = effectiveAba.shotB ?: return@launch
                        val reduction = LifeboatAccuracyMath.reduceAbaSequence(
                            shotA = shotA,
                            shotB = shotB,
                            shotAPrime = shot,
                            windowSec = prefs.abaWindowSec,
                            recentDeltaFlipArcMinHistory = effectiveAba.recentDeltaFlipHistoryArcMin
                        )
                        val phoneLoc = locationTracker.locationState.value
                        val assumedNow = SextantAutomation.resolveAssumedPosition(
                            phoneLoc, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
                        ) ?: return@launch
                        val refLat = assumedNow.latDeg
                        val refLon = assumedNow.lonDeg
                        val record = if (stepIsUnidentified) {
                            val avgAz = BackCameraOrientationMath.normalizeAzimuth(
                                trimmedCircularMeanDeg(
                                    listOf(shotA.azimuthDeg, shotB.azimuthDeg, shot.azimuthDeg),
                                    trimFraction = 0.0
                                ) + prefs.azimuthBiasDeg
                            )
                            val altClamped = reduction.thetaMidDeg.coerceIn(-10.0, 95.0)
                            val autoNote = String.format(
                                Locale.US,
                                "NEEDS ID • A–B–A (3×/flip) %s • θA %.2f° θB %.2f° θA' %.2f° • Δflip %+.1f' • drift %+.1f'",
                                reduction.confidenceTier.code,
                                shotA.thetaDeg,
                                shotB.thetaDeg,
                                shot.thetaDeg,
                                reduction.deltaFlipArcMin,
                                reduction.driftAAArcMin
                            )
                            SightRecord(
                                userId = currentUserId,
                                fixId = targetFixId,
                                bodyId = UNIDENTIFIED_BODY_ID,
                                bodyName = UNIDENTIFIED_BODY_NAME,
                                limb = ObservedLimb.CENTER.code,
                                almanacStandard = prefs.almanacStandard.code,
                                observedAtEpochMs = reduction.tMidEpochMs,
                                sextantAltDeg = altClamped,
                                observedAltDeg = altClamped,
                                azimuthDeg = avgAz,
                                phoneLat = refLat,
                                phoneLon = refLon,
                                phoneLocationAvailable = phoneLoc.available,
                                ghaDeg = 0.0,
                                decDeg = 0.0,
                                dampingTauSec = prefs.dampingTauSec,
                                jitterArcMin = reduction.combinedSigmaArcMin,
                                includedInFix = false,
                                notes = autoNote.take(200),
                                captureMode = "ABA",
                                confidenceTier = reduction.confidenceTier.code,
                                thetaADeg = shotA.thetaDeg,
                                thetaBDeg = shotB.thetaDeg,
                                thetaAPrimeDeg = shot.thetaDeg,
                                deltaFlipArcMin = reduction.deltaFlipArcMin,
                                driftAAArcMin = reduction.driftAAArcMin,
                                sigmaArcMin = reduction.combinedSigmaArcMin,
                                quietSamples = reduction.totalQuietSamples,
                                tMidEpochMs = reduction.tMidEpochMs
                            )
                        } else {
                            val ephemeris = AlmanacEngine.computeEphemeris(lockedBody, reduction.tMidEpochMs, prefs.almanacStandard)
                            val (_, _, calcZnDeg) = CelestialFixSolver.computeHcAndZn(
                                latDeg = refLat,
                                lonDeg = refLon,
                                ghaDeg = ephemeris.ghaDeg,
                                decDeg = ephemeris.decDeg
                            )
                            val correction = AlmanacEngine.correctAltitude(
                                sextantAltDeg = reduction.thetaMidDeg,
                                limb = lockedLimb,
                                ephemeris = ephemeris,
                                standard = prefs.almanacStandard,
                                indexErrorArcMin = prefs.effectiveIndexErrorArcMin(calcZnDeg),
                                heightOfEyeMeters = 0.0,
                                artificialHorizon = true,
                                temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                                pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                                observerLatDeg = refLat,
                                observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
                            )
                            val autoNote = String.format(
                                Locale.US,
                                "A–B–A (3×/flip) %s • θA %.2f° θB %.2f° θA' %.2f° • Δflip %+.1f' • drift %+.1f' • σ %.1f' • %s",
                                reduction.confidenceTier.code,
                                shotA.thetaDeg,
                                shotB.thetaDeg,
                                shot.thetaDeg,
                                reduction.deltaFlipArcMin,
                                reduction.driftAAArcMin,
                                reduction.combinedSigmaArcMin,
                                reduction.qualityReason
                            )
                            SightRecord(
                                userId = currentUserId,
                                fixId = targetFixId,
                                bodyId = lockedBody.id,
                                bodyName = bodyLabel,
                                limb = lockedLimb.code,
                                almanacStandard = prefs.almanacStandard.code,
                                observedAtEpochMs = reduction.tMidEpochMs,
                                sextantAltDeg = correction.apparentAltDeg,
                                observedAltDeg = correction.observedAltDeg,
                                azimuthDeg = calcZnDeg,
                                phoneLat = refLat,
                                phoneLon = refLon,
                                phoneLocationAvailable = phoneLoc.available,
                                ghaDeg = ephemeris.ghaDeg,
                                decDeg = ephemeris.decDeg,
                                dampingTauSec = prefs.dampingTauSec,
                                jitterArcMin = reduction.combinedSigmaArcMin,
                                includedInFix = true,
                                notes = autoNote.take(200),
                                captureMode = "ABA",
                                confidenceTier = reduction.confidenceTier.code,
                                thetaADeg = shotA.thetaDeg,
                                thetaBDeg = shotB.thetaDeg,
                                thetaAPrimeDeg = shot.thetaDeg,
                                deltaFlipArcMin = reduction.deltaFlipArcMin,
                                driftAAArcMin = reduction.driftAAArcMin,
                                sigmaArcMin = reduction.combinedSigmaArcMin,
                                quietSamples = reduction.totalQuietSamples,
                                tMidEpochMs = reduction.tMidEpochMs
                            )
                        }
                        val hcAba = if (stepIsUnidentified) null else {
                            DiagnosticSightLog.hcZn(refLat, refLon, record.ghaDeg, record.decDeg).first
                        }
                        DiagnosticSightLog.logSight(
                            record = record,
                            settings = prefs,
                            rawHsDeg = reduction.thetaMidDeg,
                            trimDeg = _micrometerTrimDeg.value,
                            correction = if (stepIsUnidentified) null else AlmanacEngine.correctAltitude(
                                sextantAltDeg = reduction.thetaMidDeg,
                                limb = lockedLimb,
                                ephemeris = AlmanacEngine.computeEphemeris(lockedBody, reduction.tMidEpochMs, prefs.almanacStandard),
                                standard = prefs.almanacStandard,
                                indexErrorArcMin = prefs.effectiveIndexErrorArcMin(record.azimuthDeg),
                                heightOfEyeMeters = 0.0,
                                artificialHorizon = true,
                                temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                                pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                                observerLatDeg = refLat,
                                observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
                            ),
                            hcDeg = hcAba,
                            znDeg = record.azimuthDeg,
                            utcSource = "system_clock",
                            gpsAvailable = phoneLoc.available,
                            burstSamples = burstCaptureUseCase.lastBurstSamples,
                            stillness = config,
                            extra = limbDiagnosticExtra() + mapOf(
                                "abaPoints" to 3,
                                "shotA" to shotA.thetaDeg,
                                "shotB" to shotB.thetaDeg,
                                "shotAPrime" to shot.thetaDeg
                            )
                        )
                        val saveResult = sightRepository.saveSightWithStatus(record)
                        val nextHistory = (effectiveAba.recentDeltaFlipHistoryArcMin + reduction.deltaFlipArcMin).takeLast(8)
                        _abaState.value = AbaSequenceUiState(
                            lastReduction = reduction,
                            recentDeltaFlipHistoryArcMin = nextHistory
                        )
                        if (saveResult.isSuccess) {
                            val savedId = saveResult.getOrNull()?.id.orEmpty()
                            val syncSuffix = when {
                                isOfflineMode -> " (saved locally)"
                                saveResult.getOrNull()?.syncedToServer == false -> " (queued offline)"
                                else -> ""
                            }
                            if (stepIsUnidentified) {
                                _pendingIdentifySight.value = record.copy(id = savedId)
                                _statusBanner.value = "Unidentified A–B–A sight saved$syncSuffix — select the object you sighted."
                            } else {
                                val fixSuffix = " → $targetFixLabel"
                                _statusBanner.value = String.format(
                                    Locale.US,
                                    "[%s] A–B–A 3-pt logged%s%s: %s Ho %s • σ %.1f' • Δflip %+.1f' • drift %+.1f'",
                                    reduction.confidenceTier.displayLabel,
                                    fixSuffix,
                                    syncSuffix,
                                    bodyLabel,
                                    AlmanacEngine.formatDegMin(record.observedAltDeg),
                                    reduction.combinedSigmaArcMin,
                                    reduction.deltaFlipArcMin,
                                    reduction.driftAAArcMin
                                )
                            }
                        } else {
                            _statusBanner.value = "Could not save A–B–A sight: ${saveResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLogger.logException("captureAbaStep", e)
                throw e
            } finally {
                _burstCapture.value = BurstCaptureState()
            }
        }
    }

    /**
     * Runs 3 consecutive stillness-gated bursts for one A–B–A 180° flip phase (Shot A, B, or A')
     * and averages them into a single high-repeatability reading. Fails fast if any reading fails
     * the stillness gate so the user can re-shoot immediately without waiting.
     */
    suspend fun runThreeReadingStillnessBurst(
        config: StillnessGateConfig,
        labelPrefix: String,
        readingCount: Int = ThreeSightAverageHelper.REQUIRED_SHOTS
    ): BurstEvaluationResult = burstCaptureUseCase.runThreeReadingStillnessBurst(
        config = config,
        labelPrefix = labelPrefix,
        readingCount = readingCount
    )

    suspend fun runStillnessGatedBurst(
        config: StillnessGateConfig,
        labelPrefix: String,
        readingIndex: Int = 1,
        totalReadings: Int = 1
    ): BurstEvaluationResult = burstCaptureUseCase.runStillnessGatedBurst(
        config = config,
        labelPrefix = labelPrefix,
        readingIndex = readingIndex,
        totalReadings = totalReadings
    )

    /**
     * Automatically takes 3 consecutive reticle sight readings in one tap (preferring
     * optically locked frames and falling back seamlessly to unlagged fused sensors),
     * averages the 3 readings, computes Ho and calculated Zn, and saves a single SightRecord.
     */
    fun captureDampedSight(
        notes: String = "",
        overrideBody: CelestialBody? = null,
        isUnidentified: Boolean = false
    ) {
        if (_burstCapture.value.capturing) return
        val lockedBody = overrideBody ?: _selectedBody.value
        val lockedLimb = if (!isUnidentified && lockedBody.hasDiskLimb) {
            _selectedLimb.value
        } else {
            ObservedLimb.CENTER
        }
        val activeFix = activeFixState.value
        val targetFixId = activeFix.selectedFixId
        val targetFixLabel = activeFix.activeSession?.name

        viewModelScope.launch {
            val totalReadings = ThreeSightAverageHelper.REQUIRED_SHOTS // 3 automatic readings per tap
            val samplesPerReading = 10
            val totalSteps = totalReadings * samplesPerReading
            val readings = mutableListOf<PendingSightSample>()
            val prefs = settings.value
            val bodyLabel = if (isUnidentified) UNIDENTIFIED_BODY_NAME else lockedBody.displayName(prefs.almanacStandard)
            val useOpticalLock = _opticalLockState.value.enabled

            _burstCapture.value = BurstCaptureState(
                capturing = true,
                progress = 0f,
                sampleCount = 0,
                label = "Reading 1/$totalReadings: $bodyLabel…"
            )
            val autoBurstSamples = mutableListOf<BurstImuSample>()
            val autoStillness = StillnessGateConfig(
                burstSampleCount = prefs.burstSampleCount,
                accelThresholdMps2 = prefs.stillnessAccelThresholdMps2,
                gyroThresholdRadPerSec = prefs.stillnessGyroThresholdRadPerSec,
                minQuietSamples = 5,
                abaWindowSec = prefs.abaWindowSec,
                burstDurationMs = prefs.burstDurationMs
            )
            val autoStartMs = System.currentTimeMillis()
            try {
                for (readingIdx in 1..totalReadings) {
                    val altSamples = mutableListOf<Double>()
                    val jitterSamples = mutableListOf<Double>()
                    val deltaAltSamples = mutableListOf<Double>()
                    val readingStartMs = System.currentTimeMillis()
                    var usedOpticalFrames = 0

                    if (useOpticalLock) {
                        val deadlineMs = readingStartMs + 1000L
                        var lastFrameTs = -1L
                        while (altSamples.size < samplesPerReading && System.currentTimeMillis() < deadlineMs) {
                            val nowMs = System.currentTimeMillis()
                            val lock = _opticalLockState.value
                            val isFresh = (nowMs - lock.timestampMs) in 0L..350L
                            if (lock.enabled && lock.isLocked && isFresh && !lock.frameRejectedFastMotion && lock.confidence >= 0.2f && lock.timestampMs > lastFrameTs) {
                                lastFrameTs = lock.timestampMs
                                altSamples += lock.compensatedAltDeg.coerceIn(-5.0, 90.0)
                                deltaAltSamples += lock.deltaAltDeg
                                jitterSamples += sensorEngine.telemetry.value.jitterArcMin
                                val snapLock = sensorEngine.telemetry.value
                                autoBurstSamples += BurstImuSample(
                                    timestampNs = if (snapLock.latestTimestampNs > 0L) snapLock.latestTimestampNs else System.nanoTime(),
                                    altitudeDeg = lock.compensatedAltDeg,
                                    azimuthDeg = lock.compensatedAzDeg,
                                    opticalRollDeg = snapLock.opticalRollDeg,
                                    accelNormMps2 = snapLock.accelNormMps2,
                                    gyroNormRadPerSec = snapLock.gyroNormRadPerSec,
                                    hasAccel = snapLock.hasAccelerometer,
                                    hasGyro = snapLock.hasGyroscope,
                                    fromOpticalLock = true
                                )
                                usedOpticalFrames = altSamples.size
                                val overallDone = (readingIdx - 1) * samplesPerReading + usedOpticalFrames
                                _burstCapture.value = BurstCaptureState(
                                    capturing = true,
                                    progress = overallDone.toFloat() / totalSteps.toFloat(),
                                    sampleCount = overallDone,
                                    label = "Reading $readingIdx/$totalReadings • Locked $usedOpticalFrames/$samplesPerReading…"
                                )
                            }
                            delay(35L)
                        }
                    }

                    val fellBackToSensors = useOpticalLock && usedOpticalFrames < 3
                    if (!useOpticalLock || fellBackToSensors) {
                        if (fellBackToSensors) {
                            DiagnosticLogger.logFallback(
                                "optical_lock",
                                "Auto 3× reading $readingIdx fell back to fused sensors ($usedOpticalFrames optical frames)"
                            )
                            altSamples.clear()
                            jitterSamples.clear()
                            deltaAltSamples.clear()
                            usedOpticalFrames = 0
                        }
                        // Unlagged fused samples averaged directly per reading for a clean zero-lag boxcar.
                        for (i in 1..samplesPerReading) {
                            val snap = sensorEngine.telemetry.value
                            val hs = (snap.fusedAltitudeDeg + _micrometerTrimDeg.value).coerceIn(-5.0, 90.0)
                            altSamples += hs
                            jitterSamples += snap.jitterArcMin
                            autoBurstSamples += BurstImuSample(
                                timestampNs = if (snap.latestTimestampNs > 0L) snap.latestTimestampNs else System.nanoTime(),
                                altitudeDeg = hs,
                                azimuthDeg = snap.fusedAzimuthDeg,
                                opticalRollDeg = snap.opticalRollDeg,
                                accelNormMps2 = snap.accelNormMps2,
                                gyroNormRadPerSec = snap.gyroNormRadPerSec,
                                hasAccel = snap.hasAccelerometer,
                                hasGyro = snap.hasGyroscope,
                                fromOpticalLock = false
                            )
                            val overallDone = (readingIdx - 1) * samplesPerReading + i
                            _burstCapture.value = BurstCaptureState(
                                capturing = true,
                                progress = overallDone.toFloat() / totalSteps.toFloat(),
                                sampleCount = overallDone,
                                label = "Reading $readingIdx/$totalReadings ($i/$samplesPerReading)…"
                            )
                            delay(55L)
                        }
                    }

                    val midEpoch = (readingStartMs + System.currentTimeMillis()) / 2L
                    val phoneLoc = locationTracker.locationState.value
                    val assumedNow = SextantAutomation.resolveAssumedPosition(
                        phoneLoc, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
                    ) ?: return@launch
                    val refLat = assumedNow.latDeg
                    val refLon = assumedNow.lonDeg

                    readings += PendingSightSample(
                        bodyId = lockedBody.id,
                        limb = lockedLimb,
                        epochMs = midEpoch,
                        rawHsDeg = trimmedMean(altSamples),
                        jitterArcMin = jitterSamples.average(),
                        usedOpticalFrames = usedOpticalFrames,
                        deltaAltAvgDeg = if (deltaAltSamples.isNotEmpty()) deltaAltSamples.average() else null,
                        fellBackToSensors = fellBackToSensors,
                        refLat = refLat,
                        refLon = refLon,
                        phoneLocationAvailable = phoneLoc.available,
                        notes = notes
                    )
                }

                // Average the 3 consecutive reticle readings into one single sight.
                val avg = ThreeSightAverageHelper.average(readings)
                val readingSigmaArcMin = LifeboatAccuracyMath.computeSampleStdDevArcMin(
                    readings.map { it.rawHsDeg }
                )
                val record = SightCaptureMath.buildAutoSightRecord(
                    userId = currentUserId,
                    fixId = targetFixId,
                    lockedBody = lockedBody,
                    lockedLimb = lockedLimb,
                    prefs = prefs,
                    avg = avg,
                    readingSigmaArcMin = readingSigmaArcMin,
                    liveFusedAzimuthDeg = sensorEngine.telemetry.value.fusedAzimuthDeg,
                    isUnidentified = isUnidentified,
                    notes = notes
                )
                DiagnosticLogger.logBurst(
                    label = "Auto3x: $bodyLabel",
                    samples = autoBurstSamples,
                    config = autoStillness,
                    passed = autoBurstSamples.count {
                        it.isQuiet(autoStillness.accelThresholdMps2, autoStillness.gyroThresholdRadPerSec)
                    } >= autoStillness.minQuietSamples,
                    sigmaArcMin = readingSigmaArcMin
                )
                DiagnosticLogger.logTiming("auto3x_capture", System.currentTimeMillis() - autoStartMs)
                val autoCorrection = if (isUnidentified) null else AlmanacEngine.correctAltitude(
                    sextantAltDeg = avg.meanRawHsDeg,
                    limb = lockedLimb,
                    ephemeris = AlmanacEngine.computeEphemeris(lockedBody, avg.meanEpochMs, prefs.almanacStandard),
                    standard = prefs.almanacStandard,
                    indexErrorArcMin = prefs.effectiveIndexErrorArcMin(record.azimuthDeg),
                    heightOfEyeMeters = 0.0,
                    artificialHorizon = true,
                    temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                    pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                    observerLatDeg = avg.refLat,
                    observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
                )
                val autoHc = if (isUnidentified) null else DiagnosticSightLog.hcZn(
                    avg.refLat, avg.refLon, record.ghaDeg, record.decDeg
                ).first
                DiagnosticSightLog.logSight(
                    record = record,
                    settings = prefs,
                    rawHsDeg = avg.meanRawHsDeg,
                    trimDeg = _micrometerTrimDeg.value,
                    correction = autoCorrection,
                    hcDeg = autoHc,
                    znDeg = record.azimuthDeg,
                    utcSource = "system_clock",
                    gpsAvailable = avg.phoneLocationAvailable,
                    burstSamples = autoBurstSamples,
                    stillness = autoStillness,
                    extra = mapOf("spreadArcMin" to avg.spreadArcMin, "opticalFallback" to avg.anySensorFallback)
                )

                val saveResult = sightRepository.saveSightWithStatus(record)
                if (saveResult.isSuccess) {
                    val status = saveResult.getOrNull()
                    val syncSuffix = when {
                        isOfflineMode -> " (saved locally)"
                        status?.syncedToServer == false -> " (queued offline)"
                        else -> ""
                    }
                    if (isUnidentified) {
                        _pendingIdentifySight.value = record.copy(id = status?.id.orEmpty())
                        _statusBanner.value = "Unidentified sight saved$syncSuffix — select the object you sighted."
                    } else {
                        val fixSuffix = if (!targetFixLabel.isNullOrBlank()) " → $targetFixLabel" else ""
                        _statusBanner.value = String.format(
                            Locale.US,
                            "Auto 3× avg saved%s%s: %s Ho %s • Zn %05.1f° • spread %.1f'",
                            fixSuffix,
                            syncSuffix,
                            record.bodyName,
                            AlmanacEngine.formatDegMin(record.observedAltDeg),
                            record.azimuthDeg,
                            avg.spreadArcMin
                        )
                    }
                } else {
                    _statusBanner.value = "Could not save sight: ${saveResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLogger.logException("captureDampedSight", e)
                throw e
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
            val sightEpochMs = (nowUtcMs() - offsetMs).coerceAtLeast(1_000L)
            val prefs = settings.value
            val effectiveLimb = if (body.hasDiskLimb) limb else ObservedLimb.CENTER
            val phoneLoc = locationTracker.locationState.value
            val assumedNow = requireAssumedPosition() ?: return@launch
            val refLat = assumedNow.latDeg
            val refLon = assumedNow.lonDeg
            val clock = SextantAutomation.resolveClockCorrection(phoneLoc, prefs.manualClockErrorSec)
            DiagnosticLogger.logEvent(
                "clock_correction",
                "source=${clock.source} correctionMs=${clock.correctionMs} manualSightUtc=$sightEpochMs"
            )
            val ephemeris = AlmanacEngine.computeEphemeris(body, sightEpochMs, prefs.almanacStandard)
            // Always use calculated Zn rather than the magnetometer or manual bearing.
            val (_, _, calcZnDeg) = CelestialFixSolver.computeHcAndZn(
                latDeg = refLat,
                lonDeg = refLon,
                ghaDeg = ephemeris.ghaDeg,
                decDeg = ephemeris.decDeg
            )
            val correction = AlmanacEngine.correctAltitude(
                sextantAltDeg = sextantAltDeg,
                limb = effectiveLimb,
                ephemeris = ephemeris,
                standard = prefs.almanacStandard,
                indexErrorArcMin = 0.0,
                heightOfEyeMeters = 0.0,
                artificialHorizon = true,
                temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                observerLatDeg = refLat,
                observerElevationMeters = SextantAutomation.observerElevationMeters(phoneLoc)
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
                azimuthDeg = calcZnDeg,
                phoneLat = refLat,
                phoneLon = refLon,
                phoneLocationAvailable = phoneLoc.available,
                ghaDeg = ephemeris.ghaDeg,
                decDeg = ephemeris.decDeg,
                dampingTauSec = prefs.dampingTauSec,
                jitterArcMin = 0.0,
                includedInFix = true,
                notes = notes,
                captureMode = "MANUAL",
                confidenceTier = SightConfidenceTier.MEDIUM.code,
                tMidEpochMs = sightEpochMs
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
            val wasUnidentified = sight.bodyId.equals(UNIDENTIFIED_BODY_ID, ignoreCase = true)
            val standard = AlmanacStandard.fromCode(sight.almanacStandard)
            val effectiveLimb = if (newBody.hasDiskLimb) newLimb else ObservedLimb.CENTER
            val ephemeris = AlmanacEngine.computeEphemeris(
                body = newBody,
                epochMs = sight.observedAtEpochMs,
                standard = standard
            )
            val assumedNow = SextantAutomation.resolveAssumedPosition(
                locationTracker.locationState.value, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
            )
            val refLat = if (sight.phoneLocationAvailable) sight.phoneLat else assumedNow?.latDeg ?: return@launch
            val refLon = if (sight.phoneLocationAvailable) sight.phoneLon else assumedNow?.lonDeg ?: return@launch
            val (_, _, calcZnDeg) = CelestialFixSolver.computeHcAndZn(
                latDeg = refLat,
                lonDeg = refLon,
                ghaDeg = ephemeris.ghaDeg,
                decDeg = ephemeris.decDeg
            )
            val ieArcMin = if (wasUnidentified && sight.captureMode != "ABA") {
                prefs.effectiveIndexErrorArcMin(calcZnDeg)
            } else {
                0.0
            }
            val correction = AlmanacEngine.correctAltitude(
                sextantAltDeg = sight.sextantAltDeg,
                limb = effectiveLimb,
                ephemeris = ephemeris,
                standard = standard,
                indexErrorArcMin = ieArcMin,
                heightOfEyeMeters = 0.0,
                artificialHorizon = true,
                temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                observerLatDeg = refLat,
                observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
            )
            val displayName = newBody.displayName(standard)
            val cleanedNotes = if (wasUnidentified) {
                sight.notes.removePrefix("NEEDS ID • ").removePrefix("NEEDS ID").trim()
            } else {
                null
            }
            val res = sightRepository.reassignSightBody(
                sightId = sight.id,
                bodyId = newBody.id,
                bodyName = displayName,
                limb = effectiveLimb.code,
                observedAltDeg = correction.observedAltDeg,
                ghaDeg = ephemeris.ghaDeg,
                decDeg = ephemeris.decDeg,
                azimuthDeg = calcZnDeg,
                includedInFix = if (wasUnidentified) true else null,
                notes = cleanedNotes
            )
            if (_pendingIdentifySight.value?.id == sight.id) {
                _pendingIdentifySight.value = null
            }
            _statusBanner.value = if (res.isSuccess) {
                val verb = if (wasUnidentified) "Identified sight as" else "Reassigned sight to"
                "$verb $displayName • Ho ${AlmanacEngine.formatDegMin(correction.observedAltDeg)}"
            } else {
                "Could not reassign body: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    /**
     * Identifies or updates a sight with a user-entered object outside the 64-body CN catalog,
     * reducing Ho, Zn, and clearing NEEDS ID using the supplied GHA and Dec at the sight's UTC.
     */
    fun reassignSightCustomBody(
        sight: SightRecord,
        entry: ManualSightEntry,
        limb: ObservedLimb = ObservedLimb.CENTER
    ) {
        if (sight.id.isBlank()) return
        viewModelScope.launch {
            val prefs = settings.value
            val wasUnidentified = sight.bodyId.equals(UNIDENTIFIED_BODY_ID, ignoreCase = true)
            val standard = AlmanacStandard.fromCode(sight.almanacStandard)
            val assumedNow = SextantAutomation.resolveAssumedPosition(
                locationTracker.locationState.value, prefs.drLatDeg, prefs.drLonDeg, prefs.assumedPositionSet
            )
            val refLat = if (sight.phoneLocationAvailable) sight.phoneLat else assumedNow?.latDeg ?: return@launch
            val refLon = if (sight.phoneLocationAvailable) sight.phoneLon else assumedNow?.lonDeg ?: return@launch
            val (_, _, calcZnDeg) = CelestialFixSolver.computeHcAndZn(
                latDeg = refLat,
                lonDeg = refLon,
                ghaDeg = entry.ghaDeg,
                decDeg = entry.decDeg
            )
            val customBody = CelestialBody(
                id = "CUSTOM",
                englishName = entry.bodyName,
                frenchName = entry.bodyName,
                category = BodyCategory.NAVIGATIONAL_STAR,
                hasDiskLimb = false,
                magnitude = 0.0
            )
            val customEphemeris = EphemerisData(
                body = customBody,
                epochMs = sight.observedAtEpochMs,
                standard = standard,
                julianDate = AlmanacEngine.julianDate(sight.observedAtEpochMs),
                ghaAriesDeg = 0.0,
                ghaDeg = entry.ghaDeg,
                decDeg = entry.decDeg,
                shaDeg = null,
                semiDiameterArcMin = 0.0,
                horizontalParallaxArcMin = 0.0,
                vCorrectionArcMinPerHr = 0.0,
                dCorrectionArcMinPerHr = 0.0,
                equationOfTimeMin = null
            )
            val ieArcMin = if (wasUnidentified && sight.captureMode != "ABA") {
                prefs.effectiveIndexErrorArcMin(calcZnDeg)
            } else {
                0.0
            }
            val correction = AlmanacEngine.correctAltitude(
                sextantAltDeg = sight.sextantAltDeg,
                limb = ObservedLimb.CENTER,
                ephemeris = customEphemeris,
                standard = standard,
                indexErrorArcMin = ieArcMin,
                heightOfEyeMeters = 0.0,
                artificialHorizon = true,
                temperatureCelsius = SextantAutomation.STANDARD_TEMP_C,
                pressureHpa = SextantAutomation.STANDARD_PRESSURE_HPA,
                observerLatDeg = refLat,
                observerElevationMeters = SextantAutomation.observerElevationMeters(locationTracker.locationState.value)
            )
            val cleanedNotes = if (wasUnidentified) {
                sight.notes.removePrefix("NEEDS ID • ").removePrefix("NEEDS ID").trim()
            } else {
                null
            }
            val res = sightRepository.reassignSightBody(
                sightId = sight.id,
                bodyId = "CUSTOM",
                bodyName = entry.bodyName,
                limb = limb.code,
                observedAltDeg = correction.observedAltDeg,
                ghaDeg = entry.ghaDeg,
                decDeg = entry.decDeg,
                azimuthDeg = calcZnDeg,
                includedInFix = if (wasUnidentified) true else null,
                notes = cleanedNotes
            )
            if (_pendingIdentifySight.value?.id == sight.id) {
                _pendingIdentifySight.value = null
            }
            _statusBanner.value = if (res.isSuccess) {
                "Saved ${entry.bodyName} • Ho ${AlmanacEngine.formatDegMin(correction.observedAltDeg)} • Zn ${
                    String.format(java.util.Locale.US, "%05.1f°", calcZnDeg)
                }"
            } else {
                "Could not save custom object: ${res.exceptionOrNull()?.localizedMessage}"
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
                manualAlmanac = encoded,
                azimuthDeg = result.znDeg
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

    private fun trimmedMean(values: List<Double>, trimFraction: Double = 0.2): Double =
        SightCaptureMath.trimmedMean(values, trimFraction)

    private fun trimmedCircularMeanDeg(anglesDeg: List<Double>, trimFraction: Double = 0.2): Double =
        SightCaptureMath.trimmedCircularMeanDeg(anglesDeg, trimFraction)

    companion object {
        const val UNIDENTIFIED_BODY_ID = "UNIDENTIFIED"
        const val UNIDENTIFIED_BODY_NAME = "Unidentified Object"
        // Matches the drawn center aiming circle radius (0.24 * width ≈ 0.18 * height on portrait phones).
        const val CLOSEST_RING_FOV_FRACTION = 0.18
        private const val TAG = "SextantVM"
        private const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
