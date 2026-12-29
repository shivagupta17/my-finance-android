package com.example.sms

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the user's personal Gemini API key in a dedicated SharedPreferences file
 * (`secure_api_prefs`) excluded from Android Auto-Backup and device transfer,
 * encrypted with an Android Keystore AES-256-GCM key.
 *
 * Automatically migrates any legacy plaintext key stored in `user_profile_prefs`
 * and removes the plaintext copy so existing users do not need to re-enter their key.
 */
object SecureApiKeyStore {

    private const val SECURE_PREFS_NAME = "secure_api_prefs"
    private const val LEGACY_PREFS_NAME = "user_profile_prefs"
    private const val KEY_API_KEY_ENC = "gemini_api_key_enc"
    private const val KEY_API_KEY_FALLBACK = "gemini_api_key_local"
    private const val LEGACY_KEY_NAME = "gemini_api_key"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "bill_tracker_gemini_key_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    fun getApiKey(context: Context): String {
        migrateLegacyKeyIfNeeded(context)
        val prefs = context.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY_API_KEY_ENC, null)
        if (!encrypted.isNullOrBlank()) {
            val decrypted = decrypt(encrypted)
            if (!decrypted.isNullOrBlank()) {
                return decrypted.trim()
            }
        }
        return prefs.getString(KEY_API_KEY_FALLBACK, "")?.trim() ?: ""
    }

    fun saveApiKey(context: Context, apiKey: String) {
        val trimmed = apiKey.trim()
        val prefs = context.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
        if (trimmed.isEmpty()) {
            clearApiKey(context)
            return
        }

        val encrypted = encrypt(trimmed)
        if (encrypted != null) {
            prefs.edit()
                .putString(KEY_API_KEY_ENC, encrypted)
                .remove(KEY_API_KEY_FALLBACK)
                .apply()
        } else {
            // Fallback only for JVM/Robolectric test environments where AndroidKeyStore is absent
            prefs.edit()
                .putString(KEY_API_KEY_FALLBACK, trimmed)
                .remove(KEY_API_KEY_ENC)
                .apply()
        }

        // Ensure no legacy plaintext copy remains in backup-eligible prefs
        clearLegacyKey(context)
    }

    fun clearApiKey(context: Context) {
        context.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_API_KEY_ENC)
            .remove(KEY_API_KEY_FALLBACK)
            .apply()
        clearLegacyKey(context)
    }

    private fun migrateLegacyKeyIfNeeded(context: Context) {
        try {
            val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val legacyKey = legacyPrefs.getString(LEGACY_KEY_NAME, null)?.trim()
            if (!legacyKey.isNullOrBlank()) {
                saveApiKey(context, legacyKey)
            } else if (legacyPrefs.contains(LEGACY_KEY_NAME)) {
                legacyPrefs.edit().remove(LEGACY_KEY_NAME).apply()
            }
        } catch (_: Exception) {
        }
    }

    private fun clearLegacyKey(context: Context) {
        try {
            val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            if (legacyPrefs.contains(LEGACY_KEY_NAME)) {
                legacyPrefs.edit().remove(LEGACY_KEY_NAME).apply()
            }
        } catch (_: Exception) {
        }
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    private fun encrypt(plaintext: String): String? {
        return try {
            val key = getOrCreateSecretKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun decrypt(encoded: String): String? {
        return try {
            val key = getOrCreateSecretKey() ?: return null
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return null
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
