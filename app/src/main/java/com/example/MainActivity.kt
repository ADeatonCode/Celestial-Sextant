package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.AuthScreen
import com.example.auth.signOutUser
import com.example.diagnostics.DiagnosticExport
import com.example.diagnostics.DiagnosticLogger
import com.example.data.LocalOfflineSightStore
import com.example.data.SextantPreferencesRepository
import com.example.data.SightRepository
import com.example.sensors.DeviceCapabilityProbe
import com.example.sensors.PhoneLocationTracker
import com.example.sensors.SextantSensorEngine
import com.example.ui.AlignScreen
import com.example.ui.AlmanacScreen
import com.example.ui.CalibrateScreen
import com.example.ui.DebugBenchmarkScreen
import com.example.ui.FixAndLogScreen
import com.example.ui.HelpScreen
import com.example.ui.QuickGuideScreen
import com.example.ui.SextantCameraScreen
import com.example.ui.SextantViewModel
import com.example.ui.SightsUiState
import com.example.ui.theme.CelestialSextantTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Lists the 6 main tabs at the bottom (or side rail on tablets).
enum class SextantTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    SEXTANT("sextant", "Sextant", Icons.Filled.CameraAlt, Icons.Outlined.CameraAlt),
    ALIGN("align", "Align", Icons.Filled.CenterFocusStrong, Icons.Outlined.CenterFocusStrong),
    ALMANAC("almanac", "Almanac", Icons.Filled.MenuBook, Icons.Outlined.MenuBook),
    FIX_LOG("fix_log", "Fixes", Icons.Filled.Explore, Icons.Outlined.Explore),
    CALIBRATE("calibrate", "Calibrate", Icons.Filled.Tune, Icons.Outlined.Tune),
    GUIDE("guide", "Guide", Icons.AutoMirrored.Filled.Help, Icons.AutoMirrored.Outlined.HelpOutline)
}

// This is where the Android app wakes up and starts drawing our screens.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticLogger.start(applicationContext)
        enableEdgeToEdge() // Lets the app fill the whole screen, edge to edge.
        setContent {
            CelestialSextantAppRoot()
        }
    }
}

// The traffic cop at the top of the app: shows Sign-In if logged out, or the real app if logged in.
@Composable
fun CelestialSextantAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferencesRepository = remember(context) {
        SextantPreferencesRepository(context.applicationContext)
    }
    val disclaimerAccepted by preferencesRepository.disclaimerAcceptedFlow
        .collectAsStateWithLifecycle(initialValue = null)
    val offlineLocalMode by preferencesRepository.offlineLocalModeFlow
        .collectAsStateWithLifecycle(initialValue = null)

    val auth = remember { Firebase.auth }
    var currentUser by remember { mutableStateOf(auth.currentUser) }

    // Watches Firebase so the app knows right away if you sign in or sign out.
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null && offlineLocalMode == null) {
        // Brief local DataStore load so offline users don't see a flash of the login screen.
        CelestialSextantTheme(nightVisionRed = false) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            )
        }
    } else if (user == null && offlineLocalMode != true) {
        // Nobody is signed in and Offline Local Mode isn't active yet.
        CelestialSextantTheme(nightVisionRed = false) {
            Box(modifier = Modifier.fillMaxSize()) {
                AuthScreen(
                    allowAutoSignIn = disclaimerAccepted == true,
                    onAuthSuccess = {
                        scope.launch { preferencesRepository.setOfflineLocalMode(false) }
                        currentUser = Firebase.auth.currentUser
                    },
                    onContinueOffline = {
                        scope.launch { preferencesRepository.setOfflineLocalMode(true) }
                    }
                )
                if (disclaimerAccepted == false) {
                    NavigationDisclaimerOverlay(
                        onAccept = {
                            scope.launch { preferencesRepository.acceptNavigationDisclaimer() }
                        }
                    )
                }
            }
        }
    } else {
        // Either signed in with Google OR running persistently in Offline Local Mode.
        val isOffline = user == null
        val uid = user?.uid ?: LocalOfflineSightStore.OFFLINE_USER_ID
        key(uid, isOffline) {
            AuthenticatedSextantShell(
                currentUserId = uid,
                userEmail = user?.email,
                isOfflineMode = isOffline,
                onExitOfflineToSignIn = {
                    scope.launch { preferencesRepository.setOfflineLocalMode(false) }
                },
                showDisclaimer = disclaimerAccepted == false,
                onAcceptDisclaimer = {
                    scope.launch { preferencesRepository.acceptNavigationDisclaimer() }
                }
            )
        }
    }
}

/**
 * Safety warning popup shown the very first time you open the app.
 * You have to tap "Accept" before using the sextant.
 */
@Composable
private fun NavigationDisclaimerOverlay(
    onAccept: () -> Unit
) {
    // Intercept hardware Back press while disclaimer is active
    BackHandler(enabled = true) {}

    val scrimInteraction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f))
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = {}
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(24.dp)
                )
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = stringResource(R.string.disclaimer_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.disclaimer_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                )
                Button(
                    onClick = onAccept,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("accept_disclaimer_button")
                ) {
                    Text(stringResource(R.string.disclaimer_accept_button))
                }
            }
        }
    }
}

// Holds the main app after you sign in: sets up the brain (ViewModel), sensors, GPS, and tab bar.
@Composable
private fun AuthenticatedSextantShell(
    currentUserId: String,
    userEmail: String?,
    isOfflineMode: Boolean,
    onExitOfflineToSignIn: () -> Unit,
    showDisclaimer: Boolean,
    onAcceptDisclaimer: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    // Create the app's brain (ViewModel) and plug in storage, settings, motion sensors, and GPS.
    val viewModel: SextantViewModel = viewModel(
        key = "${currentUserId}_$isOfflineMode",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val offlineStore = LocalOfflineSightStore(app)
                val cloudRepo = if (isOfflineMode) {
                    null
                } else {
                    val databaseId = app.getString(R.string.firestore_database_id)
                    SightRepository(FirebaseFirestore.getInstance(databaseId))
                }
                SextantViewModel(
                    sightRepository = cloudRepo ?: offlineStore,
                    preferencesRepository = SextantPreferencesRepository(app),
                    sensorEngine = SextantSensorEngine(app),
                    locationTracker = PhoneLocationTracker(app),
                    currentUserId = currentUserId,
                    isOfflineMode = isOfflineMode,
                    offlineStore = offlineStore,
                    cloudSyncRepo = cloudRepo
                )
            }
        }
    )

    // Turn GPS and tilt sensors ON when the app is open, and OFF when you switch away to save battery.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.startHardwareSensors()
                Lifecycle.Event.ON_PAUSE -> viewModel.stopHardwareSensors()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.startHardwareSensors()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopHardwareSensors()
        }
    }

    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val sightsState by viewModel.sightsState.collectAsStateWithLifecycle()
    val activeFixState by viewModel.activeFixState.collectAsStateWithLifecycle()
    val pendingOfflineCounts by viewModel.pendingOfflineCounts.collectAsStateWithLifecycle()

    // Probe IMU & Camera2 capabilities once at startup so guardrails and Debug mode show real hardware data.
    LaunchedEffect(viewModel) {
        val report = withContext(Dispatchers.IO) {
            DeviceCapabilityProbe.probe(context.applicationContext)
        }
        viewModel.setDeviceCapabilities(report)
    }

    var activeTab by rememberSaveable { mutableStateOf(SextantTab.SEXTANT) }
    var showHelpScreen by rememberSaveable { mutableStateOf(false) }
    var showDebugScreen by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(liveState.statusBanner) {
        val msg = liveState.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    // Back returns from Help/Debug to the current tab, or from another tab back to the Sextant camera.
    if (showHelpScreen) {
        BackHandler { showHelpScreen = false }
    } else if (showDebugScreen) {
        BackHandler { showDebugScreen = false }
    } else if (activeTab != SextantTab.SEXTANT) {
        BackHandler { activeTab = SextantTab.SEXTANT }
    }

    val sightCount = (sightsState as? SightsUiState.Success)?.sights?.size ?: 0
    val isCameraTab = !showHelpScreen && !showDebugScreen &&
        (activeTab == SextantTab.SEXTANT || activeTab == SextantTab.ALIGN)
    var isPhoneInverted by remember { mutableStateOf(false) }
    val liveOptRoll = liveState.sensor.opticalRollDeg
    LaunchedEffect(liveOptRoll, isCameraTab) {
        isPhoneInverted = if (isCameraTab) {
            com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(
                opticalRollDeg = liveOptRoll,
                currentlyInverted = isPhoneInverted
            )
        } else {
            false
        }
    }

    val invertCameraUi = isCameraTab && isPhoneInverted

    CelestialSextantTheme(nightVisionRed = liveState.settings.nightVisionRed) {
        // Keep the root BoxWithConstraints (and CameraX PreviewView inside it) unrotated so the
        // live camera sky and AR geometry stay 100% locked to the real world when flipped 180°;
        // only pure-Compose text pills, HUD chrome, controls, and flip prompts rotate right-side up.
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            // Wide screens (like tablets) put the tabs on the left side; phones put them at the bottom.
            val useNavRail = maxWidth >= 680.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.graphicsLayer {
                                rotationZ = if (invertCameraUi) 180f else 0f
                            }
                        ) {
                            SextantTab.entries.forEach { tab ->
                                val selected = tab == activeTab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { activeTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .graphicsLayer {
                                    rotationZ = if (invertCameraUi) 180f else 0f
                                }
                                .verticalScroll(rememberScrollState())
                        ) {
                            SextantTab.entries.forEach { tab ->
                                val selected = tab == activeTab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { activeTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.testTag("nav_rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        if (showHelpScreen) {
                            HelpScreen(onBack = { showHelpScreen = false })
                        } else if (showDebugScreen) {
                            DebugBenchmarkScreen(
                                liveState = liveState,
                                onSampleBurst = { config, label ->
                                    viewModel.runThreeReadingStillnessBurst(config, label)
                                },
                                onCurrentBurstSample = viewModel::currentBurstSample,
                                onBack = { showDebugScreen = false }
                            )
                        } else when (activeTab) {
                            SextantTab.SEXTANT -> SextantCameraScreen(
                                liveState = liveState,
                                sightCount = sightCount,
                                activeFixName = activeFixState.activeSession?.name ?: "Default Fix",
                                onSelectAlmanac = viewModel::updateAlmanacStandard,
                                onSelectBody = viewModel::selectBody,
                                onSelectLimb = viewModel::selectLimb,
                                onUpdateDampingTau = viewModel::updateDampingTau,
                                onAdjustMicrometer = viewModel::setMicrometerTrim,
                                onToggleNightVision = viewModel::toggleNightVision,
                                onShootSight = viewModel::captureActiveTarget,
                                onToggleAutoClosest = viewModel::toggleAutoSelectClosest,
                                onResetAzimuthBias = viewModel::resetAzimuthBias,
                                onSnapArToTarget = viewModel::snapArAzimuthToSelectedTarget,
                                onApplySeaStateProfile = viewModel::applySeaStateProfile,
                                onOpenAlignTab = { activeTab = SextantTab.ALIGN },
                                onCameraVerticalFovChanged = viewModel::updateCameraVerticalFov,
                                onOpticalLockFrame = viewModel::onOpticalLockFrame,
                                onToggleAbaMode = {
                                    viewModel.updateCalibration { cur ->
                                        when {
                                            cur.abaCaptureEnabled && cur.abaFlipPoints == 3 ->
                                                cur.copy(abaCaptureEnabled = true, abaFlipPoints = 2)
                                            cur.abaCaptureEnabled ->
                                                cur.copy(abaCaptureEnabled = false)
                                            else ->
                                                cur.copy(abaCaptureEnabled = true, abaFlipPoints = 3)
                                        }
                                    }
                                },
                                onResetAbaSequence = viewModel::cancelAbaSequence,
                                onDismissRollPrompt = viewModel::dismissRollPrompt,
                                onIdentifySightBody = viewModel::reassignSightBody,
                                onIdentifySightManual = viewModel::reassignSightCustomBody,
                                onDismissIdentifySight = viewModel::dismissPendingIdentifySight,
                                onSamplePoseAtTimestampNs = viewModel::samplePoseAtTimestampNs,
                                onPermissionsUpdated = viewModel::refreshLocationPermission,
                                isUiInverted = invertCameraUi
                            )

                            SextantTab.ALIGN -> AlignScreen(
                                liveState = liveState,
                                onRecordAlignPoint = viewModel::recordAlignPoint,
                                onClearAlignPoints = viewModel::clearThreeStarAlign,
                                onResetOpticalCalibration = viewModel::resetOpticalCalibration,
                                onResetAzimuthBias = viewModel::resetAzimuthBias,
                                onCameraVerticalFovChanged = viewModel::updateCameraVerticalFov,
                                onOpticalLockFrame = viewModel::onOpticalLockFrame,
                                onSamplePoseAtTimestampNs = viewModel::samplePoseAtTimestampNs,
                                onPermissionsUpdated = viewModel::refreshLocationPermission,
                                isUiInverted = invertCameraUi
                            )

                            SextantTab.ALMANAC -> AlmanacScreen(
                                liveState = liveState,
                                activeFixSights = activeFixState.sightsInActiveFix,
                                onSelectStandard = viewModel::updateAlmanacStandard,
                                onSelectBody = { body ->
                                    viewModel.selectBody(body)
                                    activeTab = SextantTab.SEXTANT
                                }
                            )

                            SextantTab.FIX_LOG -> FixAndLogScreen(
                                liveState = liveState,
                                sightsState = sightsState,
                                activeFixState = activeFixState,
                                onSelectFixSession = viewModel::selectFixSession,
                                onCreateFixSession = viewModel::createFixSession,
                                onUpdateFixSession = viewModel::updateFixSession,
                                onDeleteFixSession = viewModel::deleteFixSession,
                                onApplyActiveFixMotion = viewModel::applyActiveFixMotion,
                                onSyncActiveFixAssumedFromGps = viewModel::syncActiveFixAssumedFromGps,
                                onToggleSightInFix = viewModel::toggleSightInFix,
                                onAssignSightToFix = viewModel::assignSightToFix,
                                onUpdateSightNotes = viewModel::updateSightNotes,
                                onReassignSightBody = viewModel::reassignSightBody,
                                onReassignSightCustomBody = viewModel::reassignSightCustomBody,
                                onUpdateSightManualAlmanac = viewModel::updateSightManualAlmanac,
                                onDeleteSight = viewModel::deleteSight,
                                onLogManualSight = viewModel::logManualSight
                            )

                            SextantTab.CALIBRATE -> CalibrateScreen(
                                liveState = liveState,
                                userEmail = userEmail,
                                onUpdateDampingTau = viewModel::updateDampingTau,
                                onUpdateCalibration = viewModel::updateCalibration,
                                onResetOpticalCalibration = viewModel::resetOpticalCalibration,
                                onSyncDrFromPhoneGps = viewModel::syncDrFromPhoneGps,
                                onOpenHelp = { showHelpScreen = true },
                                onOpenDebugBenchmark = { showDebugScreen = true },
                                onExportDiagnostics = {
                                    val ok = DiagnosticExport.share(context.applicationContext)
                                    if (!ok) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("No diagnostic files to export yet.")
                                        }
                                    }
                                },
                                isOfflineMode = isOfflineMode,
                                pendingOfflineCounts = pendingOfflineCounts,
                                onSyncOfflineToCloud = viewModel::syncOfflineDataToCloud,
                                onExitOfflineToSignIn = {
                                    viewModel.stopHardwareSensors()
                                    onExitOfflineToSignIn()
                                },
                                onSignOut = {
                                    viewModel.stopHardwareSensors()
                                    signOutUser(
                                        credentialManager = credentialManager,
                                        scope = scope
                                    )
                                }
                            )

                            SextantTab.GUIDE -> QuickGuideScreen(
                                onOpenSextant = { activeTab = SextantTab.SEXTANT },
                                onOpenAlign = { activeTab = SextantTab.ALIGN },
                                onOpenFixes = { activeTab = SextantTab.FIX_LOG },
                                onOpenFullManual = { showHelpScreen = true }
                            )
                        }
                    }
                }
            }

            if (showDisclaimer) {
                NavigationDisclaimerOverlay(onAccept = onAcceptDisclaimer)
            }
        }
    }
}
