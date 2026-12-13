package com.sami.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureVault(context: Context) {
    private val prefs = context.getSharedPreferences("sami_secure_vault", Context.MODE_PRIVATE)
    private val alias = "sami_master_aes_key"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun resetKeyAlias() {
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
        }
    }

    fun putEncrypted(key: String, plainText: String) {
        val clean = plainText.trim()
        if (clean.isBlank()) {
            prefs.edit().remove(key).apply()
            return
        }
        try {
            encryptAndSave(key, clean)
        } catch (_: Exception) {
            resetKeyAlias()
            runCatching { encryptAndSave(key, clean) }
        }
    }

    private fun encryptAndSave(key: String, plainText: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val payload = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipherText, Base64.NO_WRAP)
        prefs.edit().putString(key, payload).apply()
    }

    fun getDecrypted(key: String): String {
        val payload = prefs.getString(key, null) ?: return ""
        val parts = payload.split(":")
        if (parts.size != 2) return ""
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun putBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    fun getBoolean(key: String, default: Boolean = false) = prefs.getBoolean(key, default)
    fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun getString(key: String, default: String = "") = prefs.getString(key, default) ?: default

    companion object {
        const val KEY_GEMINI_API = "enc_gemini_api_key"
        const val KEY_GEMINI_MODEL = "gemini_model"
        const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        const val KEY_HANDS_FREE_ENABLED = "hands_free_enabled"
        const val KEY_MEMORY_ENABLED = "memory_enabled"
        const val KEY_SCREEN_READ_CONSENT = "screen_read_consent"
        const val KEY_TTS_SPEECH_RATE = "tts_speech_rate"
        const val KEY_TTS_ENABLED = "tts_enabled"
        const val KEY_FAST_VOICE_MODE = "fast_voice_mode"
        const val KEY_VOICE_PROFILE = "voice_profile"
        const val KEY_PHONE_TTS_VOICE = "phone_tts_voice_name"
        const val KEY_PERSONA = "assistant_persona"
        const val KEY_PROACTIVE_CARE = "proactive_care_enabled"
        const val KEY_SYNC_BASE_URL = "sami_sync_base_url"
        const val KEY_GITHUB_REPO = "sami_github_repo"
        const val KEY_REMOTE_CONFIG_JSON = "sami_remote_config_json"
        const val KEY_REMOTE_CONFIG_VERSION = "sami_remote_config_version"
        const val KEY_LAST_SYNC_AT = "sami_last_sync_at"
    }
}
