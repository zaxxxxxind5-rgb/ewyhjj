package com.example.core.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Provides optional local security lock for ARMAN JARVIS / NYVORA itself.
 *
 * Security & OS honesty:
 * - Uses Android KeyguardManager device credential confirmation (PIN/pattern/biometric) when available.
 * - Supports an optional in-app PIN stored strictly as a salted PBKDF2-HMAC-SHA256 hash (legacy SHA-256 hashes still verify).
 * - Non-rooted Android 15 / HyperOS apps CANNOT lock arbitrary third-party apps natively;
 *   this lock protects ARMAN JARVIS screens and saved personal data only.
 */
class AppSecurityManager(private val context: Context) {

    fun isDeviceCredentialSecure(): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isDeviceSecure
    }

    @Suppress("DEPRECATION")
    fun createDeviceCredentialIntent(
        title: String = "Unlock ARMAN JARVIS",
        description: String = "Confirm your device PIN, pattern, or biometric to continue."
    ): Intent? {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return null
        if (!km.isDeviceSecure) return null
        return km.createConfirmDeviceCredentialIntent(title, description)
    }

    companion object {
        const val LIMITATION_NOTE =
            "On non-rooted Android 15 / HyperOS, App Lock protects ARMAN JARVIS itself (chats, notes, reminders, visual memories). It cannot lock arbitrary third-party apps."

        private const val PBKDF2_PREFIX = "PBKDF2_V2:"
        private const val PBKDF2_ITERATIONS = 12_000
        private const val PBKDF2_KEY_BITS = 256

        fun generateSalt(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return Base64.encodeToString(bytes, Base64.NO_WRAP)
        }

        private fun decodeSalt(saltBase64: String): ByteArray = try {
            Base64.decode(saltBase64, Base64.NO_WRAP)
        } catch (_: Exception) {
            saltBase64.toByteArray(Charsets.UTF_8)
        }

        private fun legacySha256Hash(cleanPin: String, saltBytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256")
            var input = saltBytes + cleanPin.toByteArray(Charsets.UTF_8)
            repeat(500) {
                digest.reset()
                digest.update(saltBytes)
                input = digest.digest(input)
            }
            return Base64.encodeToString(input, Base64.NO_WRAP)
        }

        fun hashPin(pin: String, saltBase64: String): String {
            val cleanPin = pin.trim()
            val saltBytes = decodeSalt(saltBase64)
            return try {
                val spec = javax.crypto.spec.PBEKeySpec(
                    cleanPin.toCharArray(),
                    saltBytes,
                    PBKDF2_ITERATIONS,
                    PBKDF2_KEY_BITS
                )
                val skf = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                val derived = skf.generateSecret(spec).encoded
                spec.clearPassword()
                PBKDF2_PREFIX + Base64.encodeToString(derived, Base64.NO_WRAP)
            } catch (_: Exception) {
                legacySha256Hash(cleanPin, saltBytes)
            }
        }

        fun verifyPin(candidatePin: String, storedHash: String, storedSalt: String): Boolean {
            val clean = candidatePin.trim()
            if (clean.isBlank() || storedHash.isBlank() || storedSalt.isBlank()) return false
            val saltBytes = decodeSalt(storedSalt)
            val computed = if (storedHash.startsWith(PBKDF2_PREFIX)) {
                hashPin(clean, storedSalt)
            } else {
                legacySha256Hash(clean, saltBytes)
            }
            return constantTimeEquals(computed, storedHash)
        }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            val aBytes = a.toByteArray(Charsets.UTF_8)
            val bBytes = b.toByteArray(Charsets.UTF_8)
            return MessageDigest.isEqual(aBytes, bBytes)
        }
    }
}
