package com.example.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.cloud.AuthResultState
import com.example.core.cloud.CloudSyncState
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraCard
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraSky
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraWarning
import java.text.DateFormat
import java.util.Date
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

@Composable
fun GoogleSyncScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val account by viewModel.googleAccount.collectAsStateWithLifecycle()
    val authState by viewModel.googleAuthState.collectAsStateWithLifecycle()
    val syncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()
    val feedback by viewModel.cloudFeedback.collectAsStateWithLifecycle()

    var confirmDeleteCloud by remember { mutableStateOf(false) }
    var confirmDeleteAccount by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("google_sync_back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
            Column {
                Text(
                    text = "Google Account & Cloud Sync",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Offline-first backup via Credential Manager & Firestore",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Account card
        NyvoraCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (account != null) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = if (account != null) NyvoraSuccess else NyvoraWarning,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = account?.displayName ?: "Not signed in",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = account?.email ?: "Local-only mode — sign in to enable cloud backup",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (authState is AuthResultState.SigningIn) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (account == null) {
                    LiquidGlassButton(
                        onClick = { viewModel.signInWithGoogle(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_sign_in_button")
                    ) {
                        Icon(Icons.Outlined.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign in with Google")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LiquidGlassTonalButton(
                            onClick = { viewModel.switchGoogleAccount(context) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.SwitchAccount, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Switch")
                        }
                        LiquidGlassTonalButton(
                            onClick = { viewModel.signOutGoogle() },
                            modifier = Modifier.weight(1f).testTag("google_sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }
        }

        // Sync Controls
        NyvoraCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto Sync on Sign-In",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        val lastLabel = if (settings.lastCloudSyncAtMs > 0L) {
                            "Last synced: ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(settings.lastCloudSyncAtMs))}"
                        } else {
                            "Never synced to cloud"
                        }
                        Text(lastLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.cloudSyncEnabled,
                        onCheckedChange = { viewModel.setCloudSyncEnabled(it) },
                        modifier = Modifier.testTag("cloud_sync_toggle")
                    )
                }

                if (syncState is CloudSyncState.Syncing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = (syncState as CloudSyncState.Syncing).stage + "…",
                        style = MaterialTheme.typography.labelSmall,
                        color = NyvoraSky
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LiquidGlassButton(
                        onClick = { viewModel.syncCloudNow() },
                        enabled = account != null && syncState !is CloudSyncState.Syncing,
                        modifier = Modifier.weight(1f).testTag("cloud_sync_now_button")
                    ) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync Now")
                    }
                    LiquidGlassTonalButton(
                        onClick = { viewModel.restoreFromCloud() },
                        enabled = account != null && syncState !is CloudSyncState.Syncing,
                        modifier = Modifier.weight(1f).testTag("cloud_restore_button")
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore")
                    }
                }

                if (!feedback.isNullOrBlank()) {
                    Text(
                        text = feedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (syncState is CloudSyncState.Error) NyvoraError else NyvoraSky
                    )
                }
            }
        }

        // Honest Local vs Cloud Privacy Disclosure
        NyvoraCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = NyvoraSuccess, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "What Syncs vs. What Stays Local",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "Synced to your private Firestore space: conversations, non-sensitive approved memories, notes, reminders, custom agents, recent agent task summaries, and non-secret voice/personality preferences.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Kept strictly on-device (never uploaded): AI provider API keys, App Lock PIN hash/salt, Keystore-encrypted sensitive memories, and Accessibility/screen snapshots.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NyvoraWarning
                )
                Text(
                    text = "Conflict resolution: records are matched by sync ID and the latest update timestamp wins. Your app stays fully usable offline.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Deletion Controls
        if (account != null) {
            NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Cloud Data & Account Deletion",
                        style = MaterialTheme.typography.titleSmall,
                        color = NyvoraError,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = { confirmDeleteCloud = true },
                        modifier = Modifier.testTag("delete_cloud_data_button")
                    ) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = NyvoraWarning)
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Cloud Backup Only (keep local data)", color = NyvoraWarning)
                    }
                    TextButton(
                        onClick = { confirmDeleteAccount = true },
                        modifier = Modifier.testTag("delete_google_account_button")
                    ) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = NyvoraError)
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Cloud Data & Firebase Auth Account", color = NyvoraError)
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (confirmDeleteCloud) {
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { confirmDeleteCloud = false },
            title = { Text("Delete cloud backup?") },
            text = { Text("This permanently deletes your synced Firestore documents for this account. Data stored locally on this phone will stay untouched.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteCloud = false
                    viewModel.deleteCloudData()
                }) { Text("Delete Cloud Data", color = NyvoraError) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteCloud = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmDeleteAccount) {
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { confirmDeleteAccount = false },
            title = { Text("Delete cloud data & account?") },
            text = { Text("This removes your synced cloud records and deletes your Firebase Auth user record for ARMAN JARVIS. It does NOT delete your Google account itself. Local data remains on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteAccount = false
                    viewModel.deleteGoogleAccountAndCloudData()
                }) { Text("Delete", color = NyvoraError) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAccount = false }) { Text("Cancel") }
            }
        )
    }
}
