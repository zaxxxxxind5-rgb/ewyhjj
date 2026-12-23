package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.permissions.PermissionKind
import com.example.core.security.configureAppCheck
import com.example.features.home.AnimatedAvatarScreen
import com.example.features.home.ChatScreen
import com.example.features.home.HomeScreen
import com.example.features.home.LiveVoiceScreen
import com.example.features.home.SplashScreen
import com.example.features.home.TaskProgressScreen
import com.example.features.home.WelcomeSetupScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.personal.NotesAndRemindersScreen
import com.example.features.personal.VisualMemoriesScreen
import com.example.features.settings.AboutNyvoraScreen
import com.example.features.settings.AdvancedSettingsScreen
import com.example.features.settings.AiProvidersAndCapabilitiesScreen
import com.example.features.settings.ApiUsageMonitorScreen
import com.example.features.agents.AgentActivityBar
import com.example.features.agents.AgentCenterScreen
import com.example.features.agents.LiveAgentWorkspaceScreen
import com.example.features.settings.GoogleSyncScreen
import com.example.features.settings.LanguageSettingsScreen
import com.example.features.settings.PermissionsScreen
import com.example.features.settings.PersonalitySettingsScreen
import com.example.features.settings.PrivacySecurityScreen
import com.example.features.settings.SelfDiagnosticsScreen
import com.example.features.settings.SettingsHubScreen
import com.example.features.settings.CustomVoiceScreen
import com.example.features.settings.VoiceSettingsScreen
import com.example.features.tools.ApplicationManagerScreen
import com.example.features.tools.CodingWorkspaceScreen
import com.example.features.tools.DeviceControlScreen
import com.example.features.tools.FilesAndDownloadsScreen
import com.example.features.tools.FloatingBubbleSettingsScreen
import com.example.features.tools.MediaStudioScreen
import com.example.features.tools.MemoryAndHistoryScreen
import com.example.features.office.AgentsAndOfficeScreen
import com.example.features.tools.ModesScreen
import com.example.features.tools.ScreenObservationScreen
import com.example.features.tools.TutorialConfiguratorScreen
import com.example.features.vision.VisualLensScreen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassDock
import com.example.ui.components.LiquidGlassNavItem
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraCard
import com.example.ui.components.nyvoraGlassTextFieldColors
import androidx.compose.runtime.CompositionLocalProvider
import com.example.ui.components.LocalNyvoraBackgroundProvided
import com.example.ui.components.LocalNyvoraLandmarkConfig
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.LocalNyvoraGlassPalette
import com.example.ui.theme.LocalNyvoraReducedMotion
import com.example.ui.theme.NyvoraBackground
import com.example.ui.theme.NyvoraTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var pendingNavigationTarget by mutableStateOf<String?>(null)
    private var pendingActionRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // REQUIRED: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        pendingNavigationTarget = intent?.getStringExtra("navigate_to")
        pendingActionRequest = intent?.getStringExtra("action_request")

        setContent {
            NyvoraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = NyvoraBackground
                ) {
                    NyvoraAppRoot(
                        initialNavigationTarget = pendingNavigationTarget,
                        pendingActionRequest = pendingActionRequest,
                        onNavigationTargetConsumed = { pendingNavigationTarget = null },
                        onActionRequestConsumed = { pendingActionRequest = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("navigate_to")?.let { pendingNavigationTarget = it }
        intent.getStringExtra("action_request")?.let { pendingActionRequest = it }
    }
}

@Composable
fun NyvoraAppRoot(
    initialNavigationTarget: String? = null,
    pendingActionRequest: String? = null,
    onNavigationTargetConsumed: () -> Unit = {},
    onActionRequestConsumed: () -> Unit = {},
    viewModel: NyvoraViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route ?: NyvoraRoutes.SPLASH
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val avatarState by viewModel.avatarState.collectAsStateWithLifecycle()
    val landmarkConfig by viewModel.landmarkConfig.collectAsStateWithLifecycle()

    // Refresh real permission states whenever returning from System Settings
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsAndTelemetry()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val navigateToTutorialSignal by viewModel.navigateToTutorialSignal.collectAsStateWithLifecycle()

    val isNavGraphReady = navBackStack != null
    LaunchedEffect(initialNavigationTarget, isNavGraphReady) {
        if (!initialNavigationTarget.isNullOrBlank() && isNavGraphReady) {
            navController.navigate(initialNavigationTarget) { launchSingleTop = true }
            onNavigationTargetConsumed()
        }
    }
    LaunchedEffect(navigateToTutorialSignal, isNavGraphReady) {
        if (navigateToTutorialSignal != null && isNavGraphReady) {
            navController.navigate(NyvoraRoutes.TUTORIAL_CONFIG) { launchSingleTop = true }
            viewModel.consumeTutorialNavigationSignal()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissionsAndTelemetry()
        if (!granted) {
            Toast.makeText(context, "Microphone permission is needed for voice input.", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissionsAndTelemetry()
        if (!granted) {
            Toast.makeText(context, "Camera permission is needed for Visual Lens.", Toast.LENGTH_SHORT).show()
        }
    }

    val genericPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.refreshPermissionsAndTelemetry()
    }

    var isSessionUnlocked by remember { mutableStateOf(false) }
    var appLockPinInput by remember { mutableStateOf("") }
    var appLockError by remember { mutableStateOf<String?>(null) }
    var failedPinAttempts by remember { mutableIntStateOf(0) }
    var pinLockoutUntilMs by remember { mutableLongStateOf(0L) }
    var pinLockoutRemainingSec by remember { mutableIntStateOf(0) }

    LaunchedEffect(pinLockoutUntilMs) {
        if (pinLockoutUntilMs <= 0L) {
            pinLockoutRemainingSec = 0
            return@LaunchedEffect
        }
        while (true) {
            val remainingMs = pinLockoutUntilMs - System.currentTimeMillis()
            if (remainingMs <= 0L) {
                pinLockoutRemainingSec = 0
                pinLockoutUntilMs = 0L
                failedPinAttempts = 0
                appLockError = null
                break
            }
            pinLockoutRemainingSec = ((remainingMs + 999L) / 1000L).toInt()
            delay(250L)
        }
    }

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            isSessionUnlocked = true
            appLockError = null
            failedPinAttempts = 0
            pinLockoutUntilMs = 0L
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.addSafTreeUri(uri)
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startMediaProjectionCapture(result.resultCode, data)
        } else {
            com.example.android.projection.ScreenCaptureCoordinator.markPermissionDenied()
            viewModel.refreshPermissionsAndTelemetry()
            Toast.makeText(context, "Screen sharing consent was cancelled.", Toast.LENGTH_SHORT).show()
        }
    }

    val launchScreenShareConsent: () -> Unit = {
        val currentCapture = com.example.android.projection.ScreenCaptureCoordinator.state.value
        if (currentCapture.isActive || currentCapture.isStarting) {
            Toast.makeText(context, "Screen sharing is already active.", Toast.LENGTH_SHORT).show()
        } else {
            runCatching {
                val mpm = context.getSystemService(MediaProjectionManager::class.java)
                if (mpm != null) {
                    mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
                } else {
                    com.example.android.projection.ScreenCaptureCoordinator.markPermissionDenied()
                    Toast.makeText(context, "Screen capture unavailable on this device.", Toast.LENGTH_SHORT).show()
                }
            }.onFailure {
                com.example.android.projection.ScreenCaptureCoordinator.markPermissionDenied()
                Toast.makeText(context, "Unable to launch screen sharing prompt.", Toast.LENGTH_SHORT).show()
            }
        }
        Unit
    }

    LaunchedEffect(pendingActionRequest) {
        when (pendingActionRequest) {
            "start_screen_share" -> {
                delay(180L)
                launchScreenShareConsent()
                onActionRequestConsumed()
            }
            "start_live_voice" -> {
                delay(180L)
                if (viewModel.voiceEngine.hasMicrophonePermission()) {
                    viewModel.startContinuousVoice()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                onActionRequestConsumed()
            }
            "open_chat_attachments" -> {
                delay(150L)
                navController.navigate(NyvoraRoutes.CHAT) { launchSingleTop = true }
                onActionRequestConsumed()
            }
        }
    }

    val requestRuntimePermission: (PermissionKind) -> Unit = { kind ->
        when (kind) {
            PermissionKind.MICROPHONE -> micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            PermissionKind.CAMERA -> cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            PermissionKind.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    genericPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermissionKind.CONTACTS -> genericPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            PermissionKind.PHONE_CALL -> genericPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
            PermissionKind.STORAGE_SAF -> safFolderLauncher.launch(null)
            else -> context.startActivity(viewModel.permissionMonitor.buildSettingsIntent(kind))
        }
    }

    val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val showBottomBar = currentRoute in NyvoraRoutes.bottomNavRoutes && !isImeVisible

    NyvoraTheme(themeMode = settings.themeMode) {
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val navItems = remember {
        listOf(
            LiquidGlassNavItem(NyvoraRoutes.HOME, "Home", Icons.Default.Home),
            LiquidGlassNavItem(NyvoraRoutes.LIVE_VOICE, "Live", Icons.Default.Mic),
            LiquidGlassNavItem(NyvoraRoutes.AGENTS, "Agents", Icons.Default.Apartment),
            LiquidGlassNavItem(NyvoraRoutes.MODES, "Modes", Icons.Default.AutoAwesome),
            LiquidGlassNavItem(NyvoraRoutes.CHAT, "Chat", Icons.AutoMirrored.Filled.Chat),
            LiquidGlassNavItem(NyvoraRoutes.TASK_PROGRESS, "Tasks", Icons.Default.TaskAlt),
            LiquidGlassNavItem(NyvoraRoutes.SETTINGS_HUB, "Settings", Icons.Default.Settings)
        )
    }
    NyvoraAvatarBackgroundShell(
        avatarState = avatarState,
        animationIntensity = settings.avatarAnimationIntensity,
        forceRenderBackdrop = true,
        landmarkConfig = landmarkConfig
    ) {
        CompositionLocalProvider(
            LocalNyvoraBackgroundProvided provides true,
            LocalNyvoraLandmarkConfig provides landmarkConfig
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    val agentActivityEvents by viewModel.agentActivityFeed.collectAsStateWithLifecycle()
                    if (showBottomBar) {
                        Column {
                            AgentActivityBar(
                                events = agentActivityEvents,
                                onOpenAgentCenter = {
                                    navController.navigate(NyvoraRoutes.AGENT_CENTER) { launchSingleTop = true }
                                },
                                onClear = { viewModel.clearAgentActivity() }
                            )
                            LiquidGlassDock(
                                items = navItems,
                                currentRoute = currentRoute,
                                onSelect = { route ->
                                    if (currentRoute != route) {
                                        navController.navigate(route) {
                                            popUpTo(NyvoraRoutes.HOME) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = NyvoraRoutes.SPLASH,
                    modifier = Modifier.padding(innerPadding),
                    enterTransition = {
                        if (reducedMotion) EnterTransition.None
                        else fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 16 } +
                            scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.985f)
                    },
                    exitTransition = {
                        if (reducedMotion) ExitTransition.None
                        else fadeOut(tween(180, easing = FastOutSlowInEasing))
                    },
                    popEnterTransition = {
                        if (reducedMotion) EnterTransition.None
                        else fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 16 }
                    },
                    popExitTransition = {
                        if (reducedMotion) ExitTransition.None
                        else fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 16 }
                    }
                ) {
            composable(NyvoraRoutes.SPLASH) {
                SplashScreen(
                    onboardingCompleted = settings.onboardingCompleted,
                    onContinue = { target ->
                        navController.navigate(target) {
                            popUpTo(NyvoraRoutes.SPLASH) { inclusive = true }
                        }
                    }
                )
            }
            composable(NyvoraRoutes.WELCOME) {
                WelcomeSetupScreen(
                    viewModel = viewModel,
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onFinishSetup = {
                        navController.navigate(NyvoraRoutes.HOME) {
                            popUpTo(NyvoraRoutes.WELCOME) { inclusive = true }
                        }
                    }
                )
            }
            composable(NyvoraRoutes.HOME) {
                HomeScreen(
                    viewModel = viewModel,
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } },
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onRequestOverlayPermission = {
                        context.startActivity(viewModel.permissionMonitor.buildSettingsIntent(PermissionKind.OVERLAY))
                    }
                )
            }
            composable(NyvoraRoutes.LIVE_VOICE) {
                LiveVoiceScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } },
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                )
            }
            composable(NyvoraRoutes.AGENTS) {
                AgentsAndOfficeScreen(
                    viewModel = viewModel,
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } }
                )
            }
            composable(NyvoraRoutes.MODES) {
                ModesScreen(
                    viewModel = viewModel,
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } }
                )
            }
            composable(NyvoraRoutes.CHAT) {
                ChatScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } },
                    onRequestScreenShare = launchScreenShareConsent,
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                )
            }
            composable(NyvoraRoutes.AVATAR) {
                AnimatedAvatarScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.TASK_PROGRESS) {
                TaskProgressScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.APPS) {
                ApplicationManagerScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } }
                )
            }
            composable(NyvoraRoutes.SCREEN_OBSERVATION) {
                ScreenObservationScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onRequestScreenShare = launchScreenShareConsent,
                    onOpenAccessibilitySettings = {
                        context.startActivity(viewModel.permissionMonitor.buildSettingsIntent(PermissionKind.ACCESSIBILITY))
                    }
                )
            }
            composable(NyvoraRoutes.BUBBLE_SETTINGS) {
                FloatingBubbleSettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onRequestOverlayPermission = {
                        context.startActivity(viewModel.permissionMonitor.buildSettingsIntent(PermissionKind.OVERLAY))
                    }
                )
            }
            composable(NyvoraRoutes.DEVICE_CONTROL) {
                DeviceControlScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.TUTORIAL_CONFIG) {
                TutorialConfiguratorScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.FILES) {
                FilesAndDownloadsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenSafFolderPicker = { safFolderLauncher.launch(null) }
                )
            }
            composable(NyvoraRoutes.MEMORY) {
                MemoryAndHistoryScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } }
                )
            }
            composable(NyvoraRoutes.SETTINGS_HUB) {
                SettingsHubScreen(
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } },
                    themeMode = settings.themeMode,
                    onThemeModeChange = { viewModel.setThemeMode(it) }
                )
            }
            composable(NyvoraRoutes.VOICE_SETTINGS) {
                VoiceSettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenCustomVoice = { navController.navigate(NyvoraRoutes.CUSTOM_VOICE) { launchSingleTop = true } }
                )
            }
            composable(NyvoraRoutes.CUSTOM_VOICE) {
                CustomVoiceScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.PERSONALITY_SETTINGS) {
                PersonalitySettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable(NyvoraRoutes.LANGUAGE_SETTINGS) {
                LanguageSettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable(NyvoraRoutes.PERMISSIONS) {
                PermissionsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onRequestRuntimePermission = requestRuntimePermission,
                    onRequestScreenShare = launchScreenShareConsent
                )
            }
            composable(NyvoraRoutes.API_USAGE) {
                ApiUsageMonitorScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable(NyvoraRoutes.PRIVACY_SECURITY) {
                PrivacySecurityScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable(NyvoraRoutes.ADVANCED_SETTINGS) {
                AdvancedSettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable(NyvoraRoutes.ABOUT) {
                AboutNyvoraScreen(onBack = { navController.popBackStack() })
            }
            composable(NyvoraRoutes.VISUAL_LENS) {
                VisualLensScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onRequestCameraPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenVisualMemories = {
                        navController.navigate(NyvoraRoutes.VISUAL_MEMORIES) { launchSingleTop = true }
                    }
                )
            }
            composable(NyvoraRoutes.NOTES_REMINDERS) {
                NotesAndRemindersScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.VISUAL_MEMORIES) {
                VisualMemoriesScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenVisualLens = {
                        navController.navigate(NyvoraRoutes.VISUAL_LENS) { launchSingleTop = true }
                    }
                )
            }
            composable(NyvoraRoutes.AI_PROVIDERS) {
                AiProvidersAndCapabilitiesScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.DIAGNOSTICS) {
                SelfDiagnosticsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.AGENT_CENTER) {
                AgentCenterScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenWorkspace = { navController.navigate(NyvoraRoutes.AGENT_WORKSPACE) { launchSingleTop = true } }
                )
            }
            composable(NyvoraRoutes.AGENT_WORKSPACE) {
                LiveAgentWorkspaceScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.MEDIA_STUDIO) {
                MediaStudioScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(NyvoraRoutes.CODING_WORKSPACE) {
                CodingWorkspaceScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenAgentWorkspace = {
                        navController.navigate(NyvoraRoutes.AGENT_WORKSPACE) { launchSingleTop = true }
                    }
                )
            }
            composable(NyvoraRoutes.GOOGLE_SYNC) {
                GoogleSyncScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
        }
        }
        }

        // Optional local App Lock protecting ARMAN JARVIS itself (never claims third-party app locking)
        val shouldShowLockGate = settings.appLockEnabled && settings.appLockPinHash.isNotBlank() && !isSessionUnlocked
        if (shouldShowLockGate) {
            Surface(
                color = palette.dialogScrim,
                modifier = Modifier.fillMaxSize().testTag("app_lock_overlay")
            ) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize().padding(24.dp)
                ) {
                    NyvoraCard(
                        containerColor = palette.surfaceDialog,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = palette.accent)
                            Text("ARMAN JARVIS Locked", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text(
                                "Enter your local PIN or confirm device credential to unlock.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                            OutlinedTextField(
                                value = appLockPinInput,
                                onValueChange = { if (it.length <= 8) appLockPinInput = it.filter(Char::isDigit) },
                                label = { Text("PIN") },
                                singleLine = true,
                                enabled = pinLockoutRemainingSec == 0,
                                visualTransformation = PasswordVisualTransformation(),
                                colors = nyvoraGlassTextFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("app_lock_pin_input")
                            )
                            if (pinLockoutRemainingSec > 0) {
                                Text(
                                    "Too many incorrect attempts. Try again in ${pinLockoutRemainingSec}s or use Device Credential.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.error,
                                    modifier = Modifier.testTag("app_lock_cooldown_text")
                                )
                            } else if (!appLockError.isNullOrBlank()) {
                                Text(appLockError!!, style = MaterialTheme.typography.bodySmall, color = palette.error)
                            }
                            LiquidGlassButton(
                                onClick = {
                                    if (pinLockoutRemainingSec > 0) return@LiquidGlassButton
                                    if (viewModel.verifyAppLockPin(appLockPinInput)) {
                                        isSessionUnlocked = true
                                        appLockPinInput = ""
                                        appLockError = null
                                        failedPinAttempts = 0
                                        pinLockoutUntilMs = 0L
                                    } else {
                                        failedPinAttempts += 1
                                        appLockPinInput = ""
                                        if (failedPinAttempts >= 5) {
                                            pinLockoutUntilMs = System.currentTimeMillis() + 30_000L
                                            appLockError = null
                                        } else {
                                            val left = 5 - failedPinAttempts
                                            appLockError = "Incorrect PIN. $left attempt(s) left before 30s cooldown."
                                        }
                                    }
                                },
                                enabled = pinLockoutRemainingSec == 0,
                                modifier = Modifier.fillMaxWidth().testTag("app_lock_unlock_btn")
                            ) {
                                Text(if (pinLockoutRemainingSec > 0) "Locked (${pinLockoutRemainingSec}s)" else "Unlock")
                            }
                            if (viewModel.appSecurityManager.isDeviceCredentialSecure()) {
                                LiquidGlassTonalButton(
                                    onClick = {
                                        viewModel.appSecurityManager.createDeviceCredentialIntent()?.let {
                                            deviceCredentialLauncher.launch(it)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Use Device Credential")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
