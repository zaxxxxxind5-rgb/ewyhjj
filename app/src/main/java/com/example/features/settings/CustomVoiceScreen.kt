package com.example.features.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.theme.NyvoraGlassTintBlue
import com.example.voice.VoiceRecorderPhase
import com.example.voice.cloning.CustomVoiceProviderRegistry
import com.example.voice.cloning.VoiceCloneUiPhase

private const val ENGLISH_PREVIEW_TEXT =
    "Assalam-o-Alaikum. I am NYVORA speaking with your custom voice profile. How can I help you today?"
private const val URDU_PREVIEW_TEXT =
    "السلام علیکم۔ میں نیوورا ہوں اور آپ کی اپنی آواز میں بات کر رہی ہوں۔ آج میں آپ کی کیا مدد کر سکتی ہوں؟"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomVoiceScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val snapshot by viewModel.customVoiceSnapshot.collectAsStateWithLifecycle()
    val phase by viewModel.customVoicePhase.collectAsStateWithLifecycle()
    val keyStatus by viewModel.customVoiceKeyStatus.collectAsStateWithLifecycle()
    val sampleFile by viewModel.customVoiceSampleFile.collectAsStateWithLifecycle()
    val sampleValidation by viewModel.customVoiceSampleValidation.collectAsStateWithLifecycle()
    val samplePreviewPlaying by viewModel.customVoicePreviewPlaying.collectAsStateWithLifecycle()
    val consentConfirmed by viewModel.customVoiceConsentConfirmed.collectAsStateWithLifecycle()
    val pendingProfile by viewModel.customVoicePendingProfile.collectAsStateWithLifecycle()
    val removeNoise by viewModel.customVoiceRemoveNoise.collectAsStateWithLifecycle()
    val recorderState by viewModel.voiceNoteRecorder.state.collectAsStateWithLifecycle()
    val allAgents by viewModel.allAgents.collectAsStateWithLifecycle()

    val provider = remember(snapshot.selectedProviderId) {
        CustomVoiceProviderRegistry.findById(snapshot.selectedProviderId)
    }
    val spec = provider.spec

    var apiKeyInput by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var voiceName by remember { mutableStateOf("") }
    var voiceDescription by remember { mutableStateOf("") }
    var languageHint by remember { mutableStateOf("multilingual") }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopUploadedVoiceSamplePreview()
        }
    }

    val openAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachUploadedVoiceSample(uri)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.voiceNoteRecorder.startRecording {
                viewModel.voiceEngine.interruptPlayback(resumeListeningIfContinuous = false)
            }
        }
    }

    val isBusy = phase is VoiceCloneUiPhase.Processing ||
        phase is VoiceCloneUiPhase.Validating ||
        phase is VoiceCloneUiPhase.Testing

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Custom Voice Cloning",
                subtitle = "${spec.displayName} • English, Urdu & 25+ languages",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Status / Feedback banner
                if (phase !is VoiceCloneUiPhase.Idle) {
                    item {
                        val (label, tone) = when (val p = phase) {
                            is VoiceCloneUiPhase.Validating -> p.label to PillTone.BLUE
                            is VoiceCloneUiPhase.Processing -> p.label to PillTone.BLUE
                            is VoiceCloneUiPhase.Testing -> "Synthesizing ${p.languageLabel} preview..." to PillTone.BLUE
                            is VoiceCloneUiPhase.Success -> p.message to PillTone.SUCCESS
                            is VoiceCloneUiPhase.Error -> p.message to PillTone.ERROR
                            VoiceCloneUiPhase.Idle -> "" to PillTone.NEUTRAL
                        }
                        NyvoraCard(modifier = Modifier.fillMaxWidth().testTag("custom_voice_status_banner")) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = if (tone == PillTone.ERROR) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = if (tone == PillTone.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                                    )
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // 1. Master Enable/Disable & Restore Default Voice
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Enable Custom Voice",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    StatusPill(
                                        label = if (snapshot.isEnabled && snapshot.activeProfile != null) "ACTIVE" else "DEFAULT (SULAFAT)",
                                        tone = if (snapshot.isEnabled && snapshot.activeProfile != null) PillTone.SUCCESS else PillTone.NEUTRAL
                                    )
                                }
                                Text(
                                    text = if (snapshot.isEnabled && snapshot.activeProfile != null) {
                                        "Active for all NYVORA replies & agents: ${snapshot.activeProfile?.name}. Gemini Live native WebSocket uses Google's fixed voices; synthesized responses & fallbacks use your custom voice."
                                    } else {
                                        "Using default female voice (Sulafat / verified Android TTS fallback)."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = snapshot.isEnabled,
                                onCheckedChange = { viewModel.setCustomVoiceEnabled(it) },
                                modifier = Modifier.testTag("custom_voice_enable_switch")
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LiquidGlassTonalButton(
                            onClick = { viewModel.restoreDefaultVoice() },
                            modifier = Modifier.fillMaxWidth().testTag("restore_default_voice_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore Default Voice (Sulafat)")
                        }
                    }
                }

                // 2. Provider Info & Keystore-Encrypted API Key
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(spec.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(
                                label = if (snapshot.hasApiKeyConfigured) "Key Saved" else "API Key Required",
                                tone = if (snapshot.hasApiKeyConfigured) PillTone.SUCCESS else PillTone.WARNING
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(spec.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Languages: ${spec.supportedLanguages.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Accepted durations: ${spec.recommendedDurationsSec.joinToString("s, ")}s (min ${spec.minDurationSec}s, max ${spec.maxDurationSec}s) • Formats: ${spec.supportedFormats.joinToString { it.uppercase() }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text(spec.keyLabel) },
                            placeholder = { Text(if (snapshot.hasApiKeyConfigured) "•••••••• (stored encrypted — enter to replace)" else "Paste your ElevenLabs xi-api-key") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showApiKey) "Hide key" else "Show key"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("custom_voice_api_key_input")
                        )
                        if (!keyStatus.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(keyStatus.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiquidGlassTonalButton(
                                onClick = {
                                    viewModel.saveCustomVoiceApiKey(spec.id, apiKeyInput)
                                    apiKeyInput = ""
                                },
                                enabled = apiKeyInput.isNotBlank() && !isBusy,
                                modifier = Modifier.testTag("save_voice_api_key_button")
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save Key")
                            }
                            LiquidGlassTonalButton(
                                onClick = {
                                    viewModel.verifyCustomVoiceApiKey(spec.id, apiKeyInput)
                                    if (apiKeyInput.isNotBlank()) apiKeyInput = ""
                                },
                                enabled = (apiKeyInput.isNotBlank() || snapshot.hasApiKeyConfigured) && !isBusy,
                                modifier = Modifier.testTag("verify_voice_api_key_button")
                            ) {
                                Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Verify")
                            }
                            if (snapshot.hasApiKeyConfigured) {
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.clearCustomVoiceApiKey(spec.id) },
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("clear_voice_api_key_button")
                                ) {
                                    Text("Clear Key")
                                }
                            }
                        }
                    }
                }

                // 3. Upload or Record Voice Sample
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Voice Sample (10s–300s)", style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Upload an audio file or record directly with your mic. 10s, 20s, 25s, 30s, and 60s samples are all accepted — no 60-second minimum is required.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        // Live recorder bar if active
                        when (recorderState.phase) {
                            VoiceRecorderPhase.RECORDING, VoiceRecorderPhase.PAUSED -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(10.dp)
                                    ) {
                                        Icon(Icons.Default.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${recorderState.phase.label}: ${recorderState.durationMs / 1000L}s",
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = {
                                                if (recorderState.phase == VoiceRecorderPhase.RECORDING) {
                                                    viewModel.voiceNoteRecorder.pauseRecording()
                                                } else {
                                                    viewModel.voiceNoteRecorder.resumeRecording()
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (recorderState.phase == VoiceRecorderPhase.RECORDING) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = "Pause or resume recording"
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                val recorded = viewModel.voiceNoteRecorder.stopRecording()
                                                if (recorded != null) {
                                                    val dur = viewModel.voiceNoteRecorder.consumeRecordedFileForSending()?.second
                                                        ?: recorderState.durationMs
                                                    viewModel.useRecordedVoiceSample(recorded, dur)
                                                }
                                            },
                                            modifier = Modifier.testTag("stop_voice_sample_record_button")
                                        ) {
                                            Icon(Icons.Default.Stop, contentDescription = "Stop recording and attach")
                                        }
                                        IconButton(
                                            onClick = { viewModel.voiceNoteRecorder.cancelAndDeleteRecording() }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Cancel recording")
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            else -> Unit
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiquidGlassTonalButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        viewModel.voiceNoteRecorder.startRecording {
                                            viewModel.voiceEngine.interruptPlayback(resumeListeningIfContinuous = false)
                                        }
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                enabled = !isBusy && recorderState.phase == VoiceRecorderPhase.IDLE,
                                modifier = Modifier.testTag("record_voice_sample_button")
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Record Audio")
                            }

                            LiquidGlassTonalButton(
                                onClick = { openAudioPicker.launch(arrayOf("audio/*")) },
                                enabled = !isBusy,
                                modifier = Modifier.testTag("upload_voice_sample_button")
                            ) {
                                Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Upload Audio")
                            }
                        }

                        if (!recorderState.errorMessage.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = recorderState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        // Attached sample details & preview playback
                        sampleValidation?.let { valRes ->
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (valRes.isValid) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = sampleFile?.name ?: "Attached Sample",
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        StatusPill(
                                            label = if (valRes.isValid) "VALID (${valRes.durationSeconds}s)" else "INVALID",
                                            tone = if (valRes.isValid) PillTone.SUCCESS else PillTone.ERROR
                                        )
                                    }
                                    Text(
                                        text = "${valRes.formatExt.uppercase()} • ${valRes.sizeBytes / 1024} KB • ${valRes.durationSeconds}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = valRes.errorMessage ?: valRes.note.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (valRes.isValid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LiquidGlassTonalButton(
                                            onClick = { viewModel.toggleUploadedVoiceSamplePreview() },
                                            modifier = Modifier.testTag("preview_uploaded_voice_button")
                                        ) {
                                            Icon(
                                                imageVector = if (samplePreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(if (samplePreviewPlaying) "Stop Preview" else "Preview Uploaded Voice")
                                        }
                                        LiquidGlassTonalButton(
                                            onClick = { viewModel.discardUploadedVoiceSample() },
                                            modifier = Modifier.testTag("discard_voice_sample_button")
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Discard")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Voice Details, Consent & Generate Button
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Create & Authorize Voice Profile", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = voiceName,
                            onValueChange = { voiceName = it },
                            label = { Text("Voice Name") },
                            placeholder = { Text("e.g. My Voice, Arman Assistant") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("custom_voice_name_input")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = voiceDescription,
                            onValueChange = { voiceDescription = it },
                            label = { Text("Description (optional)") },
                            placeholder = { Text("Natural, warm voice for English & Urdu") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Primary Language Hint", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("multilingual" to "Auto (EN + UR)", "en" to "English", "ur" to "Urdu (اردو)").forEach { (code, label) ->
                                val selected = languageHint == code
                                LiquidGlassTonalButton(
                                    onClick = { languageHint = code },
                                    tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                    borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
                                ) {
                                    Text(label)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { viewModel.setCustomVoiceRemoveNoise(!removeNoise) }
                        ) {
                            Checkbox(
                                checked = removeNoise,
                                onCheckedChange = { viewModel.setCustomVoiceRemoveNoise(it) }
                            )
                            Text("Apply provider background noise removal", style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = "Privacy & Data Disclosure",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = spec.retentionPolicySummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setCustomVoiceConsentConfirmed(!consentConfirmed) }
                                .testTag("custom_voice_consent_checkbox")
                        ) {
                            Checkbox(
                                checked = consentConfirmed,
                                onCheckedChange = { viewModel.setCustomVoiceConsentConfirmed(it) }
                            )
                            Text(
                                text = "I confirm that this recording is my own voice or I have explicit permission from the speaker. I will not use voice cloning for impersonation, fraud, or unauthorized audio.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LiquidGlassButton(
                            onClick = { viewModel.generateCustomVoice(voiceName, voiceDescription, languageHint) },
                            enabled = !isBusy && consentConfirmed && sampleValidation?.isValid == true && snapshot.hasApiKeyConfigured,
                            modifier = Modifier.fillMaxWidth().testTag("generate_custom_voice_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Generate Custom Voice")
                        }
                    }
                }

                // 5. Newly Generated Pending Draft — Preview (EN / UR) & Save Voice
                pendingProfile?.let { draft ->
                    item {
                        NyvoraCard(modifier = Modifier.fillMaxWidth().testTag("pending_custom_voice_card")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Ready to Test & Save: ${draft.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusPill(label = "ID: ${draft.providerVoiceId.take(8)}…", tone = PillTone.BLUE)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Test the generated voice in English and Urdu before saving it as your active NYVORA voice.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.testCustomVoice(draft, ENGLISH_PREVIEW_TEXT, "en", "English") },
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("test_pending_voice_en")
                                ) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Test English")
                                }
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.testCustomVoice(draft, URDU_PREVIEW_TEXT, "ur", "Urdu") },
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("test_pending_voice_ur")
                                ) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Test Urdu (اردو)")
                                }
                                LiquidGlassButton(
                                    onClick = { viewModel.savePendingCustomVoice() },
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("save_custom_voice_button")
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Save Voice")
                                }
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.discardPendingCustomVoice() },
                                    enabled = !isBusy
                                ) {
                                    Text("Discard")
                                }
                            }
                        }
                    }
                }

                // 6. Saved Custom Voices Library
                item {
                    Text(
                        text = "Saved Custom Voices (${snapshot.profiles.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (snapshot.profiles.isEmpty()) {
                    item {
                        NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "No custom voice profiles saved yet. Add your ElevenLabs API key, upload or record a 10s–60s sample, confirm consent, and generate your custom voice.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(snapshot.profiles, key = { it.id }) { profile ->
                        val isSelected = snapshot.isEnabled && snapshot.activeProfile?.id == profile.id
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectCustomVoiceProfile(profile.id) }
                                .testTag("custom_voice_profile_${profile.id}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { viewModel.selectCustomVoiceProfile(profile.id) }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(profile.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            if (isSelected) {
                                                StatusPill(label = "ACTIVE", tone = PillTone.SUCCESS)
                                            }
                                        }
                                        Text(
                                            text = "ID: ${profile.providerVoiceId.take(10)}… • ${profile.sampleDurationMs / 1000L}s ${profile.sampleFormat.uppercase()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.deleteCustomVoiceProfile(profile) },
                                        modifier = Modifier.testTag("delete_custom_voice_${profile.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete ${profile.name}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.testCustomVoice(profile, ENGLISH_PREVIEW_TEXT, "en", "English") },
                                        enabled = !isBusy
                                    ) {
                                        Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Test Voice (EN)")
                                    }
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.testCustomVoice(profile, URDU_PREVIEW_TEXT, "ur", "Urdu") },
                                        enabled = !isBusy
                                    ) {
                                        Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Test Urdu (اردو)")
                                    }
                                }
                            }
                        }
                    }

                    // 7. All-Agent Voice Assignment / Optional Overrides
                    item {
                        NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                            Text("All-Agent Voice Consistency", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "By default every NYVORA agent uses your active custom voice. Optionally override individual agents below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            allAgents.forEach { agent ->
                                val currentOverride = snapshot.agentVoiceOverrides[agent.id].orEmpty()
                                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(agent.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        LiquidGlassTonalButton(
                                            onClick = { viewModel.setAgentVoiceOverride(agent.id, "") },
                                            tintColor = if (currentOverride.isBlank()) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                            borderColor = if (currentOverride.isBlank()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
                                        ) {
                                            Text("Use Active Custom")
                                        }
                                        snapshot.profiles.forEach { p ->
                                            val sel = currentOverride == p.id
                                            LiquidGlassTonalButton(
                                                onClick = { viewModel.setAgentVoiceOverride(agent.id, p.id) },
                                                tintColor = if (sel) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                                borderColor = if (sel) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
                                            ) {
                                                Text(p.name)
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
    }
}
