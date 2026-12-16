package com.tunebridge.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.tunebridge.app.domain.model.AppleCredentials
import com.tunebridge.app.domain.model.QqCredentials
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 本地加密凭证存储（零后台上传，支持一键清除）
 */
class CredentialStore(context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context.applicationContext,
            PREF_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveQqCredentials(credentials: QqCredentials) {
        prefs.edit().putString(KEY_QQ_CRED, json.encodeToString(credentials)).apply()
    }

    fun getQqCredentials(): QqCredentials? {
        val raw = prefs.getString(KEY_QQ_CRED, null) ?: return null
        return runCatching { json.decodeFromString<QqCredentials>(raw) }.getOrNull()
    }

    fun saveAppleCredentials(credentials: AppleCredentials) {
        prefs.edit().putString(KEY_APPLE_CRED, json.encodeToString(credentials)).apply()
    }

    fun getAppleCredentials(): AppleCredentials? {
        val raw = prefs.getString(KEY_APPLE_CRED, null) ?: return null
        return runCatching { json.decodeFromString<AppleCredentials>(raw) }.getOrNull()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    fun clearQq() {
        prefs.edit().remove(KEY_QQ_CRED).apply()
    }

    fun clearApple() {
        prefs.edit().remove(KEY_APPLE_CRED).apply()
    }

    private companion object {
        const val PREF_FILE = "tunebridge_secure_prefs"
        const val KEY_QQ_CRED = "qq_credentials"
        const val KEY_APPLE_CRED = "apple_credentials"
    }
}
