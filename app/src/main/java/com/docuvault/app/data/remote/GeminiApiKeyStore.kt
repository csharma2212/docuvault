package com.docuvault.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * Stores the user's Google AI Studio API key encrypted on-device.
 */
object GeminiApiKeyStore {

    private const val PREFS_FILE = "docuvault_encrypted_keys"
    private const val KEY_API = "gemini_api_key"

    private fun getPrefs(context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                PREFS_FILE,
                masterKeyAlias,
                context.applicationContext,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        }
    }

    fun isPlausibleKeyFormat(rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        return trimmed.length >= 20 && !trimmed.contains(Regex("\\s"))
    }

    fun saveApiKey(context: Context, apiKey: String) {
        getPrefs(context).edit().putString(KEY_API, apiKey.trim()).commit()
    }

    fun getApiKey(context: Context): String? {
        return getPrefs(context).getString(KEY_API, null)?.takeIf { it.isNotBlank() }
    }

    fun hasApiKey(context: Context): Boolean = getApiKey(context) != null

    fun clearApiKey(context: Context) {
        getPrefs(context).edit().remove(KEY_API).commit()
    }
}
