package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import com.example.data.SextantPreferencesRepository
import com.example.data.SightRepository
import com.example.sensors.PhoneLocationTracker
import com.example.sensors.SextantSensorEngine
import com.example.ui.AlmanacScreen
import com.example.ui.CalibrateScreen
import com.example.ui.FixAndLogScreen
import com.example.ui.SextantCameraScreen
import com.example.ui.SextantViewModel
import com.example.ui.SightsUiState
import com.example.ui.theme.CelestialSextantTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

enum class SextantTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    SEXTANT("sextant", "Sextant", Icons.Filled.CameraAlt, Icons.Outlined.CameraAlt),
    ALMANAC("almanac", "Almanac", Icons.Filled.MenuBook, Icons.Outlined.MenuBook),
    FIX_LOG("fix_log", "Fix & Log", Icons.Filled.Explore, Icons.Outlined.Explore),
    CALIBRATE("calibrate", "Calibrate", Icons.Filled.Tune, Icons.Outlined.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CelestialSextantAppRoot()
        }
    }
}

@Composable
fun CelestialSextantAppRoot() {
    val auth = remember { Firebase.auth }
    var currentUser by remember { mutableStateOf(auth.currentUser) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        CelestialSextantTheme(nightVisionRed = false) {
            AuthScreen(
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        }
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedSextantShell(
                currentUserId = uid,
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun AuthenticatedSextantShell(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: SextantViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                SextantViewModel(
                    sightRepository = SightRepository(db),
                    preferencesRepository = SextantPreferencesRepository(app),
                    sensorEngine = SextantSensorEngine(app),
                    locationTracker = PhoneLocationTracker(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    // Lifecycle-aware hardware sensor & GPS listener management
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
    val fixSolution by viewModel.fixSolution.collectAsStateWithLifecycle()

    var activeTab by rememberSaveable { mutableStateOf(SextantTab.SEXTANT) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(liveState.statusBanner) {
        val msg = liveState.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    // Back from secondary tabs returns to Sextant viewfinder
    if (activeTab != SextantTab.SEXTANT) {
        BackHandler { activeTab = SextantTab.SEXTANT }
    }

    val sightCount = (sightsState as? SightsUiState.Success)?.sights?.size ?: 0

    CelestialSextantTheme(nightVisionRed = liveState.settings.nightVisionRed) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 680.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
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
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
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
                            modifier = Modifier.fillMaxHeight()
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
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("nav_rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (activeTab) {
                            SextantTab.SEXTANT -> SextantCameraScreen(
                                liveState = liveState,
                                sightCount = sightCount,
                                onSelectAlmanac = viewModel::updateAlmanacStandard,
                                onSelectBody = viewModel::selectBody,
                                onSelectLimb = viewModel::selectLimb,
                                onUpdateDampingTau = viewModel::updateDampingTau,
                                onAdjustMicrometer = viewModel::setMicrometerTrim,
                                onToggleNightVision = viewModel::toggleNightVision,
                                onShootSight = { viewModel.captureDampedSight() },
                                onShootClosestInHud = viewModel::captureClosestInHudCircle,
                                onCalibrateOnTarget = viewModel::calibrateOnKnownTarget,
                                onResetOpticalCalibration = viewModel::resetOpticalCalibration,
                                onCameraVerticalFovChanged = viewModel::updateCameraVerticalFov,
                                onPermissionsUpdated = viewModel::refreshLocationPermission
                            )

                            SextantTab.ALMANAC -> AlmanacScreen(
                                liveState = liveState,
                                onSelectStandard = viewModel::updateAlmanacStandard,
                                onSelectBody = { body ->
                                    viewModel.selectBody(body)
                                    activeTab = SextantTab.SEXTANT
                                }
                            )

                            SextantTab.FIX_LOG -> FixAndLogScreen(
                                liveState = liveState,
                                sightsState = sightsState,
                                fixSolution = fixSolution,
                                onToggleSightInFix = viewModel::toggleSightInFix,
                                onUpdateSightNotes = viewModel::updateSightNotes,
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
                                onSignOut = {
                                    viewModel.stopHardwareSensors()
                                    signOutUser(
                                        credentialManager = credentialManager,
                                        scope = scope
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
