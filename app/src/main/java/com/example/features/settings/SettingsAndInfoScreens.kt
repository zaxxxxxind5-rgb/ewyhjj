package com.example.features.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.core.security.AppSecurityManager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.android.accessibility.AccessibilityStatusState
import com.example.android.privilege.AccessTier
import com.example.android.privilege.DevicePrivilegeManager
import com.example.android.privilege.PrivilegeMode
import com.example.android.privilege.PrivilegedCommandSpec
import com.example.android.privilege.RootAuthorizationStatus
import com.example.android.privilege.WirelessAdbManager
import com.example.android.privilege.WirelessAdbStatus
import com.example.core.common.FemaleVoiceCatalog
import com.example.core.common.LanguageHelper
import com.example.core.permissions.PermissionKind
import com.example.core.security.AppCheckStatus
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.AutoAwesome
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraGlassTintBlue
import kotlinx.coroutines.launch
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsHubScreen(
    themeMode: String = "dark",
    onThemeModeChange: (String) -> Unit = {},
    onNavigate: (String) -> Unit
) {
    val sections = remember {
        listOf(
            "General Settings" to listOf(
                Triple("Language Settings", "Urdu, Roman Urdu, Hindi, English", Pair(Icons.Default.Language, NyvoraRoutes.LANGUAGE_SETTINGS)),
                Triple("Notes & Reminders", "Local Room v5 notes, tasks & alarms", Pair(Icons.Default.StickyNote2, NyvoraRoutes.NOTES_REMINDERS)),
                Triple("Files & Downloads", "SAF explorer & resumable downloads", Pair(Icons.Default.Download, NyvoraRoutes.FILES)),
                Triple("Application Manager", "Installed apps & capabilities", Pair(Icons.Default.Apps, NyvoraRoutes.APPS))
            ),
            "Appearance & Liquid Glass Themes" to listOf(
                Triple("Animated Avatar Studio", "Expressions & audio lip-sync", Pair(Icons.Default.Face, NyvoraRoutes.AVATAR)),
                Triple("Floating Bubble Settings", "Movable assistant overlay", Pair(Icons.Default.BubbleChart, NyvoraRoutes.BUBBLE_SETTINGS)),
                Triple("AI Personality & Style", "Tone, humor, length, voice pitch & avatar motion", Pair(Icons.Default.AutoAwesome, NyvoraRoutes.PERSONALITY_SETTINGS))
            ),
            "AI Providers & Models" to listOf(
                Triple("AI Models & Capabilities", "Thinking modes, providers & Android status", Pair(Icons.Default.AutoAwesome, NyvoraRoutes.AI_PROVIDERS)),
                Triple("Image & Video Studio", "Gemini image generation, editing & video analysis", Pair(Icons.Default.PhotoLibrary, NyvoraRoutes.MEDIA_STUDIO)),
                Triple("Coding & App Workspace", "Code, debug, test & Android architecture tools", Pair(Icons.Default.Code, NyvoraRoutes.CODING_WORKSPACE)),
                Triple("Video Tutorial Setup", "Understand video tutorials & configure settings", Pair(Icons.Default.SmartDisplay, NyvoraRoutes.TUTORIAL_CONFIG))
            ),
            "Voice & Speech Settings" to listOf(
                Triple("Voice Settings (Female Only)", "Sulafat & 13 verified female voices", Pair(Icons.Default.RecordVoiceOver, NyvoraRoutes.VOICE_SETTINGS)),
                Triple("Custom Voice Cloning", "Record or upload authorized voice samples", Pair(Icons.Default.RecordVoiceOver, NyvoraRoutes.CUSTOM_VOICE))
            ),
            "Agent Configuration" to listOf(
                Triple("Live Agent Workspace", "Inspect active plans, DAG steps & agent output", Pair(Icons.Default.Dashboard, NyvoraRoutes.AGENT_WORKSPACE)),
                Triple("Agent Center", "9 specialized AI agents, orchestrator & custom agents", Pair(Icons.Default.SmartToy, NyvoraRoutes.AGENT_CENTER)),
                Triple("Live AI Agent Office", "2.5D isometric office with real-time Urdu status", Pair(Icons.Default.Dashboard, NyvoraRoutes.AGENTS))
            ),
            "Memory & Cloud Sync" to listOf(
                Triple("Google Account & Cloud Sync", "Sign in with Google, Firestore backup & restore", Pair(Icons.Default.Cloud, NyvoraRoutes.GOOGLE_SYNC)),
                Triple("Memory & Routines", "Approved facts, history & export", Pair(Icons.Default.Memory, NyvoraRoutes.MEMORY)),
                Triple("Visual Memories", "Explicitly saved image memories", Pair(Icons.Default.PhotoLibrary, NyvoraRoutes.VISUAL_MEMORIES))
            ),
            "Android Permissions" to listOf(
                Triple("Permissions Center", "Real Android permission states & Default Assistant", Pair(Icons.Default.Security, NyvoraRoutes.PERMISSIONS)),
                Triple("Screen Observation", "Accessibility & MediaProjection", Pair(Icons.Default.ScreenShare, NyvoraRoutes.SCREEN_OBSERVATION)),
                Triple("Visual Lens (CameraX)", "On-demand AI camera frame inspection", Pair(Icons.Default.CameraAlt, NyvoraRoutes.VISUAL_LENS))
            ),
            "Privacy & Security" to listOf(
                Triple("Privacy & Security", "Keystore encryption, App Lock & screen guard", Pair(Icons.Default.Shield, NyvoraRoutes.PRIVACY_SECURITY))
            ),
            "Notifications" to listOf(
                Triple("Notifications & Device Controls", "Alert access, battery, volume, brightness & panels", Pair(Icons.Default.Devices, NyvoraRoutes.DEVICE_CONTROL))
            ),
            "Performance" to listOf(
                Triple("Advanced, Wireless ADB & Root", "Speed, Wireless Debugging, Optional Root & HyperOS", Pair(Icons.Default.Tune, NyvoraRoutes.ADVANCED_SETTINGS)),
                Triple("API & Usage Monitor", "Gemini failover, 429 & App Check", Pair(Icons.Default.Analytics, NyvoraRoutes.API_USAGE))
            ),
            "Diagnostics" to listOf(
                Triple("Self-Diagnostics", "Real-time health & safe export report", Pair(Icons.Default.HealthAndSafety, NyvoraRoutes.DIAGNOSTICS))
            ),
            "About NYVORA" to listOf(
                Triple("About NYVORA", "Architecture & honest capabilities", Pair(Icons.Default.Info, NyvoraRoutes.ABOUT))
            )
        )
    }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            NyvoraScreenTopBar(
                title = "Control & Settings",
                subtitle = "All NYVORA capabilities & preferences"
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "appearance_theme_card") {
                    NyvoraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("theme_mode_selector_card")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Liquid Glass Appearance",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Applies translucent dark or light glass surfaces across NYVORA",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("dark" to "Dark Glass", "light" to "Light Glass", "system" to "System").forEach { (id, label) ->
                                val selected = themeMode.equals(id, ignoreCase = true)
                                if (selected) {
                                    LiquidGlassButton(
                                        onClick = { onThemeModeChange(id) },
                                        modifier = Modifier.testTag("theme_mode_btn_$id")
                                    ) {
                                        Text(label)
                                    }
                                } else {
                                    LiquidGlassTonalButton(
                                        onClick = { onThemeModeChange(id) },
                                        modifier = Modifier.testTag("theme_mode_btn_$id")
                                    ) {
                                        Text(label)
                                    }
                                }
                            }
                        }
                    }
                }
                sections.forEach { (sectionTitle, entries) ->
                    item(key = "settings_section_$sectionTitle") {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = sectionTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("settings_section_${sectionTitle.lowercase().replace(" ", "_").replace("&", "and")}")
                        )
                    }
                    items(entries, key = { (_, _, pair) -> "hub_${sectionTitle}_${pair.second}" }) { (title, sub, pair) ->
                        val (icon, route) = pair
                        NyvoraCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigate(route) }
                                .testTag("hub_item_$route")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiquidGlassSurface(
                                    tintColor = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(12.dp),
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// 14. VOICE SETTINGS SCREEN (FEMALE VOICES ONLY)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onOpenCustomVoice: () -> Unit = {}
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val customVoiceSnapshot by viewModel.customVoiceSnapshot.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var speed by remember(settings.speechSpeed) { mutableFloatStateOf(settings.speechSpeed) }
    var pitch by remember(settings.voicePitch) { mutableFloatStateOf(settings.voicePitch) }
    var volume by remember(settings.ttsVolume) { mutableFloatStateOf(settings.ttsVolume) }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            NyvoraScreenTopBar(
                title = "Female Voice Settings",
                subtitle = "Female-only HD Gemini Live profiles",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    NyvoraCard {
                        Text("Speech Speed (Fallback TTS): ${String.format("%.1fx", speed)}", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = speed,
                            onValueChange = { speed = it },
                            onValueChangeFinished = {
                                scope.launch { viewModel.prefsRepo.setSpeechSpeed(speed) }
                            },
                            valueRange = 0.6f..1.8f
                        )
                        Text("Female Voice Pitch: ${String.format("%.2fx", pitch)}", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = pitch,
                            onValueChange = { pitch = it },
                            onValueChangeFinished = {
                                scope.launch { viewModel.prefsRepo.setVoicePitch(pitch) }
                            },
                            valueRange = 0.75f..1.35f
                        )
                        Text("Female Voice Tone Style", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("warm", "calm", "cheerful", "serious").forEach { style ->
                                val selected = settings.voiceStyle == style
                                LiquidGlassTonalButton(
                                    onClick = { scope.launch { viewModel.prefsRepo.setVoiceStyle(style) } },
                                    tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                    borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.testTag("voice_style_$style")
                                ) {
                                    Text(style.replaceFirstChar { it.uppercase() })
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "NYVORA strictly uses female voices only by default (starting voice: Sulafat). If Gemini Live audio is unavailable, a verified female Android TextToSpeech voice is used. Authorized user-consent custom voices can be configured below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(FemaleVoiceCatalog.voices, key = { it.id }) { voice ->
                    val selected = settings.selectedVoiceId == voice.id
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { viewModel.prefsRepo.setSelectedVoice(voice.id) }
                            }
                            .testTag("voice_option_${voice.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { scope.launch { viewModel.prefsRepo.setSelectedVoice(voice.id) } }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(voice.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill(label = "${voice.tone} • Female", tone = if (voice.isDefault) PillTone.BLUE else PillTone.NEUTRAL)
                                }
                                Text(voice.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(
                                onClick = { viewModel.voiceEngine.previewVoice(voice.id) },
                                modifier = Modifier.testTag("voice_preview_${voice.id}")
                            ) {
                                Icon(Icons.Default.VolumeUp, contentDescription = "Preview ${voice.displayName}", tint = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }

                item {
                    NyvoraCard {
                        Text("TTS Output Volume: ${(volume * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = volume,
                            onValueChange = { volume = it },
                            onValueChangeFinished = { viewModel.setTtsVolume(volume) },
                            valueRange = 0f..1f
                        )
                        Text(
                            text = "Microphone input sensitivity and mute controls remain independent from speaker/TTS output volume.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item {
                    NyvoraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenCustomVoice() }
                            .testTag("open_custom_voice_settings")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Custom Voice (Upload & Clone)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill(
                                        label = if (customVoiceSnapshot.isEnabled && customVoiceSnapshot.activeProfile != null) "ACTIVE" else "OPTIONAL",
                                        tone = if (customVoiceSnapshot.isEnabled && customVoiceSnapshot.activeProfile != null) PillTone.SUCCESS else PillTone.BLUE
                                    )
                                }
                                Text(
                                    text = if (customVoiceSnapshot.isEnabled && customVoiceSnapshot.activeProfile != null) {
                                        "Active: ${customVoiceSnapshot.activeProfile?.name} • Used across NYVORA and all agents"
                                    } else {
                                        "Upload or record 10s–60s of your own voice for English, Urdu & 25+ languages."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open Custom Voice Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

// 14B. AI PERSONALITY & STYLE SETTINGS SCREEN
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalitySettingsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var humor by remember(settings.humorLevel) { mutableFloatStateOf(settings.humorLevel) }
    var emotion by remember(settings.emotionIntensity) { mutableFloatStateOf(settings.emotionIntensity) }
    var directness by remember(settings.directnessLevel) { mutableFloatStateOf(settings.directnessLevel) }
    var formality by remember(settings.formalityLevel) { mutableFloatStateOf(settings.formalityLevel) }
    var avatarAnim by remember(settings.avatarAnimationIntensity) { mutableFloatStateOf(settings.avatarAnimationIntensity) }
    var pitch by remember(settings.voicePitch) { mutableFloatStateOf(settings.voicePitch) }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "AI Personality & Style",
                subtitle = "Tone, Humor, Voice Pitch & Avatar Motion",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    NyvoraCard {
                        Text("Communication Style", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("formal" to "Formal", "balanced" to "Balanced", "casual" to "Casual").forEach { (id, label) ->
                                val selected = settings.communicationStyle == id
                                LiquidGlassTonalButton(
                                    onClick = { scope.launch { viewModel.prefsRepo.setCommunicationStyle(id) } },
                                    tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                    borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.testTag("personality_style_$id")
                                ) {
                                    Text(label)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Response Length Preference", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("concise" to "Concise", "balanced" to "Balanced", "detailed" to "Detailed").forEach { (id, label) ->
                                val selected = settings.responseLength == id
                                LiquidGlassTonalButton(
                                    onClick = { scope.launch { viewModel.prefsRepo.setResponseLength(id) } },
                                    tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                    borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.testTag("personality_length_$id")
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }

                item {
                    NyvoraCard {
                        Text("Humor Level: ${(humor * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = humor,
                            onValueChange = { humor = it },
                            onValueChangeFinished = { scope.launch { viewModel.prefsRepo.setHumorLevel(humor) } },
                            valueRange = 0f..1f
                        )
                        Text("Emotional Expressiveness: ${(emotion * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = emotion,
                            onValueChange = { emotion = it },
                            onValueChangeFinished = { scope.launch { viewModel.prefsRepo.setEmotionIntensity(emotion) } },
                            valueRange = 0f..1f
                        )
                        Text("Directness: ${(directness * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = directness,
                            onValueChange = { directness = it },
                            onValueChangeFinished = { viewModel.setDirectnessLevel(directness) },
                            valueRange = 0f..1f
                        )
                        Text("Formality: ${(formality * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = formality,
                            onValueChange = { formality = it },
                            onValueChangeFinished = { viewModel.setFormalityLevel(formality) },
                            valueRange = 0f..1f
                        )
                        Text("Avatar Animation Intensity: ${(avatarAnim * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = avatarAnim,
                            onValueChange = { avatarAnim = it },
                            onValueChangeFinished = { scope.launch { viewModel.prefsRepo.setAvatarAnimationIntensity(avatarAnim) } },
                            valueRange = 0.2f..1.0f
                        )
                        Text(
                            text = "ARMAN JARVIS simulates warm, empathetic tone in conversation while remaining transparent as an AI assistant (never claiming human consciousness or romantic attachment).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item {
                    NyvoraCard {
                        Text("Female Voice Style & Pitch", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("warm", "calm", "cheerful", "serious").forEach { style ->
                                val selected = settings.voiceStyle == style
                                LiquidGlassTonalButton(
                                    onClick = { scope.launch { viewModel.prefsRepo.setVoiceStyle(style) } },
                                    tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                    borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.testTag("personality_voice_style_$style")
                                ) {
                                    Text(style.replaceFirstChar { it.uppercase() })
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Voice Pitch: ${String.format("%.2fx", pitch)}", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = pitch,
                            onValueChange = { pitch = it },
                            onValueChangeFinished = { scope.launch { viewModel.prefsRepo.setVoicePitch(pitch) } },
                            valueRange = 0.75f..1.35f
                        )
                        LiquidGlassButton(
                            onClick = { viewModel.voiceEngine.previewVoice(settings.selectedVoiceId) },
                            modifier = Modifier.fillMaxWidth().testTag("personality_test_voice_btn")
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Female Voice (${settings.selectedVoiceId})")
                        }
                    }
                }

                item {
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Personal Memory Context", style = MaterialTheme.typography.titleSmall)
                                Text("Score & recall approved preferences, projects, and style notes across chats.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = settings.memoryEnabled,
                                onCheckedChange = { scope.launch { viewModel.prefsRepo.setMemoryEnabled(it) } },
                                modifier = Modifier.testTag("personality_memory_switch")
                            )
                        }
                    }
                }
            }
        }
    }
}

// 15. LANGUAGE SETTINGS SCREEN
@Composable
fun LanguageSettingsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var samplePhrase by remember { mutableStateOf("Yaar YouTube chala do") }
    val detected = remember(samplePhrase) { LanguageHelper.detectLanguage(samplePhrase) }

    val options = listOf(
        "auto" to "Auto-Detect (Urdu, Roman Urdu, Hindi, English & Mixed)",
        "en" to "English",
        "ur" to "Urdu (اردو)",
        "ur-Latn" to "Roman Urdu",
        "hi" to "Hindi (हिन्दी)"
    )

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Language Settings",
                subtitle = "Multilingual intent & voice response",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(options, key = { it.first }) { (code, label) ->
                    val selected = settings.preferredLanguage == code
                    NyvoraCard(
                        containerColor = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.clickable {
                            scope.launch { viewModel.prefsRepo.setPreferredLanguage(code) }
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = selected,
                                onClick = { scope.launch { viewModel.prefsRepo.setPreferredLanguage(code) } }
                            )
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }

                item {
                    NyvoraCard {
                        Text("Multilingual Detector Check", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = samplePhrase,
                            onValueChange = { samplePhrase = it },
                            label = { Text("Type any Urdu / Roman Urdu / Hindi / English sentence") },
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        StatusPill(label = "Detected: ${detected.displayName}", tone = PillTone.BLUE)
                    }
                }
            }
        }
    }
}

// 16. PERMISSIONS SCREEN
@Composable
fun PermissionsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onRequestRuntimePermission: (PermissionKind) -> Unit,
    onRequestScreenShare: () -> Unit
) {
    val context = LocalContext.current
    val snapshot by viewModel.permissions.collectAsStateWithLifecycle()
    val accessibilityStatus by viewModel.accessibilityStatus.collectAsStateWithLifecycle()
    val items = remember(snapshot) { viewModel.permissionMonitor.toStatusItems(snapshot) }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Permissions",
                subtitle = "Live verified Android OS states",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items, key = { it.kind.name }) { perm ->
                    val isAccessibility = perm.kind == PermissionKind.ACCESSIBILITY
                    val pillLabel = if (isAccessibility) {
                        when (accessibilityStatus.state) {
                            AccessibilityStatusState.CONNECTED -> "Accessibility Connected"
                            AccessibilityStatusState.ENABLED -> "Accessibility Enabled"
                            AccessibilityStatusState.DISCONNECTED -> "Accessibility Disconnected"
                            AccessibilityStatusState.PERMISSION_REQUIRED -> "Accessibility Permission Required"
                        }
                    } else {
                        if (perm.isGranted) "Granted" else "Not Granted"
                    }
                    val pillTone = if (isAccessibility) {
                        when (accessibilityStatus.state) {
                            AccessibilityStatusState.CONNECTED -> PillTone.SUCCESS
                            AccessibilityStatusState.ENABLED -> PillTone.BLUE
                            AccessibilityStatusState.DISCONNECTED,
                            AccessibilityStatusState.PERMISSION_REQUIRED -> PillTone.WARNING
                        }
                    } else {
                        if (perm.isGranted) PillTone.SUCCESS else PillTone.WARNING
                    }
                    val descriptionText = if (isAccessibility) {
                        accessibilityStatus.statusExplanation
                    } else {
                        perm.rationale
                    }
                    val needsAction = if (isAccessibility) {
                        accessibilityStatus.state != AccessibilityStatusState.CONNECTED
                    } else {
                        !perm.isGranted
                    }

                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(perm.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(
                                label = pillLabel,
                                tone = pillTone
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(descriptionText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (needsAction && perm.unavailableFeatures.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = perm.unavailableFeatures,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (needsAction) {
                                LiquidGlassButton(
                                    onClick = {
                                        when (perm.kind) {
                                            PermissionKind.MICROPHONE,
                                            PermissionKind.NOTIFICATIONS,
                                            PermissionKind.CONTACTS,
                                            PermissionKind.PHONE_CALL,
                                            PermissionKind.STORAGE_SAF -> onRequestRuntimePermission(perm.kind)
                                            PermissionKind.SCREEN_CAPTURE -> onRequestScreenShare()
                                            else -> context.startActivity(viewModel.permissionMonitor.buildSettingsIntent(perm.kind))
                                        }
                                    },
                                    modifier = Modifier.testTag("perm_grant_${perm.kind.name.lowercase()}")
                                ) {
                                    Text(
                                        when (perm.kind) {
                                            PermissionKind.SCREEN_CAPTURE -> "Start Session"
                                            PermissionKind.ACCESSIBILITY -> "Open Accessibility Settings"
                                            PermissionKind.NOTIFICATION_LISTENER -> "Open Listener Settings"
                                            PermissionKind.BATTERY_OPTIMIZATION -> "Battery Settings"
                                            else -> "Grant"
                                        }
                                    )
                                }
                            }
                            LiquidGlassTonalButton(
                                onClick = { context.startActivity(viewModel.permissionMonitor.buildSettingsIntent(perm.kind)) }
                            ) {
                                Text("System Settings")
                            }
                        }
                    }
                }
                item {
                    NyvoraCard(modifier = Modifier.testTag("default_assistant_setup_card")) {
                        Text("Default Digital Assistant", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "You can select NYVORA as your Android digital assistant in System Default Apps -> Digital Assistant App. Hardware button shortcuts and lock-screen triggers depend on Android 15 and Xiaomi HyperOS system restrictions and cannot be forcibly overridden.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LiquidGlassTonalButton(
                            onClick = {
                                val intent = runCatching {
                                    Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }.getOrElse {
                                    Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.testTag("open_default_assistant_settings_btn")
                        ) {
                            Text("Open Digital Assistant Settings")
                        }
                    }
                }
                item {
                    NyvoraCard {
                        Text("Android 15 & HyperOS Background Notice", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "On Xiaomi / HyperOS devices, background voice and floating services may be paused aggressively unless Battery Optimization is set to No Restrictions and Autostart is enabled in system settings. NYVORA never bypasses Android OS consent or uses hidden microphone capture.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// 17. API & USAGE MONITOR SCREEN
@Composable
fun ApiUsageMonitorScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val logs by viewModel.apiUsage.collectAsStateWithLifecycle()
    val total = logs.size
    val rateLimits = logs.count { it.statusCode == 429 }
    val fallbacks = logs.count { it.usedFallbackModel }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "API & Usage Monitor",
                subtitle = "Firebase AI Logic & App Check Telemetry",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    NyvoraCard {
                        Text("Security & Quota Summary", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(label = "Requests: $total", tone = PillTone.BLUE)
                            StatusPill(label = "429 Limits: $rateLimits", tone = if (rateLimits > 0) PillTone.WARNING else PillTone.SUCCESS)
                            StatusPill(label = "Fallbacks: $fallbacks", tone = PillTone.NEUTRAL)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "App Check: ${AppCheckStatus.providerName} (${if (AppCheckStatus.isInitialized) "Active" else AppCheckStatus.lastError ?: "Pending"})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(logs, key = { it.id }) { log ->
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${log.modelName} (${log.operationType})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(
                                label = "HTTP ${log.statusCode}",
                                tone = if (log.statusCode == 200) PillTone.SUCCESS else PillTone.ERROR
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Latency: ${log.latencyMs}ms • Fallback=${log.usedFallbackModel}" +
                                if (!log.errorMessage.isNullOrBlank()) "\n${log.errorMessage}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// 18. PRIVACY & SECURITY SCREEN
@Composable
fun PrivacySecurityScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Privacy & Security",
                subtitle = "Zero-trust local protection",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pause on Sensitive Screens", style = MaterialTheme.typography.titleSmall)
                                Text("Automatically pauses Accessibility & MediaProjection on passwords, PINs, OTPs, and banking apps.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = settings.pauseOnSensitiveScreens,
                                onCheckedChange = { scope.launch { viewModel.prefsRepo.setPauseOnSensitiveScreens(it) } },
                                modifier = Modifier.testTag("privacy_sensitive_switch")
                            )
                        }
                    }
                }
                item {
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Confirm Consequential Actions", style = MaterialTheme.typography.titleSmall)
                                Text("Requires explicit approval before sending messages, making calls, purchases, or deletions.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = settings.confirmConsequentialActions,
                                onCheckedChange = { scope.launch { viewModel.prefsRepo.setConfirmConsequentialActions(it) } },
                                modifier = Modifier.testTag("privacy_confirm_switch")
                            )
                        }
                    }
                }
                item {
                    var pinInput by remember { mutableStateOf("") }
                    var pinNotice by remember { mutableStateOf<String?>(null) }
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Text("ARMAN JARVIS App Lock", style = MaterialTheme.typography.titleSmall)
                            }
                            Text(
                                AppSecurityManager.LIMITATION_NOTE,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            StatusPill(
                                label = if (settings.appLockEnabled && settings.appLockPinHash.isNotBlank()) "Local PIN Active" else "Unlocked",
                                tone = if (settings.appLockEnabled && settings.appLockPinHash.isNotBlank()) PillTone.SUCCESS else PillTone.NEUTRAL
                            )
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = { if (it.length <= 8) pinInput = it.filter(Char::isDigit) },
                                label = { Text("Set 4–8 digit PIN") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                colors = nyvoraGlassTextFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("privacy_pin_input")
                            )
                            if (!pinNotice.isNullOrBlank()) {
                                Text(pinNotice!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LiquidGlassButton(
                                    onClick = {
                                        if (viewModel.setAppLockPin(pinInput)) {
                                            pinNotice = "PIN saved as salted PBKDF2-HMAC-SHA256 hash and App Lock enabled."
                                            pinInput = ""
                                        } else {
                                            pinNotice = "Please enter 4 to 8 digits."
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("privacy_save_pin_btn")
                                ) {
                                    Text("Enable PIN")
                                }
                                if (settings.appLockEnabled || settings.appLockPinHash.isNotBlank()) {
                                    LiquidGlassTonalButton(
                                        onClick = {
                                            viewModel.disableAndClearAppLock()
                                            pinNotice = "App Lock disabled and PIN cleared."
                                        },
                                        modifier = Modifier.weight(1f).testTag("privacy_clear_pin_btn")
                                    ) {
                                        Text("Disable")
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    NyvoraCard {
                        Text("Android Keystore Encryption", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        StatusPill(
                            label = if (viewModel.cryptoManager.isHardwareBackedAvailable) "AndroidKeyStore AES-256-GCM Active" else "Keystore Unavailable in Test JVM",
                            tone = if (viewModel.cryptoManager.isHardwareBackedAvailable) PillTone.SUCCESS else PillTone.WARNING
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LiquidGlassButton(
                            onClick = {
                                viewModel.clearConversationHistory()
                                viewModel.clearAllMemories()
                            },
                            isDestructive = true,
                            modifier = Modifier.fillMaxWidth().testTag("privacy_wipe_data_btn")
                        ) {
                            Text("Wipe Local Chat & Memories")
                        }
                    }
                }
            }
        }
    }
}

// 19. ADVANCED SETTINGS SCREEN (WITH AI SPEED, MODEL CHOICE, DEBUG & XIAOMI 13 LITE HYPEROS GUIDE)
@Composable
fun AdvancedSettingsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val accessibilityStatus by viewModel.accessibilityStatus.collectAsStateWithLifecycle()
    val screenCapture by viewModel.screenCapture.collectAsStateWithLifecycle()
    val overlayRunning by viewModel.overlayRunning.collectAsStateWithLifecycle()
    val assistantServiceRunning by viewModel.assistantServiceRunning.collectAsStateWithLifecycle()
    val telemetry by viewModel.deviceTelemetry.collectAsStateWithLifecycle()
    val privilegeCaps by viewModel.privilegeCapabilities.collectAsStateWithLifecycle()
    val privilegeLogs by viewModel.privilegeLogs.collectAsStateWithLifecycle()
    val wirelessAdb by viewModel.wirelessAdbState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var maxSteps by remember(settings.maxTaskSteps) { mutableFloatStateOf(settings.maxTaskSteps.toFloat()) }
    var searchUrl by remember(settings.webSearchProviderUrl) { mutableStateOf(settings.webSearchProviderUrl) }
    var qrInput by remember { mutableStateOf("") }
    var wirelessDiagOutput by remember { mutableStateOf<String?>(null) }
    var pendingPrivilegeConfirm by remember { mutableStateOf<PrivilegedCommandSpec?>(null) }
    var lastPrivilegeResult by remember { mutableStateOf<String?>(null) }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Advanced & AI Engine",
                subtitle = "Speed, Model, Diagnostics & HyperOS",
                onBack = onBack,
                actions = {
                    IconButton(onClick = {
                        viewModel.refreshPermissionsAndTelemetry()
                        viewModel.privilegeManager.refreshCapabilities()
                    }) {
                        Icon(Icons.Default.Tune, contentDescription = "Refresh Telemetry")
                    }
                }
            )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                NyvoraCard {
                    Text("AI Response Speed Mode", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    val speeds = listOf(
                        "fast" to "Fast (Minimal Thinking • Lowest Latency)",
                        "balanced" to "Balanced (Low Thinking • Everyday Use)",
                        "deep" to "Deep (Medium Thinking • Complex Reasoning)"
                    )
                    speeds.forEach { (mode, label) ->
                        val selected = settings.aiSpeedMode == mode
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { viewModel.prefsRepo.setAiSpeedMode(mode) } }
                                .testTag("adv_speed_$mode")
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { scope.launch { viewModel.prefsRepo.setAiSpeedMode(mode) } }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("Preferred AI Model", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    val models = listOf(
                        "gemini-4-hydrogen" to "gemini-4-hydrogen (Primary Intelligence)",
                        "gemini-3.5-flash-lite" to "gemini-3.5-flash-lite (Ultra-Fast Response)"
                    )
                    models.forEach { (modelId, label) ->
                        val selected = settings.preferredAiModel == modelId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { viewModel.prefsRepo.setPreferredAiModel(modelId) } }
                                .testTag("adv_model_$modelId")
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { scope.launch { viewModel.prefsRepo.setPreferredAiModel(modelId) } }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item {
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Continuous Voice by Default", style = MaterialTheme.typography.titleSmall)
                            Text("Keep hands-free Listen -> Speak -> Listen active after AI replies.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.continuousVoiceDefault,
                            onCheckedChange = { scope.launch { viewModel.prefsRepo.setContinuousVoiceDefault(it) } },
                            modifier = Modifier.testTag("adv_continuous_voice_switch")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Developer Debug Mode", style = MaterialTheme.typography.titleSmall)
                            Text("Show model latency, tone detection & live service diagnostics in Chat.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.debugModeEnabled,
                            onCheckedChange = { scope.launch { viewModel.prefsRepo.setDebugModeEnabled(it) } },
                            modifier = Modifier.testTag("adv_debug_mode_switch")
                        )
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("Live Service, Battery & Sensor Telemetry", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = """
                        • Assistant Service: ${if (assistantServiceRunning) "Running" else "Standby"}
                        • Floating Overlay: ${if (overlayRunning) "Visible" else "Off"}
                        • Accessibility: ${accessibilityStatus.state.name}
                        • Screen Sharing: ${if (screenCapture.isActive) "Active (${screenCapture.width}x${screenCapture.height})" else "Inactive"}
                        • Microphone Status: ${voiceState.micStatusLabel}
                        • Battery: ${telemetry.batteryPercent}% (${if (telemetry.isCharging) "Charging" else "On Battery"})
                        """.trimIndent(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            item {
                NyvoraCard {
                    Text("Maximum Autonomous Steps: ${maxSteps.toInt()}", style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = maxSteps,
                        onValueChange = { maxSteps = it },
                        onValueChangeFinished = {
                            scope.launch { viewModel.prefsRepo.setMaxTaskSteps(maxSteps.toInt()) }
                        },
                        valueRange = 5f..30f
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchUrl,
                        onValueChange = { searchUrl = it },
                        label = { Text("Custom Search JSON Provider URL (Optional)") },
                        placeholder = { Text("https://your-searx.example/search?q={query}") },
                        singleLine = true,
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LiquidGlassTonalButton(
                        onClick = { scope.launch { viewModel.prefsRepo.setWebSearchProviderUrl(searchUrl) } },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Search Provider")
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("Xiaomi 13 Lite (HyperOS / Android 15) Setup Guide", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = """
                        HyperOS aggressively restricts background services and accessibility bindings unless explicitly permitted:
                        1. Battery Saver: Open App Info → Battery saver → select "No restrictions" so NYVORA isn't suspended while controlling another app.
                        2. Background Autostart: Open App Info → enable "Autostart" so NYVORA can recover its bubble or tile cleanly.
                        3. Restricted Settings (Android 13–15): If Accessibility is grayed out, open NYVORA App Info → tap the top-right 3-dot menu → "Allow restricted settings", then enable NYVORA in Accessibility.
                        4. Lock in Recents: Pull down on NYVORA in HyperOS Recent Apps and tap the Lock icon.
                        Note: Android may still terminate background processes under extreme memory pressure; NYVORA never claims unkillable system status.
                        """.trimIndent(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LiquidGlassButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("xiaomi_open_app_info_btn")
                    ) {
                        Text("Open NYVORA App Info (HyperOS)")
                    }
                }
            }

            // Index 6: Strict 3-Tier Access Level Separation
            item {
                NyvoraCard {
                    Text("Access Level Separation", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(6.dp))
                    AccessTier.entries.forEach { tier ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(tier.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(tier.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Index 7: Native Android Wireless Debugging ADB (NOT Shizuku)
            item {
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("B. Wireless Debugging ADB (Native)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                            Text("Official Android pairing-code/QR workflow (no Shizuku). Does NOT grant Root.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(
                            label = wirelessAdb.status.label,
                            tone = when (wirelessAdb.status) {
                                WirelessAdbStatus.CONNECTED -> PillTone.SUCCESS
                                WirelessAdbStatus.PAIRING, WirelessAdbStatus.WAITING_FOR_PAIRING -> PillTone.BLUE
                                WirelessAdbStatus.CONNECTION_FAILED -> PillTone.ERROR
                                WirelessAdbStatus.DISCONNECTED -> PillTone.WARNING
                                WirelessAdbStatus.NOT_CONNECTED -> PillTone.NEUTRAL
                            },
                            modifier = Modifier.testTag("wireless_adb_status_pill")
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            label = if (wirelessAdb.wifiAvailable) "Wi-Fi Connected" else "Wi-Fi Disconnected",
                            tone = if (wirelessAdb.wifiAvailable) PillTone.SUCCESS else PillTone.ERROR
                        )
                        StatusPill(
                            label = if (privilegeCaps.wirelessAdbEnabled) "Wireless Debug: On" else "Wireless Debug: Off",
                            tone = if (privilegeCaps.wirelessAdbEnabled) PillTone.BLUE else PillTone.NEUTRAL
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = """
                        Setup Guide (Xiaomi 13 Lite / Android 15):
                        1. Enable Developer Options: Settings → About phone → tap OS version 7 times.
                        2. Enable Wireless Debugging: Developer options → turn ON Wireless debugging (do NOT assume Developer Options alone grants ADB).
                        3. Pair Device: Tap "Pair device with pairing code" (or QR code) and enter the host, pairing port & 6-digit code below.
                        4. Connect: Enter the Wireless Debugging connect port shown on Android, then tap Connect ADB.
                        """.trimIndent(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassTonalButton(
                            onClick = { viewModel.wirelessAdbManager.openWirelessDebuggingSettings() },
                            modifier = Modifier.weight(1f).testTag("wireless_adb_open_settings_btn")
                        ) {
                            Text("Developer Options")
                        }
                        LiquidGlassTonalButton(
                            onClick = {
                                if (wirelessAdb.isScanningMdns) viewModel.stopWirelessAdbScan()
                                else viewModel.startWirelessAdbScan()
                            },
                            modifier = Modifier.weight(1f).testTag("wireless_adb_scan_btn")
                        ) {
                            Text(if (wirelessAdb.isScanningMdns) "Stop mDNS Scan" else "Scan mDNS")
                        }
                    }

                    if (wirelessAdb.discoveredServices.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Discovered mDNS Endpoints (Tap to autofill)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                        wirelessAdb.discoveredServices.forEach { svc ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .clickable { viewModel.wirelessAdbManager.selectDiscoveredService(svc) }
                            ) {
                                Text(
                                    text = "${svc.serviceType.removeSuffix(".")}: ${svc.host}:${svc.port} (${svc.serviceName})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = qrInput,
                            onValueChange = { qrInput = it },
                            label = { Text("QR Payload (WIFI:T:ADB;S:...;P:...;;)") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("wireless_adb_qr_input")
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        LiquidGlassTonalButton(
                            onClick = { viewModel.wirelessAdbManager.applyQrOrEndpointString(qrInput) },
                            modifier = Modifier.height(54.dp).testTag("wireless_adb_parse_qr_btn")
                        ) {
                            Text("Parse")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wirelessAdb.host,
                            onValueChange = { viewModel.wirelessAdbManager.updateConnectionInputs(host = it) },
                            label = { Text("Device IP / Host") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1.2f).testTag("wireless_adb_host_input")
                        )
                        OutlinedTextField(
                            value = wirelessAdb.pairingPort,
                            onValueChange = { viewModel.wirelessAdbManager.updateConnectionInputs(pairingPort = it) },
                            label = { Text("Pair Port") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(0.8f).testTag("wireless_adb_pair_port_input")
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wirelessAdb.pairingCode,
                            onValueChange = { viewModel.wirelessAdbManager.updateConnectionInputs(pairingCode = it) },
                            label = { Text("6-Digit Code") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("wireless_adb_pair_code_input")
                        )
                        OutlinedTextField(
                            value = wirelessAdb.connectPort,
                            onValueChange = { viewModel.wirelessAdbManager.updateConnectionInputs(connectPort = it) },
                            label = { Text("Connect Port") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("wireless_adb_connect_port_input")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            onClick = {
                                viewModel.pairWirelessAdb(
                                    host = wirelessAdb.host,
                                    pairingPort = wirelessAdb.pairingPort,
                                    pairingCode = wirelessAdb.pairingCode
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("wireless_adb_pair_btn")
                        ) {
                            Text("Pair Code")
                        }
                        LiquidGlassTonalButton(
                            onClick = {
                                viewModel.connectWirelessAdb(
                                    host = wirelessAdb.host,
                                    connectPort = wirelessAdb.connectPort
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("wireless_adb_connect_btn")
                        ) {
                            Text("Connect ADB")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LiquidGlassTonalButton(
                        onClick = { viewModel.disconnectWirelessAdb() },
                        enabled = wirelessAdb.status == WirelessAdbStatus.CONNECTED ||
                            wirelessAdb.status == WirelessAdbStatus.PAIRING ||
                            wirelessAdb.status == WirelessAdbStatus.WAITING_FOR_PAIRING,
                        modifier = Modifier.fillMaxWidth().testTag("wireless_adb_disconnect_btn")
                    ) {
                        Text("Disconnect Wireless ADB")
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = wirelessAdb.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (wirelessAdb.keyFingerprint.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "App RSA-2048 Key Fingerprint: ${wirelessAdb.keyFingerprint}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Android 11–15 Note: Ordinary non-system apps cannot call Android's hidden `Conscrypt.exportKeyingMaterial` BoringSSL SPAKE2+ exporter on `_adb-tls-pairing._tcp` unless authorized once via PC/platform pairing (`adb pair`) or an authorized daemon endpoint. NYVORA never fakes Connected status.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (wirelessAdb.status == WirelessAdbStatus.CONNECTED) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Verified Wireless ADB Diagnostics (Read-Only)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WirelessAdbManager.ALLOWLISTED_WIRELESS_SHELL_COMMANDS.take(2).forEach { cmd ->
                                LiquidGlassTonalButton(
                                    onClick = {
                                        viewModel.runWirelessAdbDiagnostic(cmd) { out ->
                                            wirelessDiagOutput = out
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(cmd, maxLines = 1)
                                }
                            }
                        }
                        if (!wirelessDiagOutput.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = wirelessDiagOutput!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    if (wirelessAdb.logs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Wireless ADB Log", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                        wirelessAdb.logs.take(4).forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Index 8: Optional Root Access (`su`) & Privilege Mode Controls
            item {
                NyvoraCard {
                    Text("C. Optional Root Access (`su`) & Diagnostics", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Root access is strictly optional and NEVER required for normal assistant features. Privileged commands only run after explicit user confirmation and are never exposed as an unrestricted shell to AI prompts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    PrivilegeMode.entries.forEach { mode ->
                        val selected = privilegeCaps.selectedMode == mode
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectPrivilegeMode(mode) }
                                .testTag("priv_mode_${mode.name.lowercase()}")
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { viewModel.selectPrivilegeMode(mode) }
                            )
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            label = if (privilegeCaps.adbDebuggingEnabled) "USB ADB: On" else "USB ADB: Off",
                            tone = if (privilegeCaps.adbDebuggingEnabled) PillTone.BLUE else PillTone.NEUTRAL
                        )
                        StatusPill(
                            label = "Root: ${privilegeCaps.rootAuthStatus.label}",
                            tone = when (privilegeCaps.rootAuthStatus) {
                                RootAuthorizationStatus.GRANTED -> PillTone.SUCCESS
                                RootAuthorizationStatus.DENIED -> PillTone.ERROR
                                RootAuthorizationStatus.NOT_REQUESTED -> PillTone.WARNING
                                RootAuthorizationStatus.UNAVAILABLE -> PillTone.NEUTRAL
                            },
                            modifier = Modifier.testTag("root_auth_status_pill")
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = privilegeCaps.statusSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    LiquidGlassTonalButton(
                        onClick = { viewModel.privilegeManager.openDeveloperSettings() },
                        modifier = Modifier.fillMaxWidth().testTag("priv_open_dev_settings_btn")
                    ) {
                        Text("Open Android Developer Options")
                    }

                    if (privilegeCaps.selectedMode != PrivilegeMode.NORMAL) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Allowlisted ${privilegeCaps.selectedMode.label} Actions", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        DevicePrivilegeManager.ALLOWLISTED_COMMANDS
                            .filter { it.requiredMode == privilegeCaps.selectedMode }
                            .forEach { spec ->
                                LiquidGlassTonalButton(
                                    onClick = { pendingPrivilegeConfirm = spec },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .testTag("priv_action_${spec.id.name.lowercase()}")
                                ) {
                                    Text("${spec.title} (${spec.riskLevel})")
                                }
                            }
                    }

                    if (!lastPrivilegeResult.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth().testTag("priv_last_result_card")
                        ) {
                            Text(
                                text = lastPrivilegeResult!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (privilegeLogs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Privilege Operation Log (${privilegeLogs.size})", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { viewModel.privilegeManager.clearLogs() }) {
                                Text("Clear")
                            }
                        }
                        privilegeLogs.take(5).forEach { entry ->
                            Text(
                                text = "• [${entry.mode.name}] ${entry.actionTitle}: ${if (entry.succeeded) "OK" else "Blocked/Denied"} — ${entry.outputSummary.take(120)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
    }

    pendingPrivilegeConfirm?.let { spec ->
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { pendingPrivilegeConfirm = null },
            title = { Text("Confirm Privileged Action") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Operation: ${spec.title}", style = MaterialTheme.typography.titleSmall)
                    Text(spec.explanation, style = MaterialTheme.typography.bodySmall)
                    Text("Exact Command: ${spec.exactCommand}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                    Text("Risk: ${spec.riskLevel}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        pendingPrivilegeConfirm = null
                        viewModel.executePrivilegedAction(spec.id, userConfirmed = true) { result ->
                            lastPrivilegeResult = result
                        }
                    },
                    modifier = Modifier.testTag("priv_confirm_execute_btn")
                ) {
                    Text("Confirm & Execute")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingPrivilegeConfirm = null },
                    modifier = Modifier.testTag("priv_cancel_execute_btn")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

// 20. ABOUT NYVORA SCREEN
@Composable
fun AboutNyvoraScreen(
    onBack: () -> Unit
) {
    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "About NYVORA",
                subtitle = "Personal Autonomous Android Agent",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    NyvoraCard {
                        Text("NYVORA v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.tertiary)
                        Text("Package ID: ${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Developer: Arman — \"My developer's name is Arman.\"",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("about_developer_name")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Built natively in Kotlin and Jetpack Compose with Firebase AI Logic (gemini-4-hydrogen + gemini-3.5-flash-lite failover), Gemini Live female voice profiles, Room, DataStore, Android AccessibilityService, MediaProjection, and Storage Access Framework.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                item {
                    NyvoraCard {
                        Text("Honest Platform Boundaries", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "• Android 14+ prevents third-party apps from force-stopping other apps; close commands return Home or open Recent Apps.\n" +
                                "• MediaProjection requires explicit OS consent for every new capture session and shows the system sharing indicator.\n" +
                                "• Sensitive screens (FLAG_SECURE, banking, passwords) automatically pause screen observation.\n" +
                                "• APK downloads hand off to Android's system PackageInstaller for your explicit confirmation.\n" +
                                "• Optional ADB/Root actions require explicit user confirmation and safely degrade to Normal Mode when unavailable.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
