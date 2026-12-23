package com.example.android.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.NyvoraAgentContainer
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassIconButton
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraGlassAccent
import com.example.ui.theme.NyvoraGlassBorder
import com.example.ui.theme.NyvoraGlassSurfaceDense
import com.example.ui.theme.NyvoraGlassSurfaceSoft
import com.example.ui.theme.NyvoraTextPrimary
import com.example.ui.theme.NyvoraTextSecondary
import com.example.ui.theme.NyvoraTheme

/**
 * Translucent compact assistant overlay handling Intent.ACTION_ASSIST and quick assistant launch.
 * Keeps underlying app screen visible, dismisses cleanly on outside tap or system Back,
 * and does NOT install global touch-interception windows.
 */
class NyvoraCompactAssistActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = NyvoraAgentContainer.getInstance(applicationContext)

        setContent {
            val settings by container.prefsRepo.settingsFlow.collectAsStateWithLifecycle(
                initialValue = com.example.data.preferences.NyvoraUserSettings()
            )
            NyvoraTheme(themeMode = settings.themeMode) {
                val activeTask by AgentRuntimeHub.activeTask.collectAsStateWithLifecycle()
                val voiceState by container.voiceEngine.voiceState.collectAsStateWithLifecycle()

                BackHandler { finish() }

                CompactAssistOverlaySheet(
                    statusText = when {
                        activeTask.isRunning -> "Step ${activeTask.currentStep}/${activeTask.maxSteps}: ${activeTask.statusMessage}"
                        voiceState.isListening -> "Listening (${voiceState.activeVoiceId})..."
                        else -> activeTask.statusMessage.ifBlank { "Ask ARMAN JARVIS or run a task without leaving your screen." }
                    },
                    onDismiss = { finish() },
                    onSubmitText = { cmd ->
                        AgentRuntimeHub.submitCommandFromOverlay(cmd)
                        finish()
                    },
                    onStartMic = {
                        finish()
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra("action_request", "start_live_voice")
                            }
                        )
                    },
                    onOpenAttachments = {
                        finish()
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra("navigate_to", NyvoraRoutes.CHAT)
                                putExtra("action_request", "open_chat_attachments")
                            }
                        )
                    },
                    onExpandToApp = {
                        finish()
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun CompactAssistOverlaySheet(
    statusText: String,
    onDismiss: () -> Unit,
    onSubmitText: (String) -> Unit,
    onStartMic: () -> Unit,
    onOpenAttachments: () -> Unit,
    onExpandToApp: () -> Unit
) {
    var input by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .navigationBarsPadding()
            .imePadding()
            .testTag("compact_assist_scrim")
    ) {
        LiquidGlassSurface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            tintColor = NyvoraGlassSurfaceDense,
            borderColor = NyvoraGlassBorder,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* Consume clicks inside compact sheet so scrim dismisses only outside */ }
                )
                .testTag("compact_assist_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ARMAN JARVIS • Quick Assistant",
                            style = MaterialTheme.typography.titleMedium,
                            color = NyvoraTextPrimary
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraTextSecondary
                        )
                    }
                    LiquidGlassIconButton(
                        onClick = onExpandToApp,
                        modifier = Modifier.testTag("compact_assist_expand_btn")
                    ) {
                        Icon(Icons.Default.OpenInFull, contentDescription = "Expand to full app", tint = NyvoraGlassAccent)
                    }
                    LiquidGlassIconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("compact_assist_close_btn")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss assistant", tint = NyvoraTextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LiquidGlassIconButton(
                        onClick = onOpenAttachments,
                        modifier = Modifier.testTag("compact_assist_attach_btn")
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Attach screenshot, photo, file, video, or audio", tint = NyvoraGlassAccent)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Type command or question...") },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("compact_assist_input")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    LiquidGlassTonalButton(
                        onClick = onStartMic,
                        modifier = Modifier.testTag("compact_assist_mic_btn")
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice Mic")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    LiquidGlassButton(
                        onClick = {
                            val trimmed = input.trim()
                            if (trimmed.isNotEmpty()) {
                                onSubmitText(trimmed)
                            }
                        },
                        enabled = input.isNotBlank(),
                        modifier = Modifier.testTag("compact_assist_send_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command", modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LiquidGlassTonalButton(
                        onClick = onOpenAttachments,
                        tintColor = NyvoraGlassSurfaceSoft,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Attachments", maxLines = 1)
                    }
                    LiquidGlassTonalButton(
                        onClick = onExpandToApp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Open Full Jarvis", maxLines = 1)
                    }
                }
            }
        }
    }
}
