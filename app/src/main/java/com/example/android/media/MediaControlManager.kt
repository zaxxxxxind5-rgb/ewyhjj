package com.example.android.media

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.example.android.launcher.AppCatalogManager
import com.example.domain.models.InstalledAppCapability
import kotlinx.coroutines.delay

data class MediaControlOutcome(
    val success: Boolean,
    val action: String,
    val playbackVerified: Boolean = false,
    val verificationSource: String = "none", // "media_session", "audio_manager_active", "volume_readback", "intent_only", "none"
    val activeTrackInfo: String? = null,
    val limitationNote: String? = null,
    val message: String
)

/**
 * Universal Android media discovery and playback controller.
 * - Dynamically discovers installed media apps via PackageManager capabilities.
 * - Dispatches standard hardware media key events via AudioManager.
 * - Queries MediaSessionManager only if Notification Listener permission is genuinely granted.
 * - Honestly distinguishes "search results opened" from "audio/video actually playing".
 */
class MediaControlManager(
    private val context: Context,
    private val appCatalog: AppCatalogManager
) {
    companion object {
        private const val TAG = "MediaControlManager"
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    suspend fun discoverMediaApps(): List<InstalledAppCapability> {
        return appCatalog.discoverInstalledApps(includeSystemLaunchables = true).filter { app ->
            app.isEnabled && (
                app.supportsMediaPlaySearch ||
                    app.supportsMediaContentView ||
                    "media_adapter" in app.discoveredAdapters ||
                    app.categoryHint in setOf("Video", "Music", "Social Video")
                )
        }
    }

    fun isNotificationListenerEnabled(): Boolean {
        return try {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            flat.contains(context.packageName)
        } catch (_: Exception) {
            false
        }
    }

    fun isAudioOutputActive(): Boolean {
        return runCatching { audioManager.isMusicActive }.getOrDefault(false)
    }

    fun readActiveSessionSummary(): String? {
        if (!isNotificationListenerEnabled()) return null
        return try {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return null
            val controllers = msm.getActiveSessions(null)
            val active = controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: controllers.firstOrNull() ?: return null
            val meta = active.metadata
            val title = meta?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
            val artist = meta?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
            val stateLabel = when (active.playbackState?.state) {
                PlaybackState.STATE_PLAYING -> "Playing"
                PlaybackState.STATE_PAUSED -> "Paused"
                PlaybackState.STATE_BUFFERING -> "Buffering"
                PlaybackState.STATE_STOPPED -> "Stopped"
                else -> "Active"
            }
            listOfNotNull(stateLabel, title?.takeIf { it.isNotBlank() }, artist?.takeIf { it.isNotBlank() })
                .joinToString(" — ")
        } catch (e: SecurityException) {
            Log.d(TAG, "MediaSessionManager requires active Notification Listener permission", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read active media session", e)
            null
        }
    }

    suspend fun executeMediaAction(
        action: String,
        query: String? = null,
        targetApp: String? = null,
        value: Int? = null
    ): MediaControlOutcome {
        return when (action.trim().lowercase()) {
            "play" -> dispatchAndVerifyPlayback(KeyEvent.KEYCODE_MEDIA_PLAY, "play", expectPlaying = true)
            "pause" -> dispatchAndVerifyPlayback(KeyEvent.KEYCODE_MEDIA_PAUSE, "pause", expectPlaying = false)
            "toggle", "play_pause", "resume" -> {
                val wasPlaying = isAudioOutputActive()
                dispatchAndVerifyPlayback(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "toggle", expectPlaying = !wasPlaying)
            }
            "next", "skip" -> dispatchSimpleMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "next", "Sent Next track command to active media session.")
            "previous", "prev", "back_track" -> dispatchSimpleMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "previous", "Sent Previous track command to active media session.")
            "stop" -> dispatchAndVerifyPlayback(KeyEvent.KEYCODE_MEDIA_STOP, "stop", expectPlaying = false)
            "volume_up" -> adjustMediaVolume(AudioManager.ADJUST_RAISE, "volume_up")
            "volume_down" -> adjustMediaVolume(AudioManager.ADJUST_LOWER, "volume_down")
            "volume_mute" -> adjustMediaVolume(AudioManager.ADJUST_TOGGLE_MUTE, "volume_mute")
            "volume_set" -> setMediaVolumePercent(value ?: 50)
            "status", "state", "now_playing" -> getPlaybackStatus()
            "seek" -> {
                val note = if (!isNotificationListenerEnabled()) {
                    "Seeking to a specific timestamp requires Notification Listener access to obtain a MediaSession TransportControls token on Android 14/15."
                } else {
                    "Direct seek requires an active MediaSession bound to NYVORA's Notification Listener."
                }
                MediaControlOutcome(
                    success = false,
                    action = "seek",
                    playbackVerified = false,
                    verificationSource = "none",
                    limitationNote = note,
                    message = note
                )
            }
            "search_and_open", "search_play" -> openAndSearchMedia(query.orEmpty(), targetApp)
            else -> MediaControlOutcome(
                success = false,
                action = action,
                message = "Unsupported media action: $action."
            )
        }
    }

    fun getPlaybackStatus(): MediaControlOutcome {
        val sessionSummary = readActiveSessionSummary()
        val audioActive = isAudioOutputActive()
        val vol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return when {
            sessionSummary != null -> MediaControlOutcome(
                success = true,
                action = "status",
                playbackVerified = true,
                verificationSource = "media_session",
                activeTrackInfo = sessionSummary,
                message = "Media status verified: $sessionSummary (Volume $vol/$maxVol)."
            )
            audioActive -> MediaControlOutcome(
                success = true,
                action = "status",
                playbackVerified = true,
                verificationSource = "audio_manager_active",
                limitationNote = "Active audio output confirmed, though track title/seek metadata requires Notification Listener access.",
                message = "Media audio is currently playing (Volume $vol/$maxVol)."
            )
            else -> MediaControlOutcome(
                success = true,
                action = "status",
                playbackVerified = true,
                verificationSource = "audio_manager_active",
                limitationNote = if (!isNotificationListenerEnabled()) "Enable Notification Listener access if you want exact paused track metadata." else null,
                message = "No active media audio is playing right now (Volume $vol/$maxVol)."
            )
        }
    }

    /**
     * Explicitly marks playbackVerified = false when only search results are opened,
     * because opening search results is NOT proof that media is actually playing.
     */
    suspend fun openAndSearchMedia(query: String, targetApp: String? = null): MediaControlOutcome {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return MediaControlOutcome(
                success = false,
                action = "search_and_open",
                message = "Please specify what media or song you want to search for."
            )
        }

        val resolvedApp = if (!targetApp.isNullOrBlank()) {
            appCatalog.findBestAppMatches(targetApp).firstOrNull()
        } else {
            discoverMediaApps().firstOrNull { it.supportsMediaPlaySearch }
                ?: discoverMediaApps().firstOrNull()
        }

        val sentDirect = try {
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra("query", cleanQuery)
                if (resolvedApp != null) setPackage(resolvedApp.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "MEDIA_PLAY_FROM_SEARCH failed for $cleanQuery", e)
            false
        }

        if (sentDirect) {
            delay(1_100L)
            val nowPlaying = isAudioOutputActive()
            val label = resolvedApp?.appName ?: "media app"
            return MediaControlOutcome(
                success = true,
                action = "search_and_open",
                playbackVerified = nowPlaying,
                verificationSource = if (nowPlaying) "audio_manager_active" else "intent_only",
                limitationNote = if (!nowPlaying) "Opened media search in $label, but active playback could not be verified yet." else null,
                message = if (nowPlaying) {
                    "Started and verified playback for \"$cleanQuery\" in $label."
                } else {
                    "Opened search results for \"$cleanQuery\" in $label (playback has not been verified as playing yet)."
                }
            )
        }

        // Fallback: try capability-driven search intent inside the target app
        val fallbackApp = resolvedApp?.appName ?: targetApp.orEmpty()
        val searchOpened = fallbackApp.isNotBlank() && appCatalog.tryOfficialAppSearchIntent(fallbackApp, cleanQuery)
        if (searchOpened) {
            return MediaControlOutcome(
                success = true,
                action = "search_and_open",
                playbackVerified = false,
                verificationSource = "intent_only",
                limitationNote = "Opening search results is not the same as verified playback; use Accessibility or tap a result to start playing.",
                message = "Opened search results for \"$cleanQuery\" in $fallbackApp (not yet playing)."
            )
        }

        return MediaControlOutcome(
            success = false,
            action = "search_and_open",
            playbackVerified = false,
            message = "No installed media app accepted a search intent for \"$cleanQuery\"."
        )
    }

    private suspend fun dispatchAndVerifyPlayback(
        keyCode: Int,
        actionLabel: String,
        expectPlaying: Boolean
    ): MediaControlOutcome {
        val dispatched = dispatchMediaKey(keyCode)
        if (!dispatched) {
            return MediaControlOutcome(
                success = false,
                action = actionLabel,
                message = "Android rejected media key event '$actionLabel'."
            )
        }
        delay(350L)
        val audioActive = isAudioOutputActive()
        val sessionSummary = readActiveSessionSummary()
        val verified = if (expectPlaying) audioActive else !audioActive
        val src = when {
            sessionSummary != null -> "media_session"
            else -> "audio_manager_active"
        }
        val stateWord = if (audioActive) "playing" else "paused/stopped"
        return MediaControlOutcome(
            success = true,
            action = actionLabel,
            playbackVerified = verified,
            verificationSource = src,
            activeTrackInfo = sessionSummary,
            limitationNote = if (!verified) {
                "Sent '$actionLabel' command, but audio output state is currently $stateWord (target media app may not hold active media focus)."
            } else null,
            message = if (verified) {
                "Media '$actionLabel' verified — audio is now $stateWord."
            } else {
                "Sent media '$actionLabel' command, though audio output is still $stateWord."
            }
        )
    }

    private fun dispatchSimpleMediaKey(keyCode: Int, actionLabel: String, okMessage: String): MediaControlOutcome {
        val dispatched = dispatchMediaKey(keyCode)
        return MediaControlOutcome(
            success = dispatched,
            action = actionLabel,
            playbackVerified = false,
            verificationSource = if (dispatched) "intent_only" else "none",
            limitationNote = if (!isNotificationListenerEnabled()) "Track-change verification requires Notification Listener access." else null,
            message = if (dispatched) okMessage else "Failed sending '$actionLabel' media key."
        )
    }

    private fun dispatchMediaKey(keyCode: Int): Boolean {
        return try {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
            true
        } catch (e: Exception) {
            Log.w(TAG, "dispatchMediaKeyEvent failed for $keyCode", e)
            false
        }
    }

    private fun adjustMediaVolume(direction: Int, actionLabel: String): MediaControlOutcome {
        return try {
            val before = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            val after = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            MediaControlOutcome(
                success = true,
                action = actionLabel,
                playbackVerified = true,
                verificationSource = "volume_readback",
                message = "Media volume verified at $after / $max (was $before)."
            )
        } catch (e: Exception) {
            MediaControlOutcome(false, actionLabel, message = "Failed adjusting media volume: ${e.localizedMessage}")
        }
    }

    fun setMediaVolumePercent(percent: Int): MediaControlOutcome {
        return try {
            val clampedPct = percent.coerceIn(0, 100)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = ((clampedPct / 100f) * max).toInt().coerceIn(0, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            val verified = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val verifiedPct = ((verified.toFloat() / max) * 100f).toInt()
            MediaControlOutcome(
                success = true,
                action = "volume_set",
                playbackVerified = true,
                verificationSource = "volume_readback",
                message = "Media volume set and verified at $verified / $max (~$verifiedPct%)."
            )
        } catch (e: Exception) {
            MediaControlOutcome(false, "volume_set", message = "Failed setting media volume: ${e.localizedMessage}")
        }
    }

    fun getMediaAudioInfoNote(): String {
        val sdk = Build.VERSION.SDK_INT
        return if (isNotificationListenerEnabled()) {
            "MediaSession inspection active (Android API $sdk)."
        } else {
            "Basic media key & volume controls active (Android API $sdk). Enable Notification Listener for exact track metadata & seek support."
        }
    }
}
