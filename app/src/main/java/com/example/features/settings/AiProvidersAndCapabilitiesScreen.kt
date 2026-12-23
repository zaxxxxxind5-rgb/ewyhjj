package com.example.features.settings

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.AiProviderRegistry
import com.example.data.ai.CapabilityTier
import com.example.data.ai.ProviderApiFormat
import com.example.data.ai.ProviderConnectionStatus
import com.example.data.ai.ProviderRuntimeState
import com.example.data.ai.ResponseOrchestrationMode
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.theme.NyvoraError
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

/**
 * Multi-Provider AI Orchestration Hub:
 * - Response mode selector (`Fast AI` / `Smart Multi-AI` / `Deep Research`)
 * - Gemini ThinkingLevel selector (`Quick` / `Balanced` / `Deep Thinking`)
 * - 8 official providers with encrypted user-supplied keys, model picker, real connectivity test
 * - Honest non-rooted Android 15 / HyperOS Capability Matrix
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiProvidersAndCapabilitiesScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val providerStates by viewModel.providerStates.collectAsStateWithLifecycle()
    val testingIds by viewModel.testingProviderIds.collectAsStateWithLifecycle()

    var editingKeyProvider by remember { mutableStateOf<ProviderRuntimeState?>(null) }
    var keyDraft by remember { mutableStateOf("") }

    val activeOrchestration = ResponseOrchestrationMode.fromId(settings.orchestrationMode)

    val capabilities = AiProviderRegistry.buildCapabilityMatrix(
        micGranted = perms.microphoneGranted,
        cameraGranted = perms.cameraGranted,
        notificationsGranted = perms.notificationsGranted,
        accessibilityEnabled = perms.accessibilityEnabled,
        overlayGranted = perms.overlayGranted,
        screenCaptureActive = perms.screenCaptureActive,
        notificationListenerEnabled = perms.notificationListenerEnabled,
        safGranted = perms.safTreeCount > 0
    )

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Multi-AI & Capabilities",
                subtitle = "Orchestration, 8 official providers & device matrix",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Response Orchestration Mode",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "Controls whether NYVORA streams from 1 fast model or runs parallel synthesis across verified providers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ResponseOrchestrationMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = activeOrchestration == mode,
                                        onClick = { viewModel.setOrchestrationMode(mode) },
                                        label = { Text(mode.label) },
                                        modifier = Modifier.testTag("orch_mode_${mode.id}")
                                    )
                                }
                            }
                            Text(
                                activeOrchestration.shortNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }

                item {
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Gemini Thinking Depth",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "Controls Gemini's real ThinkingLevel passed through Firebase AI Logic.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AiProviderRegistry.thinkingModes.forEach { mode ->
                                    FilterChip(
                                        selected = settings.aiSpeedMode == mode.id,
                                        onClick = { viewModel.setThinkingMode(mode.id) },
                                        label = { Text(mode.label) },
                                        modifier = Modifier.testTag("thinking_mode_${mode.id}")
                                    )
                                }
                            }
                            val activeOption = AiProviderRegistry.thinkingModes.firstOrNull { it.id == settings.aiSpeedMode }
                                ?: AiProviderRegistry.thinkingModes[1]
                            Text(
                                "${activeOption.modelLevel}: ${activeOption.description}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }

                item {
                    Text(
                        "Official AI Providers (${providerStates.count { it.effectiveStatus == ProviderConnectionStatus.ACTIVE }}/${providerStates.size} Connected)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(providerStates, key = { it.spec.id }) { state ->
                    val isGemini = state.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI
                    val isDefault = settings.defaultProviderId == state.spec.id
                    val isTesting = testingIds.contains(state.spec.id)
                    val activeModel = state.spec.models.firstOrNull { it.modelId == state.selectedModelId }
                        ?: state.spec.models.first()

                    val (statusLabel, tone) = when {
                        isGemini -> "Active (Built-in)" to PillTone.SUCCESS
                        state.hasKeyConfigured && state.isTestedConnected && state.isEnabled ->
                            ("Connected" + (state.lastLatencyMs?.let { " • ${it}ms" } ?: "")) to PillTone.SUCCESS
                        state.hasKeyConfigured && state.lastError != null -> "Test Failed" to PillTone.ERROR
                        state.hasKeyConfigured && !state.isEnabled -> "Paused" to PillTone.WARNING
                        state.hasKeyConfigured -> "Key Saved • Untested" to PillTone.WARNING
                        else -> "Not Configured" to PillTone.NEUTRAL
                    }

                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        state.spec.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        statusLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (tone == PillTone.ERROR) NyvoraError else MaterialTheme.colorScheme.tertiary
                                    )
                                }
                                if (!isGemini && state.hasKeyConfigured) {
                                    Switch(
                                        checked = state.isEnabled,
                                        onCheckedChange = { viewModel.toggleProviderEnabled(state.spec.id, it) },
                                        modifier = Modifier.testTag("provider_switch_${state.spec.id}")
                                    )
                                } else {
                                    StatusPill(label = statusLabel, tone = tone)
                                }
                            }

                            Text(
                                state.spec.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            // Model selector chips
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                state.spec.models.forEach { model ->
                                    FilterChip(
                                        selected = state.selectedModelId == model.modelId,
                                        onClick = { viewModel.selectProviderModel(state.spec.id, model.modelId) },
                                        label = { Text(model.displayName, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("provider_model_${state.spec.id}_${model.modelId}")
                                    )
                                }
                            }

                            // Honest capability badges for selected model
                            val badges = buildList {
                                if (activeModel.supportsVision) add("Vision")
                                if (activeModel.supportsReasoning) add("Reasoning")
                                if (activeModel.supportsTools) add("Tools")
                                if (activeModel.supportsWebSearch) add("Web Search")
                                if (activeModel.supportsAudio) add("Audio")
                                if (activeModel.isFastTier) add("Fast Tier")
                            }
                            if (badges.isNotEmpty()) {
                                Text(
                                    "Capabilities: ${badges.joinToString(" • ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            state.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                                Text(
                                    "Last error: $err",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NyvoraError
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!isGemini) {
                                    LiquidGlassTonalButton(
                                        onClick = {
                                            keyDraft = ""
                                            editingKeyProvider = state
                                        },
                                        modifier = Modifier.testTag("provider_key_btn_${state.spec.id}")
                                    ) {
                                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (state.hasKeyConfigured) "Replace Key" else "Add API Key")
                                    }

                                    if (state.hasKeyConfigured) {
                                        LiquidGlassTonalButton(
                                            onClick = { viewModel.testProviderConnection(state.spec.id) },
                                            enabled = !isTesting,
                                            modifier = Modifier.testTag("provider_test_btn_${state.spec.id}")
                                        ) {
                                            if (isTesting) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.tertiary
                                                )
                                            } else {
                                                Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isTesting) "Testing..." else "Test Connection")
                                        }
                                    }
                                }

                                if (isGemini || (state.hasKeyConfigured && state.isTestedConnected && state.isEnabled)) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.setDefaultProvider(state.spec.id) },
                                        enabled = !isDefault,
                                        modifier = Modifier.testTag("provider_default_btn_${state.spec.id}")
                                    ) {
                                        Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isDefault) "Default Provider" else "Set Default")
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "Android 15 / HyperOS Capability Matrix",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(capabilities, key = { "${it.category}_${it.feature}" }) { row ->
                    val tone = when (row.tier) {
                        CapabilityTier.AVAILABLE -> PillTone.SUCCESS
                        CapabilityTier.PERMISSION_REQUIRED -> PillTone.WARNING
                        CapabilityTier.OS_RESTRICTED -> PillTone.ERROR
                        CapabilityTier.CONFIG_REQUIRED -> PillTone.NEUTRAL
                    }
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        row.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    Text(
                                        row.feature,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                StatusPill(label = row.tier.label, tone = tone)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                row.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    editingKeyProvider?.let { target ->
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { editingKeyProvider = null },
            title = { Text("${target.spec.name} API Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Keys are encrypted locally with Android Keystore AES-256-GCM and are never hardcoded or logged. Saving runs a real HTTP connectivity test.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("Paste official API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("provider_key_input")
                    )
                    if (target.hasKeyConfigured) {
                        TextButton(
                            onClick = {
                                viewModel.clearProviderApiKey(target.spec.id)
                                editingKeyProvider = null
                            },
                            modifier = Modifier.testTag("provider_key_clear")
                        ) {
                            Text("Remove Saved Key", color = NyvoraError)
                        }
                    }
                }
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        if (keyDraft.isNotBlank()) {
                            viewModel.saveProviderApiKey(target.spec.id, keyDraft)
                            editingKeyProvider = null
                        }
                    },
                    modifier = Modifier.testTag("provider_key_save")
                ) {
                    Text("Encrypt & Test")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingKeyProvider = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
