package com.example.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed AES-256-GCM encryption utility for sensitive locally stored memories
 * and user configuration values. Falls back gracefully in Robolectric/JVM unit tests when
 * AndroidKeyStore provider is unavailable.
 */
class KeystoreCryptoManager {
    companion object {
        private const val TAG = "KeystoreCrypto"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "nyvora_memory_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_ENCRYPTED = "ENC_V1:"
    }

    val isHardwareBackedAvailable: Boolean
        get() = try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            true
        } catch (_: Exception) {
            false
        }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encryptRequired(plainText: String): Result<String> {
        if (plainText.isEmpty()) return Result.success("")
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            PREFIX_ENCRYPTED + Base64.encodeToString(combined, Base64.NO_WRAP)
        }
    }

    fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return plainText
        return encryptRequired(plainText).getOrElse { e ->
            Log.w(TAG, "Keystore encryption unavailable; storing plaintext in current environment", e)
            plainText
        }
    }

    fun decrypt(storedText: String): String {
        if (!storedText.startsWith(PREFIX_ENCRYPTED)) return storedText
        return try {
            val payload = Base64.decode(storedText.removePrefix(PREFIX_ENCRYPTED), Base64.NO_WRAP)
            val ivSize = payload[0].toInt() and 0xFF
            val iv = payload.copyOfRange(1, 1 + ivSize)
            val cipherBytes = payload.copyOfRange(1 + ivSize, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decrypt Keystore payload", e)
            "[Encrypted payload unavailable]"
        }
    }
}
