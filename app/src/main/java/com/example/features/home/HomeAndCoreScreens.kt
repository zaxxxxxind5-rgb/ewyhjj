package com.example.features.home

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.common.FemaleVoiceCatalog
import com.example.core.media.ChatMediaManager
import com.example.core.media.PendingChatAttachment
import com.example.core.media.formatDurationMmSs
import com.example.core.security.AppCheckStatus
import com.example.data.ai.ResponseOrchestrationMode
import com.example.domain.models.AgentPhase
import com.example.domain.orchestration.TaskNodeStatus
import com.example.domain.orchestration.WorkspaceRunSnapshot
import com.example.features.main.NyvoraViewModel
import com.example.features.office.LiveAgentOfficePreviewCard
import com.example.features.office.buildLiveOfficeSnapshots
import com.example.ui.components.AvatarLandmarkConfig
import com.example.ui.components.nyvoraGlassChipColors
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogShape
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.voice.VoiceRecorderPhase
import com.example.voice.VoiceRecorderUiState
import com.example.ui.components.GlassMaterial
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassIconButton
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.LiveWaveformBar
import com.example.ui.components.NyvoraAnimatedAvatar
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.displayLabel
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraBackground
import com.example.ui.theme.NyvoraBlue
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraErrorSoft
import com.example.ui.theme.NyvoraGlassTintBlue
import com.example.ui.theme.NyvoraSky
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraWarning
import com.example.ui.theme.NyvoraWarningSoft
import com.example.voice.AvatarExpression
import com.example.voice.LipSyncSourceMode
import com.example.voice.VoiceTransportMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

// 1. SPLASH SCREEN
@Composable
fun SplashScreen(
    onboardingCompleted: Boolean,
    onContinue: (String) -> Unit
) {
    LaunchedEffect(onboardingCompleted) {
        delay(950)
        onContinue(if (onboardingCompleted) NyvoraRoutes.HOME else NyvoraRoutes.WELCOME)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 48.dp)
            .testTag("liquid_glass_splash"),
        contentAlignment = Alignment.BottomCenter
    ) {
        LiquidGlassSurface(
            shape = RoundedCornerShape(30.dp),
            material = GlassMaterial.FLOATING,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp)
            ) {
                Text(
                    text = "NYVORA",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Personal Liquid Glass AI Ecosystem",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                StatusPill(
                    label = if (AppCheckStatus.isInitialized) "App Check Verified" else "Initializing Security",
                    tone = if (AppCheckStatus.isInitialized) PillTone.SUCCESS else PillTone.BLUE
                )
            }
        }
    }
}

// 2. WELCOME & SETUP SCREEN
@Composable
fun WelcomeSetupScreen(
    viewModel: NyvoraViewModel,
    onRequestMicPermission: () -> Unit,
    onFinishSetup: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var nameInput by remember(settings.userName) { mutableStateOf(settings.userName) }

    NyvoraAvatarBackgroundShell {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                NyvoraAnimatedAvatar(
                    avatarState = viewModel.avatarState.collectAsStateWithLifecycle().value,
                    size = 132.dp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Welcome to NYVORA",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "A calm, female-voiced autonomous AI agent designed for your Xiaomi 13 Lite. Speak naturally in Urdu, Roman Urdu, Hindi, or English.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        item {
            NyvoraCard {
                Text("Personalize Your Greeting", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Your Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("welcome_name_input"),
                    colors = nyvoraGlassTextFieldColors()
                )
            }
        }

        item {
            NyvoraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Female Voice Profile", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Default: ${settings.selectedVoiceId} (Warm, Female)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LiquidGlassTonalButton(
                        onClick = { viewModel.voiceEngine.previewVoice(settings.selectedVoiceId) },
                        modifier = Modifier.testTag("welcome_preview_voice_button")
                    ) {
                        Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Preview")
                    }
                }
            }
        }

        item {
            NyvoraCard {
                Text("Core Permissions", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Grant Microphone access to talk with NYVORA. You can configure Accessibility, Overlay, and Screen Sharing anytime from Permissions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StatusPill(
                        label = if (perms.microphoneGranted) "Microphone Granted" else "Microphone Needed",
                        tone = if (perms.microphoneGranted) PillTone.SUCCESS else PillTone.WARNING
                    )
                    if (!perms.microphoneGranted) {
                        LiquidGlassTonalButton(
                            onClick = onRequestMicPermission,
                            tintColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.testTag("welcome_grant_mic_button")
                        ) {
                            Text("Allow Mic")
                        }
                    }
                }
            }
        }

        item {
            LiquidGlassButton(
                onClick = {
                    scope.launch {
                        viewModel.prefsRepo.setUserName(nameInput)
                        viewModel.prefsRepo.setOnboardingCompleted(true)
                        onFinishSetup()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("welcome_continue_button"),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text("Enter NYVORA Workspace", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
    }
}

// 3. HOME SCREEN
@Composable
fun HomeScreen(
    viewModel: NyvoraViewModel,
    onNavigate: (String) -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val avatarState by viewModel.avatarState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val recentTasks by viewModel.taskHistory.collectAsStateWithLifecycle()
    val overlayRunning by viewModel.overlayRunning.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val activeWorkspaceRun by viewModel.activeWorkspaceRun.collectAsStateWithLifecycle()
    val workspaceRunHistory by viewModel.workspaceRunHistory.collectAsStateWithLifecycle()
    val agentStatuses by viewModel.agentStatuses.collectAsStateWithLifecycle()
    val agentTasks by viewModel.agentTasks.collectAsStateWithLifecycle()
    val allAgents by viewModel.allAgents.collectAsStateWithLifecycle()
    val officeSpecialists = remember(allAgents) { viewModel.getAllSpecialistSpecs() }
    val officeSnapshots = remember(officeSpecialists, activeWorkspaceRun, workspaceRunHistory, agentStatuses, agentTasks) {
        buildLiveOfficeSnapshots(
            specialists = officeSpecialists,
            activeRun = activeWorkspaceRun,
            runHistory = workspaceRunHistory,
            agentStatuses = agentStatuses,
            agentTasks = agentTasks
        )
    }

    var quickCommand by remember { mutableStateOf("") }

    val greeting = remember(settings.userName) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val salutation = when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
        "$salutation, ${settings.userName}"
    }

    NyvoraAvatarBackgroundShell {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val characterWindowHeight = (maxHeight * 0.40f).coerceIn(120.dp, 316.dp)

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Slim translucent Liquid Glass top bar — keeps upper-center character face completely clear
                item {
                    LiquidGlassSurface(
                        tintColor = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(22.dp),
                        borderColor = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "NYVORA",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = greeting,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusPill(
                                    label = "Mic: ${voiceState.micStatusLabel}",
                                    tone = when {
                                        voiceState.isMicrophoneMuted -> PillTone.ERROR
                                        voiceState.isMicrophoneRecording || voiceState.isListening -> PillTone.SUCCESS
                                        voiceState.isAssistantSpeaking -> PillTone.BLUE
                                        else -> PillTone.NEUTRAL
                                    }
                                )
                                StatusPill(
                                    label = settings.selectedVoiceId,
                                    tone = PillTone.BLUE
                                )
                                LiquidGlassIconButton(
                                    onClick = { onNavigate(NyvoraRoutes.PERMISSIONS) },
                                    modifier = Modifier.testTag("home_permissions_shortcut")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Security,
                                        contentDescription = "Permissions",
                                        tint = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                        }
                    }
                }

                // Open unobstructed showcase space so the clear animated female AI character shines behind Home
                item {
                    Spacer(modifier = Modifier.height(characterWindowHeight))
                }

                // Lightweight Liquid Glass Voice & Command Dock
                item {
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(26.dp),
                        tintColor = MaterialTheme.colorScheme.surface,
                        borderColor = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LiquidGlassSurface(
                                    tintColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(50),
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.clickable { onNavigate(NyvoraRoutes.AVATAR) }
                                ) {
                                    Text(
                                        text = avatarState.expression.displayLabel(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = if (activeTask.isRunning) activeTask.statusMessage else voiceState.statusNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            LiveWaveformBar(
                                levels = avatarState.waveformLevels,
                                isActive = voiceState.isMicrophoneRecording || voiceState.isAssistantSpeaking
                            )
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val activeVoice = voiceState.isConnected ||
                                    voiceState.isMicrophoneRecording ||
                                    voiceState.continuousConversationEnabled
                                LiquidGlassButton(
                                    onClick = {
                                        if (!perms.microphoneGranted) {
                                            onRequestMicPermission()
                                        } else if (activeVoice) {
                                            viewModel.voiceEngine.stopMicrophoneInputOnly()
                                        } else {
                                            if (voiceState.isMicrophoneMuted) {
                                                viewModel.toggleMuteVoice()
                                            }
                                            viewModel.startVoiceInteraction()
                                            onNavigate(NyvoraRoutes.LIVE_VOICE)
                                        }
                                    },
                                    isPrimary = !activeVoice,
                                    isDestructive = false,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("home_main_mic_button")
                                ) {
                                    Icon(
                                        imageVector = if (activeVoice) Icons.Default.Stop else Icons.Default.Mic,
                                        contentDescription = "Talk to NYVORA"
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (activeVoice) "Stop Mic" else "Talk to NYVORA", maxLines = 1)
                                }

                                LiquidGlassTonalButton(
                                    onClick = { viewModel.toggleMuteVoice() },
                                    tintColor = if (voiceState.isMicrophoneMuted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (voiceState.isMicrophoneMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.tertiary,
                                    borderColor = if (voiceState.isMicrophoneMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier
                                        .height(50.dp)
                                        .testTag("home_mic_mute_btn")
                                ) {
                                    Icon(
                                        imageVector = if (voiceState.isMicrophoneMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                        contentDescription = if (voiceState.isMicrophoneMuted) "Unmute Microphone" else "Mute Microphone"
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (voiceState.isMicrophoneMuted) "Unmute" else "Mute")
                                }

                                if (voiceState.isAssistantSpeaking || voiceState.isTtsPaused) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.togglePauseResumeAssistantSpeaking() },
                                        tintColor = if (voiceState.isTtsPaused) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        borderColor = MaterialTheme.colorScheme.tertiary,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(50.dp)
                                            .testTag("home_pause_speaking_button")
                                    ) {
                                        Icon(
                                            imageVector = if (voiceState.isTtsPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                            contentDescription = if (voiceState.isTtsPaused) "Resume Speaking" else "Pause Speaking"
                                        )
                                    }
                                    LiquidGlassButton(
                                        onClick = { viewModel.stopAssistantSpeaking() },
                                        isDestructive = true,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(50.dp)
                                            .testTag("home_stop_speaking_button")
                                    ) {
                                        Icon(Icons.Default.Stop, contentDescription = "Stop Speaking")
                                    }
                                }

                                if (activeTask.isRunning) {
                                    LiquidGlassButton(
                                        onClick = { viewModel.orchestrator.stopActiveTask() },
                                        isDestructive = true,
                                        modifier = Modifier
                                            .height(50.dp)
                                            .testTag("home_stop_task_button")
                                    ) {
                                        Icon(Icons.Default.Stop, contentDescription = "Stop Task")
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = quickCommand,
                                    onValueChange = { quickCommand = it },
                                    placeholder = { Text("Try: \"YouTube khol do\" or \"Open Settings\"") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.weight(1f).testTag("home_quick_command_input"),
                                    colors = nyvoraGlassTextFieldColors()
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                LiquidGlassIconButton(
                                    onClick = {
                                        if (quickCommand.isNotBlank()) {
                                            viewModel.submitTaskOrChat(quickCommand, runAsAgentTask = true)
                                            quickCommand = ""
                                            onNavigate(NyvoraRoutes.TASK_PROGRESS)
                                        }
                                    },
                                    tintColor = NyvoraGlassTintBlue,
                                    modifier = Modifier.size(50.dp).testTag("home_quick_send_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Execute Task", tint = Color.White)
                                }
                            }
                        }
                    }
                }

                // Floating Bubble Quick Card
                item {
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.BubbleChart, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Floating Assistant Bubble", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    text = if (overlayRunning) "Active over apps" else if (perms.overlayGranted) "Ready to launch" else "Overlay permission required",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                    Switch(
                        checked = overlayRunning,
                        onCheckedChange = { enable ->
                            if (enable && !perms.overlayGranted) {
                                onRequestOverlayPermission()
                            } else {
                                viewModel.toggleFloatingBubble(enable)
                            }
                        },
                        modifier = Modifier.testTag("home_bubble_switch")
                    )
                }
            }
        }

            // Quick Action Cards Grid (2x3)
            item {
                LiquidGlassSurface(
                    tintColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    borderColor = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Text(
                        text = "Quick Actions",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                val actions = listOf(
                    Triple("Live Voice", Icons.Default.RecordVoiceOver, NyvoraRoutes.LIVE_VOICE),
                    Triple("Visual Lens", Icons.Default.CameraAlt, NyvoraRoutes.VISUAL_LENS),
                    Triple("Notes & Tasks", Icons.Default.StickyNote2, NyvoraRoutes.NOTES_REMINDERS),
                    Triple("Screen Share", Icons.Default.ScreenShare, NyvoraRoutes.SCREEN_OBSERVATION),
                    Triple("Video Setup", Icons.Default.SmartDisplay, NyvoraRoutes.TUTORIAL_CONFIG),
                    Triple("Apps", Icons.Default.Apps, NyvoraRoutes.APPS),
                    Triple("Device Control", Icons.Default.Devices, NyvoraRoutes.DEVICE_CONTROL),
                    Triple("Files & DL", Icons.Default.Download, NyvoraRoutes.FILES),
                    Triple("Memory", Icons.Default.AutoAwesome, NyvoraRoutes.MEMORY),
                    Triple("AI Models", Icons.Default.Tune, NyvoraRoutes.AI_PROVIDERS),
                    Triple("Permissions", Icons.Default.Security, NyvoraRoutes.PERMISSIONS),
                    Triple("Settings", Icons.Default.Settings, NyvoraRoutes.SETTINGS_HUB)
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    actions.chunked(3).forEach { rowItems ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowItems.forEach { (label, icon, route) ->
                                QuickActionTile(
                                    label = label,
                                    icon = icon,
                                    onClick = { onNavigate(route) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Compact Live AI Agent Office Preview
            item(key = "home_office_preview_item") {
                LiveAgentOfficePreviewCard(
                    snapshots = officeSnapshots,
                    onOpenOffice = { onNavigate(NyvoraRoutes.AGENTS) }
                )
            }

            // Recent Autonomous Tasks
            item {
                LiquidGlassSurface(
                    tintColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    borderColor = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Recent Tasks", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = "View All",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onNavigate(NyvoraRoutes.TASK_PROGRESS) }
                                .padding(4.dp)
                        )
                    }
                }
            }

            if (recentTasks.isEmpty()) {
                item {
                    NyvoraCard {
                        Text(
                            text = "No autonomous tasks yet. Try asking NYVORA to open YouTube, search a video, or adjust device settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(recentTasks.take(4), key = { it.id }) { task ->
                    NyvoraCard(
                        modifier = Modifier.clickable { onNavigate(NyvoraRoutes.TASK_PROGRESS) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = task.goalSummary.ifBlank { task.userPrompt },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPill(
                                label = task.status,
                                tone = when (task.status) {
                                    "COMPLETED" -> PillTone.SUCCESS
                                    "RUNNING" -> PillTone.BLUE
                                    "CANCELLED" -> PillTone.WARNING
                                    else -> PillTone.ERROR
                                }
                            )
                        }
                        if (task.resultSummary.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = task.resultSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        shape = RoundedCornerShape(20.dp),
        tintColor = MaterialTheme.colorScheme.surface,
        borderColor = MaterialTheme.colorScheme.outline,
        modifier = modifier
            .height(92.dp)
            .clickable(onClick = onClick)
            .testTag("quick_action_${label.lowercase().replace(" ", "_")}")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            LiquidGlassSurface(
                tintColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape,
                borderColor = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// 4. LIVE VOICE SCREEN
@Composable
fun LiveVoiceScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    onRequestMicPermission: () -> Unit
) {
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val avatarState by viewModel.avatarState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            NyvoraScreenTopBar(
                title = "Live Voice",
                subtitle = "Female Voice: ${settings.selectedVoiceId} (${settings.voiceStyle})",
                onBack = onBack,
                actions = {
                    LiquidGlassTonalButton(
                        onClick = { onNavigate(NyvoraRoutes.VOICE_SETTINGS) },
                        modifier = Modifier.padding(end = 8.dp).testTag("live_voice_settings_btn")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Voice Settings", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Voices")
                    }
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = when (voiceState.transportMode) {
                                VoiceTransportMode.GEMINI_LIVE -> "Gemini Live Audio Connected"
                                VoiceTransportMode.FALLBACK_SPEECH_TTS ->
                                    if (voiceState.continuousConversationEnabled) "Continuous Voice Active" else "Speech + Female TTS"
                                VoiceTransportMode.IDLE -> "Voice Standby"
                            },
                            tone = when (voiceState.transportMode) {
                                VoiceTransportMode.GEMINI_LIVE -> PillTone.SUCCESS
                                VoiceTransportMode.FALLBACK_SPEECH_TTS ->
                                    if (voiceState.continuousConversationEnabled) PillTone.BLUE else PillTone.WARNING
                                VoiceTransportMode.IDLE -> PillTone.NEUTRAL
                            }
                        )
                        StatusPill(
                            label = "Mic: ${voiceState.micStatusLabel}",
                            tone = when {
                                voiceState.isMuted -> PillTone.ERROR
                                voiceState.isListening -> PillTone.SUCCESS
                                voiceState.isSpeaking -> PillTone.BLUE
                                else -> PillTone.NEUTRAL
                            }
                        )
                    }
                }

                item {
                    NyvoraAnimatedAvatar(
                        avatarState = avatarState,
                        size = 136.dp,
                        animationIntensity = settings.avatarAnimationIntensity
                    )
                }

            item {
                LiveWaveformBar(
                    levels = avatarState.waveformLevels,
                    isActive = voiceState.isListening || voiceState.isSpeaking
                )
            }

            item {
                NyvoraCard {
                    Text("Live Transcript", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (voiceState.inputTranscript.isNotBlank()) "You: ${voiceState.inputTranscript}" else "You: (Speak naturally in Urdu, Roman Urdu, Hindi, or English)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (voiceState.outputTranscript.isNotBlank()) "NYVORA: ${voiceState.outputTranscript}" else "NYVORA: ${voiceState.statusNote}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    if (!voiceState.lastError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Note: ${voiceState.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraError
                        )
                    }
                }
            }

            item {
                val isVoiceActive = voiceState.isConnected ||
                    voiceState.isMicrophoneRecording ||
                    voiceState.continuousConversationEnabled
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LiquidGlassButton(
                        onClick = {
                            if (!perms.microphoneGranted) {
                                onRequestMicPermission()
                            } else if (isVoiceActive) {
                                viewModel.voiceEngine.stopMicrophoneInputOnly()
                            } else {
                                viewModel.startVoiceInteraction()
                            }
                        },
                        modifier = Modifier.weight(1f).height(54.dp).testTag("live_voice_primary_btn")
                    ) {
                        Icon(
                            if (isVoiceActive) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isVoiceActive) "Stop Mic" else "Gemini Live", maxLines = 1)
                    }

                    LiquidGlassTonalButton(
                        onClick = {
                            if (!perms.microphoneGranted) {
                                onRequestMicPermission()
                            } else if (voiceState.continuousConversationEnabled && voiceState.transportMode == VoiceTransportMode.FALLBACK_SPEECH_TTS) {
                                viewModel.voiceEngine.stopMicrophoneInputOnly()
                            } else {
                                viewModel.startContinuousVoice()
                            }
                        },
                        modifier = Modifier.weight(1f).height(54.dp).testTag("live_voice_fallback_btn")
                    ) {
                        Icon(Icons.Default.GraphicEq, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (voiceState.continuousConversationEnabled && voiceState.transportMode == VoiceTransportMode.FALLBACK_SPEECH_TTS) {
                                "Pause Mic"
                            } else {
                                "Continuous Voice"
                            },
                            maxLines = 1
                        )
                    }
                }
            }

            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LiquidGlassTonalButton(
                        onClick = { viewModel.toggleMuteVoice() },
                        tintColor = if (voiceState.isMicrophoneMuted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (voiceState.isMicrophoneMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.tertiary,
                        borderColor = if (voiceState.isMicrophoneMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.weight(1f).height(50.dp).testTag("live_voice_mute_btn")
                    ) {
                        Icon(
                            if (voiceState.isMicrophoneMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (voiceState.isMicrophoneMuted) "Unmute Mic" else "Mute Mic"
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (voiceState.isMicrophoneMuted) "Unmute Mic" else "Mute Mic", maxLines = 1)
                    }
                    if (voiceState.isAssistantSpeaking || voiceState.isSpeaking || voiceState.isTtsPaused) {
                        LiquidGlassTonalButton(
                            onClick = { viewModel.togglePauseResumeAssistantSpeaking() },
                            tintColor = if (voiceState.isTtsPaused) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerHigh,
                            borderColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f).height(50.dp).testTag("live_voice_pause_speaking_btn")
                        ) {
                            Icon(
                                imageVector = if (voiceState.isTtsPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (voiceState.isTtsPaused) "Resume Speaking" else "Pause Speaking"
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (voiceState.isTtsPaused) "Resume" else "Pause TTS", maxLines = 1)
                        }
                        LiquidGlassButton(
                            onClick = { viewModel.stopAssistantSpeaking() },
                            isDestructive = true,
                            modifier = Modifier.weight(1f).height(50.dp).testTag("live_voice_stop_speaking_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop Speaking")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop", maxLines = 1)
                        }
                    }
                }
                val isVoiceActive = voiceState.isConnected ||
                    voiceState.isMicrophoneRecording ||
                    voiceState.continuousConversationEnabled
                if (voiceState.isAssistantSpeaking || voiceState.isSpeaking || voiceState.isTtsPaused || isVoiceActive) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (voiceState.isAssistantSpeaking || voiceState.isSpeaking || voiceState.isTtsPaused) {
                            LiquidGlassTonalButton(
                                onClick = { viewModel.voiceEngine.interruptPlayback(resumeListeningIfContinuous = true) },
                                tintColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("live_voice_interrupt_btn")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Interrupt & Listen", maxLines = 1)
                            }
                        }
                        LiquidGlassTonalButton(
                            onClick = { viewModel.cancelVoiceSession() },
                            tintColor = NyvoraErrorSoft,
                            borderColor = NyvoraError.copy(alpha = 0.7f),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("live_voice_cancel_session_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Cancel Voice Session")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cancel Session", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
    }
}

// 5. CHAT SCREEN
@Composable
fun ChatScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    onRequestScreenShare: () -> Unit = {},
    onRequestMicPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val streaming by viewModel.streamingChatText.collectAsStateWithLifecycle()
    val isBusy by viewModel.isChatBusy.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val attachedBitmap by viewModel.chatAttachedBitmap.collectAsStateWithLifecycle()
    val pendingAttachments by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val recorderState by viewModel.voiceRecorderState.collectAsStateWithLifecycle()
    val pendingMemorySuggestion by viewModel.pendingMemorySuggestion.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val lastTone by viewModel.lastDetectedTone.collectAsStateWithLifecycle()
    val screenCapture by viewModel.screenCapture.collectAsStateWithLifecycle()
    val accessibilityConnected by viewModel.accessibilityConnected.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val timingMetrics by viewModel.timingMetrics.collectAsStateWithLifecycle()
    val pendingContinuableWork by viewModel.pendingContinuableWork.collectAsStateWithLifecycle()
    val lastResponseMeta by viewModel.lastResponseMeta.collectAsStateWithLifecycle()

    var input by remember { mutableStateOf("") }
    var agentMode by remember { mutableStateOf(true) }
    var speakReplies by remember { mutableStateOf(false) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(ChatMediaManager.MAX_MULTI_PHOTOS)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachChatPhotosFromUris(uris)
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachChatVideoFromUri(uri)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachChatDocumentFromUri(uri)
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachChatAudioFromUri(uri)
        }
    }

    LaunchedEffect(messages.size, streaming, attachedBitmap, pendingAttachments.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
        ) {
            NyvoraScreenTopBar(
                title = "NYVORA Chat",
                subtitle = if (agentMode) "Autonomous Agent + Multimodal Chat" else "Direct AI & Vision Conversation",
                onBack = onBack,
                actions = {
                    if (voiceState.isAssistantSpeaking || voiceState.isTtsPaused) {
                        LiquidGlassTonalButton(
                            onClick = { viewModel.togglePauseResumeAssistantSpeaking() },
                            tintColor = if (voiceState.isTtsPaused) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerHigh,
                            borderColor = MaterialTheme.colorScheme.tertiary,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 4.dp).testTag("chat_pause_speaking_btn")
                        ) {
                            Icon(
                                imageVector = if (voiceState.isTtsPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (voiceState.isTtsPaused) "Resume TTS" else "Pause TTS",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (voiceState.isTtsPaused) "Resume" else "Pause", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassButton(
                            onClick = { viewModel.stopAssistantSpeaking() },
                            isDestructive = true,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 6.dp).testTag("chat_stop_speaking_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop Speaking", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop TTS", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    LiquidGlassTonalButton(
                        onClick = { agentMode = !agentMode },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 6.dp).testTag("chat_mode_toggle")
                    ) {
                        Text(if (agentMode) "Agent ON" else "Chat Only", style = MaterialTheme.typography.labelMedium)
                    }
                }
            )

            // Compact Multi-AI Orchestration Chips + Response Intelligence Indicator
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val activeMode = ResponseOrchestrationMode.fromId(settings.orchestrationMode)
                ResponseOrchestrationMode.entries.forEach { mode ->
                    FilterChip(
                        selected = activeMode == mode,
                        onClick = { viewModel.setOrchestrationMode(mode) },
                        label = {
                            Text(
                                text = when (mode) {
                                    ResponseOrchestrationMode.FAST -> "Fast"
                                    ResponseOrchestrationMode.SMART -> "Smart AI"
                                    ResponseOrchestrationMode.DEEP_RESEARCH -> "Research"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.testTag("chat_orch_chip_${mode.id}")
                    )
                }
            }

            lastResponseMeta?.let { meta ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .testTag("chat_response_intel_indicator")
                ) {
                    val timing = buildString {
                        meta.ttftMs?.let { append("TTFT ${it}ms") }
                        if (meta.totalLatencyMs > 0L) {
                            if (isNotEmpty()) append(" • ")
                            append("Total ${meta.totalLatencyMs}ms")
                        }
                    }
                    val tags = buildList {
                        add(meta.modeLabel)
                        add(meta.categoryLabel)
                        if (meta.synthesized) add("Synthesized")
                        if (meta.usedWebSearch) add("Web Grounded")
                        if (timing.isNotBlank()) add(timing)
                    }.joinToString(" • ")
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(
                            text = tags,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (meta.contributors.isNotEmpty()) {
                            Text(
                                text = "Sources: ${meta.contributors.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        meta.fallbackNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = NyvoraWarning,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (settings.debugModeEnabled) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    val timingText = timingMetrics?.let { m ->
                        val firstTok = m.firstTokenMs?.let { "1stTok=${it}ms" } ?: ""
                        val stt = m.speechRecognitionMs?.let { "STT=${it}ms" } ?: ""
                        val aud = m.firstAudioMs?.let { "1stAud=${it}ms" } ?: ""
                        val tot = m.totalResponseMs?.let { "Total=${it}ms" } ?: ""
                        listOf("Route=${m.routeMode}", stt, firstTok, aud, tot)
                            .filter { it.isNotBlank() }
                            .joinToString(" • ")
                    } ?: "No timing trace yet"
                    Text(
                        text = "Debug • Model: ${settings.preferredAiModel} (${settings.aiSpeedMode}) • Tone: ${lastTone.label} • A11y: $accessibilityConnected\n$timingText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

        // Permission-gated memory suggestion banner (never silently saved)
        pendingMemorySuggestion?.let { suggestion ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Save to Personal Memory? (${suggestion.category})", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(suggestion.value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            onClick = { viewModel.acceptPendingMemorySuggestion() },
                            modifier = Modifier.testTag("chat_memory_accept")
                        ) { Text("Save Memory") }
                        LiquidGlassTonalButton(
                            onClick = { viewModel.dismissPendingMemorySuggestion() },
                            modifier = Modifier.testTag("chat_memory_dismiss")
                        ) { Text("Dismiss") }
                    }
                }
            }
        }

        // Pending continuable previous work banner
        pendingContinuableWork?.let { prevWork ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("chat_continue_work_card")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Previous Work Ready to Resume", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(prevWork, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            onClick = { viewModel.continuePendingWork(asAgentTask = agentMode) },
                            modifier = Modifier.testTag("chat_continue_work_btn")
                        ) { Text("Continue Task") }
                        LiquidGlassTonalButton(
                            onClick = { viewModel.dismissPendingContinuableWork() }
                        ) { Text("Dismiss") }
                    }
                }
            }
        }

        // Pending high-risk confirmation banner if active
        activeTask.pendingConfirmation?.let { pending ->
            Surface(
                color = NyvoraWarningSoft,
                border = BorderStroke(1.dp, NyvoraWarning),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Action Confirmation Required", style = MaterialTheme.typography.titleSmall, color = NyvoraWarning)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(pending.question, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(
                            onClick = { viewModel.orchestrator.resolveConfirmation(true) },
                            modifier = Modifier.testTag("chat_confirm_yes")
                        ) { Text("Approve") }
                        LiquidGlassTonalButton(
                            onClick = { viewModel.orchestrator.resolveConfirmation(false) },
                            modifier = Modifier.testTag("chat_confirm_no")
                        ) { Text("Cancel") }
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty() && streaming == null) {
                item {
                    NyvoraCard {
                        Text("Assalam-o-Alaikum! Main NYVORA hoon.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Speak or type in Urdu, Roman Urdu, Hindi, or English, or attach any screenshot/code error photo below for Gemini visual diagnosis.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                val isPlayingThis = !isUser && voiceState.activeSpokenMessageId == msg.id && voiceState.isSpeaking
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    LiquidGlassSurface(
                        tintColor = if (isUser) Color(0xCC1D5FE0) else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(
                            topStart = 22.dp,
                            topEnd = 22.dp,
                            bottomStart = if (isUser) 22.dp else 8.dp,
                            bottomEnd = if (isUser) 8.dp else 22.dp
                        ),
                        borderColor = if (isUser) Color(0xB893C5FD) else MaterialTheme.colorScheme.outline,
                        material = if (isUser) GlassMaterial.FLOATING else GlassMaterial.CARD,
                        modifier = Modifier.widthIn(max = 328.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = msg.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${msg.detectedLanguage} • ${msg.inputSource}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isUser) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!isUser) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(msg.content))
                                            Toast.makeText(context, "Copied response", Toast.LENGTH_SHORT).show()
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize().testTag("chat_msg_copy_${msg.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = "Copy response",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.tertiary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    }

                                    TextButton(
                                        onClick = {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, msg.content)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "Share NYVORA response"))
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize().testTag("chat_msg_share_${msg.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = "Share response",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.tertiary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    }

                                    LiquidGlassTonalButton(
                                        onClick = {
                                            viewModel.toggleSpeakChatMessage(
                                                messageId = msg.id,
                                                content = msg.content,
                                                languageCode = msg.detectedLanguage
                                            )
                                        },
                                        tintColor = if (isPlayingThis) NyvoraErrorSoft else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        borderColor = if (isPlayingThis) NyvoraError else MaterialTheme.colorScheme.outline,
                                        contentColor = if (isPlayingThis) NyvoraError else MaterialTheme.colorScheme.tertiary,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize().testTag("chat_msg_speak_${msg.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingThis) Icons.Default.Stop else Icons.Default.VolumeUp,
                                            contentDescription = if (isPlayingThis) "Stop reading message" else "Read message aloud",
                                            modifier = Modifier.size(16.dp),
                                            tint = if (isPlayingThis) NyvoraError else MaterialTheme.colorScheme.tertiary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (isPlayingThis) "Stop" else "Speak",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isPlayingThis) NyvoraError else MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!streaming.isNullOrBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        Text(
                            text = streaming ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (isBusy && streaming.isNullOrBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("NYVORA is thinking...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            if (!chatError.isNullOrBlank()) {
                item {
                    Surface(
                        color = NyvoraErrorSoft,
                        border = BorderStroke(1.dp, NyvoraError),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = chatError ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        // Clarification question banner when agent awaits user specification
        activeTask.clarificationQuestion?.let { clarification ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("chat_clarification_banner")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Clarification Needed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(clarification, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }

        // Liquid Glass composer bar anchored cleanly above keyboard + navigation bar
        LiquidGlassSurface(
            tintColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            borderColor = MaterialTheme.colorScheme.outline,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (pendingAttachments.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("chat_attached_preview")
                    ) {
                        items(pendingAttachments, key = { it.id }) { att ->
                            ChatAttachmentPreviewCard(
                                attachment = att,
                                onRemove = { viewModel.removePendingAttachment(att.id) }
                            )
                        }
                    }
                } else {
                    attachedBitmap?.let { bmp ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .testTag("chat_attached_preview")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(8.dp)
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Attached screenshot preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Screenshot / Image Ready", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        "Ask a question or tap Send for visual analysis",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.clearAttachedChatImage() },
                                    modifier = Modifier.testTag("chat_remove_image_btn")
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove attached image", tint = NyvoraError)
                                }
                            }
                        }
                    }
                }

                // Voice Note Recorder Control Bar when recording, paused, ready, or playing preview
                if (recorderState.phase != VoiceRecorderPhase.IDLE || !recorderState.errorMessage.isNullOrBlank()) {
                    VoiceNoteRecorderControlBar(
                        state = recorderState,
                        onPause = { viewModel.pauseVoiceNoteRecording() },
                        onResume = { viewModel.resumeVoiceNoteRecording() },
                        onStop = { viewModel.stopVoiceNoteRecording() },
                        onTogglePreview = { viewModel.toggleVoiceNotePreview() },
                        onCancelOrDelete = { viewModel.cancelAndDeleteVoiceNote() },
                        onAttach = {
                            viewModel.attachRecordedVoiceNote(
                                sendImmediately = false,
                                promptText = input,
                                speakReply = speakReplies
                            )
                        },
                        onSend = {
                            val promptCopy = input
                            input = ""
                            viewModel.attachRecordedVoiceNote(
                                sendImmediately = true,
                                promptText = promptCopy,
                                speakReply = speakReplies
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = speakReplies,
                            onCheckedChange = { speakReplies = it },
                            modifier = Modifier.testTag("chat_speak_switch")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Speak replies", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (screenCapture.isActive || accessibilityConnected) {
                            LiquidGlassTonalButton(
                                onClick = { viewModel.analyzeCurrentScreen() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("chat_analyze_screen_btn")
                            ) {
                                Icon(Icons.Default.ScreenShare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Screen", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (activeTask.isRunning) {
                            LiquidGlassTonalButton(
                                onClick = { onNavigate(NyvoraRoutes.TASK_PROGRESS) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("chat_view_task_btn")
                            ) {
                                Text("Step ${activeTask.currentStep}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        LiquidGlassIconButton(
                            onClick = { showAttachmentMenu = true },
                            modifier = Modifier.size(48.dp).testTag("chat_attach_image_btn")
                        ) {
                            Icon(
                                Icons.Default.AttachFile,
                                contentDescription = "Open multimodal attachment menu",
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        DropdownMenu(
                            expanded = showAttachmentMenu,
                            onDismissRequest = { showAttachmentMenu = false },
                            containerColor = nyvoraGlassDialogContainerColor(),
                            shape = RoundedCornerShape(22.dp),
                            tonalElevation = 0.dp,
                            modifier = Modifier.testTag("chat_attachment_menu")
                        ) {
                            DropdownMenuItem(
                                text = { Text("Screenshot", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.Screenshot, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                },
                                onClick = {
                                    showAttachmentMenu = false
                                    val captured = viewModel.requestChatScreenshotAttachment(onRequestScreenShare)
                                    if (captured) {
                                        Toast.makeText(context, "Screen frame attached", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.testTag("attach_opt_screenshot")
                            )
                            DropdownMenuItem(
                                text = { Text("Photo / Image", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                },
                                onClick = {
                                    showAttachmentMenu = false
                                    multiPhotoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("attach_opt_photo")
                            )
                            DropdownMenuItem(
                                text = { Text("File / Document", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                },
                                onClick = {
                                    showAttachmentMenu = false
                                    documentPickerLauncher.launch(arrayOf("*/*"))
                                },
                                modifier = Modifier.testTag("attach_opt_document")
                            )
                            DropdownMenuItem(
                                text = { Text("Video", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                },
                                onClick = {
                                    showAttachmentMenu = false
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier.testTag("attach_opt_video")
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            DropdownMenuItem(
                                text = { Text("Record Voice Note", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                },
                                onClick = {
                                    showAttachmentMenu = false
                                    if (!viewModel.startVoiceNoteRecording()) {
                                        onRequestMicPermission()
                                    }
                                },
                                modifier = Modifier.testTag("attach_opt_audio_record")
                            )
                            DropdownMenuItem(
                                text = { Text("Pick Audio File", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.AudioFile, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                },
                                onClick = {
                                    showAttachmentMenu = false
                                    audioPickerLauncher.launch(arrayOf("audio/*"))
                                },
                                modifier = Modifier.testTag("attach_opt_audio_file")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            val hintText = when {
                                pendingAttachments.any { it is PendingChatAttachment.Audio } -> "Add note for audio or tap Send..."
                                pendingAttachments.any { it is PendingChatAttachment.Video } -> "Ask about this video..."
                                pendingAttachments.any { it is PendingChatAttachment.Document } -> "Ask about attached document..."
                                pendingAttachments.isNotEmpty() || attachedBitmap != null -> "Ask about attached media..."
                                else -> "Message NYVORA..."
                            }
                            Text(hintText)
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.weight(1f).testTag("chat_message_input"),
                        colors = nyvoraGlassTextFieldColors()
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val canSend = input.isNotBlank() || pendingAttachments.isNotEmpty() || attachedBitmap != null
                    LiquidGlassIconButton(
                        onClick = {
                            if (canSend) {
                                viewModel.submitTaskOrChat(input, runAsAgentTask = agentMode, speakReply = speakReplies)
                                input = ""
                            }
                        },
                        enabled = canSend,
                        tintColor = if (canSend) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.size(50.dp).testTag("chat_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ChatAttachmentPreviewCard(
    attachment: PendingChatAttachment,
    onRemove: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.widthIn(min = 190.dp, max = 260.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(8.dp)
        ) {
            val previewBitmap = when (attachment) {
                is PendingChatAttachment.Screenshot -> attachment.bitmap
                is PendingChatAttachment.Photos -> attachment.items.firstOrNull()?.bitmap
                is PendingChatAttachment.Video -> attachment.keyframes.firstOrNull()
                else -> null
            }
            if (previewBitmap != null && !previewBitmap.isRecycled) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "${attachment.kind.label} preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (attachment) {
                                is PendingChatAttachment.Document -> Icons.Default.Description
                                is PendingChatAttachment.Audio -> Icons.Default.AudioFile
                                is PendingChatAttachment.Video -> Icons.Default.Videocam
                                is PendingChatAttachment.Screenshot -> Icons.Default.Screenshot
                                is PendingChatAttachment.Photos -> Icons.Default.PhotoLibrary
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = attachment.displayTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = attachment.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(40.dp).testTag("chat_remove_image_btn")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Remove attachment", tint = NyvoraError, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun VoiceNoteRecorderControlBar(
    state: VoiceRecorderUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onTogglePreview: () -> Unit,
    onCancelOrDelete: () -> Unit,
    onAttach: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (state.phase == VoiceRecorderPhase.RECORDING) NyvoraError else MaterialTheme.colorScheme.tertiary
        ),
        modifier = Modifier.fillMaxWidth().testTag("voice_recorder_bar")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                when (state.phase) {
                                    VoiceRecorderPhase.RECORDING -> NyvoraError
                                    VoiceRecorderPhase.PAUSED -> Color(0xFFF59E0B)
                                    VoiceRecorderPhase.READY, VoiceRecorderPhase.PLAYING -> Color(0xFF10B981)
                                    VoiceRecorderPhase.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${state.phase.label} • ${formatDurationMmSs(state.durationMs)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (state.phase == VoiceRecorderPhase.PLAYING) {
                    Text(
                        text = "Preview ${formatDurationMmSs(state.playbackPositionMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            if (state.phase == VoiceRecorderPhase.RECORDING) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { state.amplitudeRatio.coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                    color = NyvoraError
                )
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = NyvoraError
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                when (state.phase) {
                    VoiceRecorderPhase.RECORDING -> {
                        LiquidGlassTonalButton(
                            onClick = onPause,
                            modifier = Modifier.weight(1f).testTag("recorder_pause_btn")
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = "Pause recording", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pause", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassButton(
                            onClick = onStop,
                            modifier = Modifier.weight(1f).testTag("recorder_stop_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop recording", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassTonalButton(
                            onClick = onCancelOrDelete,
                            tintColor = NyvoraErrorSoft,
                            borderColor = NyvoraError,
                            contentColor = NyvoraError,
                            modifier = Modifier.testTag("recorder_cancel_btn")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel & discard recording", modifier = Modifier.size(16.dp), tint = NyvoraError)
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Cancel", style = MaterialTheme.typography.labelSmall, color = NyvoraError)
                        }
                    }
                    VoiceRecorderPhase.PAUSED -> {
                        LiquidGlassTonalButton(
                            onClick = onResume,
                            modifier = Modifier.weight(1f).testTag("recorder_resume_btn")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume recording", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Resume", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassButton(
                            onClick = onStop,
                            modifier = Modifier.weight(1f).testTag("recorder_stop_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop recording", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassTonalButton(
                            onClick = onCancelOrDelete,
                            tintColor = NyvoraErrorSoft,
                            borderColor = NyvoraError,
                            contentColor = NyvoraError,
                            modifier = Modifier.testTag("recorder_cancel_btn")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel & discard recording", modifier = Modifier.size(16.dp), tint = NyvoraError)
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Cancel", style = MaterialTheme.typography.labelSmall, color = NyvoraError)
                        }
                    }
                    VoiceRecorderPhase.READY, VoiceRecorderPhase.PLAYING -> {
                        LiquidGlassTonalButton(
                            onClick = onTogglePreview,
                            modifier = Modifier.weight(1f).testTag("recorder_preview_btn")
                        ) {
                            Icon(
                                if (state.phase == VoiceRecorderPhase.PLAYING) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = if (state.phase == VoiceRecorderPhase.PLAYING) "Stop preview" else "Preview recording",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (state.phase == VoiceRecorderPhase.PLAYING) "Stop" else "Preview", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassTonalButton(
                            onClick = onCancelOrDelete,
                            tintColor = NyvoraErrorSoft,
                            borderColor = NyvoraError,
                            contentColor = NyvoraError,
                            modifier = Modifier.testTag("recorder_delete_btn")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete recording", modifier = Modifier.size(16.dp), tint = NyvoraError)
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Delete", style = MaterialTheme.typography.labelSmall, color = NyvoraError)
                        }
                        LiquidGlassTonalButton(
                            onClick = onAttach,
                            modifier = Modifier.testTag("recorder_attach_btn")
                        ) {
                            Text("Attach", style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidGlassButton(
                            onClick = onSend,
                            modifier = Modifier.testTag("recorder_send_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice note", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Send", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    VoiceRecorderPhase.IDLE -> {
                        LiquidGlassTonalButton(
                            onClick = onCancelOrDelete,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }
    }
}

// 6. ANIMATED AVATAR SCREEN
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimatedAvatarScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val avatarState by viewModel.avatarState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val landmarkConfig by viewModel.landmarkConfig.collectAsStateWithLifecycle()
    val avatarContext = LocalContext.current

    var calibrationExpanded by remember { mutableStateOf(false) }
    var showLandmarkOverlay by remember { mutableStateOf(false) }
    var forcedBlink by remember { mutableStateOf(0f) }

    LaunchedEffect(forcedBlink) {
        if (forcedBlink > 0.1f) {
            kotlinx.coroutines.delay(260L)
            forcedBlink = 0f
        }
    }

    NyvoraAvatarBackgroundShell(
        landmarkConfig = landmarkConfig,
        showLandmarkOverlay = false
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            NyvoraScreenTopBar(
                title = "NYVORA Avatar",
                subtitle = "Adult Female Character & Audio-Synced Expression",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    NyvoraAnimatedAvatar(
                        avatarState = avatarState,
                        size = 236.dp,
                        animationIntensity = settings.avatarAnimationIntensity,
                        landmarkConfig = landmarkConfig,
                        showLandmarkOverlay = calibrationExpanded && showLandmarkOverlay,
                        forcedBlink = forcedBlink
                    )
                }

                item {
                    LiveWaveformBar(
                        levels = avatarState.waveformLevels,
                        isActive = avatarState.expression == AvatarExpression.SPEAKING || avatarState.expression == AvatarExpression.LISTENING
                    )
                }

                item {
                    NyvoraCard {
                        Text("Expression, Viseme & Gesture Rig", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                label = "Lip Sync: ${avatarState.lipSyncSourceMode.label}",
                                tone = if (avatarState.lipSyncSourceMode == LipSyncSourceMode.AUDIO_PCM_VISUALIZER) PillTone.SUCCESS else PillTone.BLUE
                            )
                            StatusPill(
                                label = "Gesture: ${avatarState.gestureCue.name.lowercase().replace("_", " ")}",
                                tone = PillTone.NEUTRAL
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = avatarState.rigNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Visual communication only: facial expressions reflect conversational tone cues and do not imply human feelings.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AvatarExpression.entries.forEach { expr ->
                                val selected = avatarState.expression == expr || avatarState.baseMoodExpression == expr
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.lipSyncController.setExpression(expr) },
                                    tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                    borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.testTag("avatar_expr_${expr.name.lowercase()}")
                                ) {
                                    Text(expr.displayLabel())
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LiquidGlassButton(
                                onClick = { viewModel.voiceEngine.previewVoice(settings.selectedVoiceId) },
                                modifier = Modifier.weight(1f).testTag("avatar_test_speech_btn")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Speech (${settings.selectedVoiceId})", maxLines = 1)
                            }
                            if (voiceState.isAssistantSpeaking || voiceState.isTtsPaused) {
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.togglePauseResumeAssistantSpeaking() },
                                    tintColor = if (voiceState.isTtsPaused) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    borderColor = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.testTag("avatar_pause_speech_btn")
                                ) {
                                    Icon(
                                        imageVector = if (voiceState.isTtsPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        contentDescription = if (voiceState.isTtsPaused) "Resume Speaking" else "Pause Speaking"
                                    )
                                }
                                LiquidGlassButton(
                                    onClick = { viewModel.stopAssistantSpeaking() },
                                    isDestructive = true,
                                    modifier = Modifier.testTag("avatar_stop_speech_btn")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop Speaking")
                                }
                            }
                        }
                    }
                }

                // Collapsible Developer Calibration Mode (never shown on normal Home screen)
                item {
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { calibrationExpanded = !calibrationExpanded }
                                    .testTag("avatar_calibration_toggle")
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Developer Facial Calibration",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        "Fine-tune normalized 1024×1024 eye/mouth landmarks & test gaze/blink",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    label = if (calibrationExpanded) "Open" else "Expand",
                                    tone = if (calibrationExpanded) PillTone.BLUE else PillTone.NEUTRAL
                                )
                            }

                            if (calibrationExpanded) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Show Landmark Debug Overlay",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Switch(
                                        checked = showLandmarkOverlay,
                                        onCheckedChange = { showLandmarkOverlay = it },
                                        modifier = Modifier.testTag("avatar_overlay_switch")
                                    )
                                }

                                Text(
                                    "Green: eye sockets/iris • Yellow: brows • Cyan: nose/seam • Orange: safe mouth cap • Red: chin",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Text("Eye Gaze & Blink Tests", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        Triple("Left", -1f, 0f),
                                        Triple("Right", 1f, 0f),
                                        Triple("Up", 0f, -1f),
                                        Triple("Down", 0f, 1f),
                                        Triple("Center", 0f, 0f)
                                    ).forEach { (label, gx, gy) ->
                                        LiquidGlassTonalButton(
                                            onClick = { viewModel.lipSyncController.setEyeGaze(gx, gy) },
                                            modifier = Modifier.testTag("avatar_gaze_${label.lowercase()}")
                                        ) {
                                            Text(label, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    LiquidGlassButton(
                                        onClick = { forcedBlink = 1f },
                                        modifier = Modifier.testTag("avatar_trigger_blink_btn")
                                    ) {
                                        Text("Test Blink", style = MaterialTheme.typography.labelSmall)
                                    }
                                }

                                CalibrationSlider(
                                    label = "Eye Horizontal Offset (${"%.3f".format(landmarkConfig.eyeOffsetU)})",
                                    value = landmarkConfig.eyeOffsetU,
                                    range = -0.04f..0.04f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(eyeOffsetU = it)) }

                                CalibrationSlider(
                                    label = "Eye Vertical Offset (${"%.3f".format(landmarkConfig.eyeOffsetV)})",
                                    value = landmarkConfig.eyeOffsetV,
                                    range = -0.04f..0.04f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(eyeOffsetV = it)) }

                                CalibrationSlider(
                                    label = "Eye Socket Scale (${"%.2f".format(landmarkConfig.eyeScale)}×)",
                                    value = landmarkConfig.eyeScale,
                                    range = 0.8f..1.25f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(eyeScale = it)) }

                                CalibrationSlider(
                                    label = "Mouth Vertical Offset (${"%.3f".format(landmarkConfig.mouthOffsetV)})",
                                    value = landmarkConfig.mouthOffsetV,
                                    range = -0.03f..0.03f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(mouthOffsetV = it)) }

                                CalibrationSlider(
                                    label = "Mouth Width Scale (${"%.2f".format(landmarkConfig.mouthScale)}×)",
                                    value = landmarkConfig.mouthScale,
                                    range = 0.8f..1.25f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(mouthScale = it)) }

                                CalibrationSlider(
                                    label = "Jaw Max Drop (${"%.3f".format(landmarkConfig.jawMaxDropV)}) • Cap ${"%.3f".format(landmarkConfig.maxSafeMouthBottomV)}",
                                    value = landmarkConfig.jawMaxDropV,
                                    range = 0.004f..0.024f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(jawMaxDropV = it)) }

                                CalibrationSlider(
                                    label = "Chin Boundary Offset (${"%.3f".format(landmarkConfig.chinBoundaryOffsetV)}) • Chin ${"%.3f".format(landmarkConfig.effectiveChinBottomV)}",
                                    value = landmarkConfig.chinBoundaryOffsetV,
                                    range = -0.02f..0.02f
                                ) { viewModel.updateLandmarkConfig(landmarkConfig.copy(chinBoundaryOffsetV = it)) }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    LiquidGlassButton(
                                        onClick = {
                                            viewModel.saveLandmarkConfig()
                                            Toast.makeText(avatarContext, "Calibration saved", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f).testTag("avatar_calibration_save")
                                    ) {
                                        Text("Save")
                                    }
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.resetLandmarkConfig() },
                                        modifier = Modifier.weight(1f).testTag("avatar_calibration_reset")
                                    ) {
                                        Text("Reset Defaults")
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

@Composable
private fun CalibrationSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// 7. AUTONOMOUS & MULTI-AGENT TASKS SCREEN
@Composable
fun TaskProgressScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val history by viewModel.taskHistory.collectAsStateWithLifecycle()
    val activeRun by viewModel.activeWorkspaceRun.collectAsStateWithLifecycle()
    val runHistory by viewModel.workspaceRunHistory.collectAsStateWithLifecycle()
    var newTaskPrompt by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("All") }
    var inspectedRun by remember { mutableStateOf<WorkspaceRunSnapshot?>(null) }

    val allRuns = remember(activeRun, runHistory) {
        buildList {
            if (activeRun != null) add(activeRun!!)
            addAll(runHistory.filter { it.planId != activeRun?.planId })
        }
    }

    val filteredRuns = remember(allRuns, statusFilter) {
        when (statusFilter) {
            "Running" -> allRuns.filter { it.overallStatus.isActive }
            "Pending" -> allRuns.filter { it.overallStatus == TaskNodeStatus.WAITING }
            "Completed" -> allRuns.filter { it.overallStatus == TaskNodeStatus.COMPLETED }
            "Failed" -> allRuns.filter { it.overallStatus == TaskNodeStatus.FAILED || it.overallStatus == TaskNodeStatus.BLOCKED }
            "Cancelled" -> allRuns.filter { it.overallStatus == TaskNodeStatus.CANCELLED }
            else -> allRuns
        }
    }

    val filteredHistory = remember(history, statusFilter) {
        when (statusFilter) {
            "Running" -> history.filter { it.status.equals("RUNNING", true) }
            "Pending" -> history.filter { it.status.equals("WAITING", true) || it.status.equals("PENDING", true) }
            "Completed" -> history.filter { it.status.equals("COMPLETED", true) }
            "Failed" -> history.filter { it.status.equals("FAILED", true) }
            "Cancelled" -> history.filter { it.status.equals("CANCELLED", true) }
            else -> history
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            NyvoraScreenTopBar(
                title = "Tasks & Executions",
                subtitle = "Observe • Plan • Execute • Verify",
                onBack = onBack
            )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                NyvoraCard {
                    Text("Launch New Autonomous Task", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newTaskPrompt,
                            onValueChange = { newTaskPrompt = it },
                            placeholder = { Text("e.g., Open YouTube, search Dr Israr Ahmed...") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("task_prompt_input")
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        LiquidGlassButton(
                            onClick = {
                                if (newTaskPrompt.isNotBlank()) {
                                    viewModel.submitTaskOrChat(newTaskPrompt, runAsAgentTask = true)
                                    newTaskPrompt = ""
                                }
                            },
                            modifier = Modifier.height(54.dp).testTag("task_run_button")
                        ) {
                            Text("Run")
                        }
                    }
                }
            }

            // Status Filter Chips
            item(key = "task_status_filters") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    listOf("All", "Running", "Pending", "Completed", "Failed", "Cancelled").forEach { label ->
                        FilterChip(
                            selected = statusFilter == label,
                            onClick = { statusFilter = label },
                            label = { Text(label) },
                            colors = nyvoraGlassChipColors(),
                            modifier = Modifier.testTag("task_filter_${label.lowercase()}")
                        )
                    }
                }
            }

            // Live Active Task Card
            item {
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Current Execution Cycle", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = activeTask.goalSummary.ifBlank { "No active task" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = activeTask.phase.name,
                            tone = when (activeTask.phase) {
                                AgentPhase.COMPLETED -> PillTone.SUCCESS
                                AgentPhase.FAILED, AgentPhase.CANCELLED -> PillTone.ERROR
                                AgentPhase.NEEDS_CONFIRMATION,
                                AgentPhase.NEEDS_CLARIFICATION,
                                AgentPhase.NEEDS_USER_INPUT,
                                AgentPhase.WAITING_FOR_PERMISSION -> PillTone.WARNING
                                AgentPhase.IDLE -> PillTone.NEUTRAL
                                else -> PillTone.BLUE
                            }
                        )
                    }

                    if (activeTask.isRunning) {
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { (activeTask.currentStep.toFloat() / activeTask.maxSteps.coerceAtLeast(1)).coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(activeTask.statusMessage, style = MaterialTheme.typography.bodyMedium)

                    activeTask.pendingConfirmation?.let { pending ->
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = NyvoraWarningSoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NyvoraWarning)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(pending.summary, style = MaterialTheme.typography.titleSmall, color = NyvoraWarning)
                                Text(pending.question, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LiquidGlassButton(onClick = { viewModel.orchestrator.resolveConfirmation(true) }) { Text("Confirm") }
                                    LiquidGlassTonalButton(onClick = { viewModel.orchestrator.resolveConfirmation(false) }) { Text("Reject") }
                                }
                            }
                        }
                    }

                    if (activeTask.isRunning) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LiquidGlassButton(
                            onClick = { viewModel.orchestrator.stopActiveTask() },
                            isDestructive = true,
                            modifier = Modifier.fillMaxWidth().testTag("task_stop_active_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Active Task")
                        }
                    } else if (activeTask.canResume) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LiquidGlassButton(
                            onClick = { viewModel.resumeActiveTaskCheckpoint() },
                            modifier = Modifier.fillMaxWidth().testTag("task_resume_checkpoint_btn")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume Saved Checkpoint")
                        }
                    }

                    if (activeTask.steps.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        activeTask.steps.forEach { step ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = if (step.verified) Icons.Default.CheckCircle else Icons.Default.TaskAlt,
                                    contentDescription = null,
                                    tint = if (step.verified) NyvoraSuccess else NyvoraBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Step ${step.stepIndex}: ${step.actionLabel} (${step.toolName})",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(step.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Multi-Agent Orchestration Runs Section
            item(key = "task_orchestration_header") {
                Text(
                    "Multi-Agent Orchestration Runs (${filteredRuns.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("tasks_orchestration_header")
                )
            }
            if (filteredRuns.isEmpty()) {
                item(key = "task_orchestration_empty") {
                    NyvoraCard {
                        Text(
                            text = if (statusFilter == "All") {
                                "No multi-agent orchestration runs yet. Launch complex goals in Live Agent Workspace or Agents tab."
                            } else {
                                "No orchestration runs matching \"$statusFilter\"."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(filteredRuns, key = { "run_${it.planId}" }) { run ->
                    NyvoraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { inspectedRun = run }
                            .testTag("task_run_card_${run.planId}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = run.objective,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPill(
                                label = "${run.overallStatus.label} • ${run.terminalCount}/${run.totalCount}",
                                tone = when (run.overallStatus) {
                                    TaskNodeStatus.COMPLETED -> PillTone.SUCCESS
                                    TaskNodeStatus.FAILED -> PillTone.ERROR
                                    TaskNodeStatus.BLOCKED, TaskNodeStatus.WAITING -> PillTone.WARNING
                                    TaskNodeStatus.CANCELLED -> PillTone.NEUTRAL
                                    else -> PillTone.BLUE
                                }
                            )
                        }
                        if (run.nodes.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { run.realProgressFraction },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                                color = if (run.failedCount > 0) NyvoraWarning else MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = run.nodes.joinToString(" • ") { it.agentName },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item {
                Text("Device Execution History (${filteredHistory.size})", style = MaterialTheme.typography.titleMedium)
            }

            if (filteredHistory.isEmpty()) {
                item(key = "task_history_empty") {
                    NyvoraCard {
                        Text(
                            text = if (statusFilter == "All") {
                                "No autonomous device tasks recorded yet."
                            } else {
                                "No device tasks matching \"$statusFilter\"."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(filteredHistory, key = { it.id }) { item ->
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.userPrompt, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(
                                label = "${item.status} • ${item.stepCount} steps",
                                tone = when (item.status) {
                                    "COMPLETED" -> PillTone.SUCCESS
                                    "FAILED" -> PillTone.ERROR
                                    "CANCELLED" -> PillTone.WARNING
                                    else -> PillTone.NEUTRAL
                                }
                            )
                        }
                        if (item.resultSummary.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(item.resultSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    }

    inspectedRun?.let { run ->
        AlertDialog(
            onDismissRequest = { inspectedRun = null },
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            title = { Text(run.objective, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        "Status: ${run.overallStatus.label} • ${run.terminalCount}/${run.totalCount} steps • ${run.complexity.label}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (run.verificationSummary.isNotBlank()) {
                        Text(run.verificationSummary, style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                    run.nodes.forEach { node ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "${node.agentName}: ${node.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    node.status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (node.status) {
                                        TaskNodeStatus.COMPLETED -> NyvoraSuccess
                                        TaskNodeStatus.FAILED -> NyvoraError
                                        TaskNodeStatus.BLOCKED -> NyvoraWarning
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                            val note = node.errorMessage ?: node.capabilityBlocker ?: node.outputText.take(140)
                            if (note.isNotBlank()) {
                                Text(note, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                when {
                    run.overallStatus.isActive -> {
                        LiquidGlassButton(
                            onClick = {
                                viewModel.cancelWorkspaceRun(run.planId)
                                inspectedRun = null
                            },
                            isDestructive = true
                        ) { Text("Cancel Run") }
                    }
                    run.canRetryFailed -> {
                        LiquidGlassButton(
                            onClick = {
                                viewModel.resumeWorkspaceRun(run.planId, retryFailedOnly = true)
                                inspectedRun = null
                            }
                        ) { Text("Retry Failed") }
                    }
                    else -> {
                        LiquidGlassButton(onClick = { inspectedRun = null }) { Text("Done") }
                    }
                }
            },
            dismissButton = {
                LiquidGlassTonalButton(onClick = { inspectedRun = null }) { Text("Close") }
            }
        )
    }
}
