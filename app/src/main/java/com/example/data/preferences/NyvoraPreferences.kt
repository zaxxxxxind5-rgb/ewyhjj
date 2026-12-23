package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.common.FemaleVoiceCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nyvoraDataStore by preferencesDataStore(name = "nyvora_user_preferences")

data class NyvoraUserSettings(
    val onboardingCompleted: Boolean = false,
    val userName: String = "Arman",
    val selectedVoiceId: String = FemaleVoiceCatalog.DEFAULT_VOICE_ID,
    val speechSpeed: Float = 1.0f,
    val voicePitch: Float = 1.0f, // 0.75f..1.35f
    val voiceStyle: String = "warm", // "warm", "calm", "cheerful", "serious"
    val communicationStyle: String = "balanced", // "formal", "balanced", "casual"
    val humorLevel: Float = 0.35f, // 0f..1f
    val emotionIntensity: Float = 0.65f, // 0f..1f
    val responseLength: String = "balanced", // "concise", "balanced", "detailed"
    val avatarAnimationIntensity: Float = 0.8f, // 0.2f..1.0f
    val preferredLanguage: String = "auto", // "auto", "en", "ur", "ur-Latn", "hi"
    val aiSpeedMode: String = "balanced", // "fast", "balanced", "deep"
    val preferredAiModel: String = "gemini-4-hydrogen", // "gemini-4-hydrogen", "gemini-3.5-flash-lite"
    val continuousVoiceDefault: Boolean = false,
    val memoryEnabled: Boolean = true,
    val floatingBubbleEnabled: Boolean = false,
    val confirmConsequentialActions: Boolean = true,
    val pauseOnSensitiveScreens: Boolean = true,
    val autoStartLiveVoiceOnOpen: Boolean = false,
    val debugModeEnabled: Boolean = false,
    val maxTaskSteps: Int = 15,
    val actionTimeoutSeconds: Int = 25,
    val webSearchProviderUrl: String = "",
    val preferredPrivilegeMode: String = "normal", // "normal", "adb", "root"
    val appLockEnabled: Boolean = false,
    val appLockPinHash: String = "",
    val appLockPinSalt: String = "",
    val orchestrationMode: String = "fast", // "fast", "smart", "deep_research"
    val defaultProviderId: String = "firebase_gemini",
    val disabledProviderIds: String = "",
    val encryptedProviderKeysJson: String = "{}",
    val avatarLandmarksCompact: String = "",
    val directnessLevel: Float = 0.55f,
    val formalityLevel: Float = 0.45f,
    val ttsVolume: Float = 1.0f,
    val cloudSyncEnabled: Boolean = false,
    val lastCloudSyncAtMs: Long = 0L,
    val connectedGoogleEmail: String = "",
    val customVoiceNote: String = "",
    val themeMode: String = "dark" // "dark", "light", "system"
)

class NyvoraPreferencesRepository(private val context: Context) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val USER_NAME = stringPreferencesKey("user_name")
        val SELECTED_VOICE_ID = stringPreferencesKey("selected_voice_id")
        val SPEECH_SPEED = floatPreferencesKey("speech_speed")
        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val VOICE_STYLE = stringPreferencesKey("voice_style")
        val COMMUNICATION_STYLE = stringPreferencesKey("communication_style")
        val HUMOR_LEVEL = floatPreferencesKey("humor_level")
        val EMOTION_INTENSITY = floatPreferencesKey("emotion_intensity")
        val RESPONSE_LENGTH = stringPreferencesKey("response_length")
        val AVATAR_ANIMATION_INTENSITY = floatPreferencesKey("avatar_animation_intensity")
        val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val AI_SPEED_MODE = stringPreferencesKey("ai_speed_mode")
        val PREFERRED_AI_MODEL = stringPreferencesKey("preferred_ai_model")
        val CONTINUOUS_VOICE_DEFAULT = booleanPreferencesKey("continuous_voice_default")
        val MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
        val FLOATING_BUBBLE_ENABLED = booleanPreferencesKey("floating_bubble_enabled")
        val CONFIRM_CONSEQUENTIAL = booleanPreferencesKey("confirm_consequential")
        val PAUSE_SENSITIVE_SCREENS = booleanPreferencesKey("pause_sensitive_screens")
        val AUTO_START_VOICE = booleanPreferencesKey("auto_start_voice")
        val DEBUG_MODE_ENABLED = booleanPreferencesKey("debug_mode_enabled")
        val MAX_TASK_STEPS = intPreferencesKey("max_task_steps")
        val ACTION_TIMEOUT_SEC = intPreferencesKey("action_timeout_sec")
        val WEB_SEARCH_PROVIDER_URL = stringPreferencesKey("web_search_provider_url")
        val PRIVILEGE_MODE = stringPreferencesKey("preferred_privilege_mode")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_PIN_HASH = stringPreferencesKey("app_lock_pin_hash")
        val APP_LOCK_PIN_SALT = stringPreferencesKey("app_lock_pin_salt")
        val ORCHESTRATION_MODE = stringPreferencesKey("orchestration_mode")
        val DEFAULT_PROVIDER_ID = stringPreferencesKey("default_provider_id")
        val DISABLED_PROVIDER_IDS = stringPreferencesKey("disabled_provider_ids")
        val ENCRYPTED_PROVIDER_KEYS_JSON = stringPreferencesKey("encrypted_provider_keys_json")
        val AVATAR_LANDMARKS_COMPACT = stringPreferencesKey("avatar_landmarks_compact")
        val DIRECTNESS_LEVEL = floatPreferencesKey("directness_level")
        val FORMALITY_LEVEL = floatPreferencesKey("formality_level")
        val TTS_VOLUME = floatPreferencesKey("tts_volume")
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val LAST_CLOUD_SYNC_AT_MS = androidx.datastore.preferences.core.longPreferencesKey("last_cloud_sync_at_ms")
        val CONNECTED_GOOGLE_EMAIL = stringPreferencesKey("connected_google_email")
        val CUSTOM_VOICE_NOTE = stringPreferencesKey("custom_voice_note")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<NyvoraUserSettings> = context.nyvoraDataStore.data.map { prefs ->
        val rawVoice = prefs[Keys.SELECTED_VOICE_ID]
        val safeVoice = FemaleVoiceCatalog.resolveSafeFemaleVoice(rawVoice).id
        val rawModel = prefs[Keys.PREFERRED_AI_MODEL]
        val safeModel = if (rawModel == "gemini-3.5-flash-lite") rawModel else "gemini-4-hydrogen"
        val rawSpeedMode = prefs[Keys.AI_SPEED_MODE]
        val safeSpeedMode = if (rawSpeedMode in listOf("fast", "balanced", "deep")) rawSpeedMode!! else "balanced"
        val rawCommStyle = prefs[Keys.COMMUNICATION_STYLE]
        val safeCommStyle = if (rawCommStyle in listOf("formal", "balanced", "casual")) rawCommStyle!! else "balanced"
        val rawRespLen = prefs[Keys.RESPONSE_LENGTH]
        val safeRespLen = if (rawRespLen in listOf("concise", "balanced", "detailed")) rawRespLen!! else "balanced"
        val rawVoiceStyle = prefs[Keys.VOICE_STYLE]
        val safeVoiceStyle = if (rawVoiceStyle in listOf("warm", "calm", "cheerful", "serious")) rawVoiceStyle!! else "warm"

        val rawPriv = prefs[Keys.PRIVILEGE_MODE]
        val safePriv = if (rawPriv in listOf("normal", "adb", "root")) rawPriv!! else "normal"

        NyvoraUserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            userName = prefs[Keys.USER_NAME] ?: "Arman",
            selectedVoiceId = safeVoice,
            speechSpeed = (prefs[Keys.SPEECH_SPEED] ?: 1.0f).coerceIn(0.6f, 1.8f),
            voicePitch = (prefs[Keys.VOICE_PITCH] ?: 1.0f).coerceIn(0.75f, 1.35f),
            voiceStyle = safeVoiceStyle,
            communicationStyle = safeCommStyle,
            humorLevel = (prefs[Keys.HUMOR_LEVEL] ?: 0.35f).coerceIn(0f, 1f),
            emotionIntensity = (prefs[Keys.EMOTION_INTENSITY] ?: 0.65f).coerceIn(0f, 1f),
            responseLength = safeRespLen,
            avatarAnimationIntensity = (prefs[Keys.AVATAR_ANIMATION_INTENSITY] ?: 0.8f).coerceIn(0.2f, 1f),
            preferredLanguage = prefs[Keys.PREFERRED_LANGUAGE] ?: "auto",
            aiSpeedMode = safeSpeedMode,
            preferredAiModel = safeModel,
            continuousVoiceDefault = prefs[Keys.CONTINUOUS_VOICE_DEFAULT] ?: false,
            memoryEnabled = prefs[Keys.MEMORY_ENABLED] ?: true,
            floatingBubbleEnabled = prefs[Keys.FLOATING_BUBBLE_ENABLED] ?: false,
            confirmConsequentialActions = prefs[Keys.CONFIRM_CONSEQUENTIAL] ?: true,
            pauseOnSensitiveScreens = prefs[Keys.PAUSE_SENSITIVE_SCREENS] ?: true,
            autoStartLiveVoiceOnOpen = prefs[Keys.AUTO_START_VOICE] ?: false,
            debugModeEnabled = prefs[Keys.DEBUG_MODE_ENABLED] ?: false,
            maxTaskSteps = (prefs[Keys.MAX_TASK_STEPS] ?: 15).coerceIn(5, 30),
            actionTimeoutSeconds = (prefs[Keys.ACTION_TIMEOUT_SEC] ?: 25).coerceIn(10, 60),
            webSearchProviderUrl = prefs[Keys.WEB_SEARCH_PROVIDER_URL] ?: "",
            preferredPrivilegeMode = safePriv,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            appLockPinHash = prefs[Keys.APP_LOCK_PIN_HASH] ?: "",
            appLockPinSalt = prefs[Keys.APP_LOCK_PIN_SALT] ?: "",
            orchestrationMode = prefs[Keys.ORCHESTRATION_MODE]?.takeIf { it in listOf("fast", "smart", "deep_research") } ?: "fast",
            defaultProviderId = prefs[Keys.DEFAULT_PROVIDER_ID]?.ifBlank { "firebase_gemini" } ?: "firebase_gemini",
            disabledProviderIds = prefs[Keys.DISABLED_PROVIDER_IDS] ?: "",
            encryptedProviderKeysJson = prefs[Keys.ENCRYPTED_PROVIDER_KEYS_JSON] ?: "{}",
            avatarLandmarksCompact = prefs[Keys.AVATAR_LANDMARKS_COMPACT] ?: "",
            directnessLevel = (prefs[Keys.DIRECTNESS_LEVEL] ?: 0.55f).coerceIn(0f, 1f),
            formalityLevel = (prefs[Keys.FORMALITY_LEVEL] ?: 0.45f).coerceIn(0f, 1f),
            ttsVolume = (prefs[Keys.TTS_VOLUME] ?: 1.0f).coerceIn(0f, 1f),
            cloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            lastCloudSyncAtMs = prefs[Keys.LAST_CLOUD_SYNC_AT_MS] ?: 0L,
            connectedGoogleEmail = prefs[Keys.CONNECTED_GOOGLE_EMAIL] ?: "",
            customVoiceNote = prefs[Keys.CUSTOM_VOICE_NOTE] ?: "",
            themeMode = prefs[Keys.THEME_MODE]?.takeIf { it in listOf("dark", "light", "system") } ?: "dark"
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setUserName(name: String) {
        context.nyvoraDataStore.edit { it[Keys.USER_NAME] = name.trim().ifEmpty { "Arman" } }
    }

    suspend fun setSelectedVoice(voiceId: String) {
        val safe = FemaleVoiceCatalog.resolveSafeFemaleVoice(voiceId).id
        context.nyvoraDataStore.edit { it[Keys.SELECTED_VOICE_ID] = safe }
    }

    suspend fun setSpeechSpeed(speed: Float) {
        context.nyvoraDataStore.edit { it[Keys.SPEECH_SPEED] = speed.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setVoicePitch(pitch: Float) {
        context.nyvoraDataStore.edit { it[Keys.VOICE_PITCH] = pitch.coerceIn(0.75f, 1.35f) }
    }

    suspend fun setVoiceStyle(style: String) {
        val safe = if (style in listOf("warm", "calm", "cheerful", "serious")) style else "warm"
        context.nyvoraDataStore.edit { it[Keys.VOICE_STYLE] = safe }
    }

    suspend fun setCommunicationStyle(style: String) {
        val safe = if (style in listOf("formal", "balanced", "casual")) style else "balanced"
        context.nyvoraDataStore.edit { it[Keys.COMMUNICATION_STYLE] = safe }
    }

    suspend fun setHumorLevel(level: Float) {
        context.nyvoraDataStore.edit { it[Keys.HUMOR_LEVEL] = level.coerceIn(0f, 1f) }
    }

    suspend fun setEmotionIntensity(intensity: Float) {
        context.nyvoraDataStore.edit { it[Keys.EMOTION_INTENSITY] = intensity.coerceIn(0f, 1f) }
    }

    suspend fun setResponseLength(length: String) {
        val safe = if (length in listOf("concise", "balanced", "detailed")) length else "balanced"
        context.nyvoraDataStore.edit { it[Keys.RESPONSE_LENGTH] = safe }
    }

    suspend fun setAvatarAnimationIntensity(intensity: Float) {
        context.nyvoraDataStore.edit { it[Keys.AVATAR_ANIMATION_INTENSITY] = intensity.coerceIn(0.2f, 1f) }
    }

    suspend fun setPreferredLanguage(lang: String) {
        context.nyvoraDataStore.edit { it[Keys.PREFERRED_LANGUAGE] = lang }
    }

    suspend fun setAiSpeedMode(mode: String) {
        val safe = if (mode in listOf("fast", "balanced", "deep")) mode else "balanced"
        context.nyvoraDataStore.edit { it[Keys.AI_SPEED_MODE] = safe }
    }

    suspend fun setPreferredAiModel(model: String) {
        val safe = if (model == "gemini-3.5-flash-lite") model else "gemini-4-hydrogen"
        context.nyvoraDataStore.edit { it[Keys.PREFERRED_AI_MODEL] = safe }
    }

    suspend fun setContinuousVoiceDefault(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.CONTINUOUS_VOICE_DEFAULT] = enabled }
    }

    suspend fun setDebugModeEnabled(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.DEBUG_MODE_ENABLED] = enabled }
    }

    suspend fun setMemoryEnabled(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.MEMORY_ENABLED] = enabled }
    }

    suspend fun setFloatingBubbleEnabled(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.FLOATING_BUBBLE_ENABLED] = enabled }
    }

    suspend fun setConfirmConsequentialActions(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.CONFIRM_CONSEQUENTIAL] = enabled }
    }

    suspend fun setPauseOnSensitiveScreens(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.PAUSE_SENSITIVE_SCREENS] = enabled }
    }

    suspend fun setMaxTaskSteps(steps: Int) {
        context.nyvoraDataStore.edit { it[Keys.MAX_TASK_STEPS] = steps.coerceIn(5, 30) }
    }

    suspend fun setActionTimeoutSeconds(seconds: Int) {
        context.nyvoraDataStore.edit { it[Keys.ACTION_TIMEOUT_SEC] = seconds.coerceIn(10, 60) }
    }

    suspend fun setWebSearchProviderUrl(url: String) {
        context.nyvoraDataStore.edit { it[Keys.WEB_SEARCH_PROVIDER_URL] = url.trim() }
    }

    suspend fun setPreferredPrivilegeMode(mode: String) {
        val safe = if (mode in listOf("normal", "adb", "root")) mode else "normal"
        context.nyvoraDataStore.edit { it[Keys.PRIVILEGE_MODE] = safe }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setAppLockPin(hash: String, salt: String) {
        context.nyvoraDataStore.edit {
            it[Keys.APP_LOCK_PIN_HASH] = hash
            it[Keys.APP_LOCK_PIN_SALT] = salt
            it[Keys.APP_LOCK_ENABLED] = hash.isNotBlank() && salt.isNotBlank()
        }
    }

    suspend fun clearAppLockPin() {
        context.nyvoraDataStore.edit {
            it[Keys.APP_LOCK_PIN_HASH] = ""
            it[Keys.APP_LOCK_PIN_SALT] = ""
            it[Keys.APP_LOCK_ENABLED] = false
        }
    }

    suspend fun setOrchestrationMode(mode: String) {
        val safe = if (mode in listOf("fast", "smart", "deep_research")) mode else "fast"
        context.nyvoraDataStore.edit { it[Keys.ORCHESTRATION_MODE] = safe }
    }

    suspend fun setDefaultProviderId(providerId: String) {
        context.nyvoraDataStore.edit { it[Keys.DEFAULT_PROVIDER_ID] = providerId.ifBlank { "firebase_gemini" } }
    }

    suspend fun setDisabledProviderIds(csv: String) {
        context.nyvoraDataStore.edit { it[Keys.DISABLED_PROVIDER_IDS] = csv }
    }

    suspend fun setEncryptedProviderKeysJson(json: String) {
        context.nyvoraDataStore.edit { it[Keys.ENCRYPTED_PROVIDER_KEYS_JSON] = json }
    }

    suspend fun setAvatarLandmarksCompact(compact: String) {
        context.nyvoraDataStore.edit { it[Keys.AVATAR_LANDMARKS_COMPACT] = compact }
    }

    suspend fun setDirectnessLevel(level: Float) {
        context.nyvoraDataStore.edit { it[Keys.DIRECTNESS_LEVEL] = level.coerceIn(0f, 1f) }
    }

    suspend fun setFormalityLevel(level: Float) {
        context.nyvoraDataStore.edit { it[Keys.FORMALITY_LEVEL] = level.coerceIn(0f, 1f) }
    }

    suspend fun setTtsVolume(volume: Float) {
        context.nyvoraDataStore.edit { it[Keys.TTS_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        context.nyvoraDataStore.edit { it[Keys.CLOUD_SYNC_ENABLED] = enabled }
    }

    suspend fun setLastCloudSyncAtMs(timestampMs: Long) {
        context.nyvoraDataStore.edit { it[Keys.LAST_CLOUD_SYNC_AT_MS] = timestampMs.coerceAtLeast(0L) }
    }

    suspend fun setConnectedGoogleEmail(email: String) {
        context.nyvoraDataStore.edit { it[Keys.CONNECTED_GOOGLE_EMAIL] = email.trim() }
    }

    suspend fun setCustomVoiceNote(note: String) {
        context.nyvoraDataStore.edit { it[Keys.CUSTOM_VOICE_NOTE] = note.trim().take(240) }
    }

    suspend fun setThemeMode(mode: String) {
        val safe = if (mode in listOf("dark", "light", "system")) mode else "dark"
        context.nyvoraDataStore.edit { it[Keys.THEME_MODE] = safe }
    }
}
