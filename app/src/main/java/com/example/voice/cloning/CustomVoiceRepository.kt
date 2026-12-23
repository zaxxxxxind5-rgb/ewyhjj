package com.example.voice.cloning

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.security.KeystoreCryptoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

private val Context.customVoiceDataStore by preferencesDataStore(name = "nyvora_custom_voices")

data class CustomVoiceSettingsSnapshot(
    val isEnabled: Boolean = false,
    val activeVoiceProfileId: String = "",
    val selectedProviderId: String = CustomVoiceProviderRegistry.ID_ELEVENLABS,
    val hasApiKeyConfigured: Boolean = false,
    val profiles: List<CustomVoiceProfile> = emptyList(),
    val agentVoiceOverrides: Map<String, String> = emptyMap()
) {
    val activeProfile: CustomVoiceProfile?
        get() = profiles.firstOrNull { it.id == activeVoiceProfileId }
            ?: profiles.firstOrNull()
}

/**
 * Persists custom voice profiles, active selection, per-agent voice overrides,
 * and Android Keystore-encrypted voice-provider API keys across app restarts and reboots.
 */
class CustomVoiceRepository(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private object Keys {
        val ENABLED = booleanPreferencesKey("custom_voice_enabled")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_custom_voice_id")
        val SELECTED_PROVIDER_ID = stringPreferencesKey("selected_voice_provider_id")
        val PROFILES_JSON = stringPreferencesKey("custom_voice_profiles_json")
        val ENCRYPTED_KEYS_JSON = stringPreferencesKey("encrypted_voice_provider_keys_json")
        val AGENT_OVERRIDES_JSON = stringPreferencesKey("agent_voice_overrides_json")
    }

    val snapshotFlow: Flow<CustomVoiceSettingsSnapshot> = context.customVoiceDataStore.data.map { prefs ->
        val providerId = prefs[Keys.SELECTED_PROVIDER_ID]?.ifBlank { CustomVoiceProviderRegistry.ID_ELEVENLABS }
            ?: CustomVoiceProviderRegistry.ID_ELEVENLABS
        val encryptedKeys = parseStringMap(prefs[Keys.ENCRYPTED_KEYS_JSON].orEmpty())
        val profiles = parseProfiles(prefs[Keys.PROFILES_JSON].orEmpty())
        val activeId = prefs[Keys.ACTIVE_PROFILE_ID].orEmpty()
        CustomVoiceSettingsSnapshot(
            isEnabled = prefs[Keys.ENABLED] ?: false,
            activeVoiceProfileId = activeId,
            selectedProviderId = providerId,
            hasApiKeyConfigured = !encryptedKeys[providerId].isNullOrBlank(),
            profiles = profiles,
            agentVoiceOverrides = parseStringMap(prefs[Keys.AGENT_OVERRIDES_JSON].orEmpty())
        )
    }

    suspend fun getDecryptedApiKey(providerId: String): String {
        val prefs = context.customVoiceDataStore.data.first()
        val encrypted = parseStringMap(prefs[Keys.ENCRYPTED_KEYS_JSON].orEmpty())[providerId].orEmpty()
        if (encrypted.isBlank()) return ""
        val decrypted = cryptoManager.decrypt(encrypted)
        return if (decrypted == "[Encrypted payload unavailable]") "" else decrypted
    }

    suspend fun saveProviderApiKey(providerId: String, rawApiKey: String): Result<Unit> {
        val clean = rawApiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("API key cannot be empty."))
        val encrypted = cryptoManager.encryptRequired(clean).getOrElse { err ->
            return Result.failure(
                IllegalStateException("Android Keystore encryption unavailable; key was NOT saved in plaintext.", err)
            )
        }
        context.customVoiceDataStore.edit { prefs ->
            val map = parseStringMap(prefs[Keys.ENCRYPTED_KEYS_JSON].orEmpty()).toMutableMap()
            map[providerId] = encrypted
            prefs[Keys.ENCRYPTED_KEYS_JSON] = serializeStringMap(map)
        }
        return Result.success(Unit)
    }

    suspend fun clearProviderApiKey(providerId: String) {
        context.customVoiceDataStore.edit { prefs ->
            val map = parseStringMap(prefs[Keys.ENCRYPTED_KEYS_JSON].orEmpty()).toMutableMap()
            map.remove(providerId)
            prefs[Keys.ENCRYPTED_KEYS_JSON] = serializeStringMap(map)
        }
    }

    suspend fun setCustomVoiceEnabled(enabled: Boolean) {
        context.customVoiceDataStore.edit { prefs ->
            prefs[Keys.ENABLED] = enabled
        }
    }

    suspend fun setSelectedProviderId(providerId: String) {
        context.customVoiceDataStore.edit { prefs ->
            prefs[Keys.SELECTED_PROVIDER_ID] = providerId
        }
    }

    suspend fun saveAndSelectProfile(profile: CustomVoiceProfile, enableImmediately: Boolean = true) {
        context.customVoiceDataStore.edit { prefs ->
            val existing = parseProfiles(prefs[Keys.PROFILES_JSON].orEmpty()).toMutableList()
            existing.removeAll { it.id == profile.id || (it.providerId == profile.providerId && it.providerVoiceId == profile.providerVoiceId) }
            existing.add(0, profile)
            prefs[Keys.PROFILES_JSON] = serializeProfiles(existing)
            prefs[Keys.ACTIVE_PROFILE_ID] = profile.id
            if (enableImmediately) prefs[Keys.ENABLED] = true
        }
    }

    suspend fun selectActiveProfile(profileId: String, enableImmediately: Boolean = true) {
        context.customVoiceDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_PROFILE_ID] = profileId
            if (enableImmediately) prefs[Keys.ENABLED] = profileId.isNotBlank()
        }
    }

    suspend fun restoreDefaultVoice() {
        context.customVoiceDataStore.edit { prefs ->
            prefs[Keys.ENABLED] = false
        }
    }

    suspend fun removeProfileLocally(profileId: String) {
        context.customVoiceDataStore.edit { prefs ->
            val remaining = parseProfiles(prefs[Keys.PROFILES_JSON].orEmpty()).filterNot { it.id == profileId }
            prefs[Keys.PROFILES_JSON] = serializeProfiles(remaining)
            if (prefs[Keys.ACTIVE_PROFILE_ID] == profileId) {
                prefs[Keys.ACTIVE_PROFILE_ID] = remaining.firstOrNull()?.id.orEmpty()
                if (remaining.isEmpty()) prefs[Keys.ENABLED] = false
            }
            val overrides = parseStringMap(prefs[Keys.AGENT_OVERRIDES_JSON].orEmpty()).toMutableMap()
            overrides.entries.removeAll { it.value == profileId }
            prefs[Keys.AGENT_OVERRIDES_JSON] = serializeStringMap(overrides)
        }
    }

    suspend fun setAgentVoiceOverride(agentId: String, profileIdOrEmpty: String) {
        context.customVoiceDataStore.edit { prefs ->
            val map = parseStringMap(prefs[Keys.AGENT_OVERRIDES_JSON].orEmpty()).toMutableMap()
            if (profileIdOrEmpty.isBlank()) map.remove(agentId) else map[agentId] = profileIdOrEmpty
            prefs[Keys.AGENT_OVERRIDES_JSON] = serializeStringMap(map)
        }
    }

    fun resolveProfileForAgent(snapshot: CustomVoiceSettingsSnapshot, agentId: String?): CustomVoiceProfile? {
        if (!snapshot.isEnabled) return null
        val overrideId = if (!agentId.isNullOrBlank()) snapshot.agentVoiceOverrides[agentId] else null
        if (!overrideId.isNullOrBlank()) {
            snapshot.profiles.firstOrNull { it.id == overrideId }?.let { return it }
        }
        return snapshot.activeProfile
    }

    companion object {
        fun pcm16LeBytesToShortArray(bytes: ByteArray): ShortArray {
            val count = bytes.size / 2
            val out = ShortArray(count)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                out[i] = buf.getShort(i * 2)
            }
            return out
        }

        internal fun serializeProfiles(profiles: List<CustomVoiceProfile>): String {
            val arr = JSONArray()
            profiles.forEach { p ->
                arr.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("providerId", p.providerId)
                        put("providerVoiceId", p.providerVoiceId)
                        put("languageHint", p.languageHint)
                        put("sampleDurationMs", p.sampleDurationMs)
                        put("sampleFormat", p.sampleFormat)
                        put("consentConfirmedAtMs", p.consentConfirmedAtMs)
                        put("createdAtMs", p.createdAtMs)
                        put("isVerified", p.isVerified)
                    }
                )
            }
            return arr.toString()
        }

        internal fun parseProfiles(raw: String): List<CustomVoiceProfile> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val voiceId = o.optString("providerVoiceId", "")
                        if (voiceId.isBlank()) continue
                        add(
                            CustomVoiceProfile(
                                id = o.optString("id"),
                                name = o.optString("name", "Custom Voice"),
                                providerId = o.optString("providerId", CustomVoiceProviderRegistry.ID_ELEVENLABS),
                                providerVoiceId = voiceId,
                                languageHint = o.optString("languageHint", "multilingual"),
                                sampleDurationMs = o.optLong("sampleDurationMs", 0L),
                                sampleFormat = o.optString("sampleFormat", ""),
                                consentConfirmedAtMs = o.optLong("consentConfirmedAtMs", 0L),
                                createdAtMs = o.optLong("createdAtMs", 0L),
                                isVerified = o.optBoolean("isVerified", false)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        private fun serializeStringMap(map: Map<String, String>): String {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            return obj.toString()
        }

        private fun parseStringMap(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val out = mutableMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    out[k] = obj.optString(k, "")
                }
                out
            }.getOrDefault(emptyMap())
        }
    }
}
