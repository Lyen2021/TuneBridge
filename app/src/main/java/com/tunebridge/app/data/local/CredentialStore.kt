package com.tunebridge.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.tunebridge.app.domain.model.AppleCredentials
import com.tunebridge.app.domain.model.QqCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore

/**
 * 本地加密凭证存储（零后台上传，支持一键清除）
 * - MasterKey 与 EncryptedSharedPreferences 全部在 Dispatchers.IO 后台异步初始化与读写，避免主线程卡顿
 * - 捕获 Keystore / Tink 损坏导致的 GeneralSecurityException / IOException 并自动清理重建，防止启动崩溃
 */
class CredentialStore(context: Context) {

    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val initMutex = Mutex()

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    /**
     * 非敏感应用配置（通知权限首次申请标记等），独立存储于普通 SharedPreferences，不依赖 Keystore
     */
    private val appPrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(APP_PREF_FILE, Context.MODE_PRIVATE)
    }

    fun hasRequestedNotificationPermission(): Boolean {
        return appPrefs.getBoolean(KEY_NOTIF_PERM_REQUESTED, false)
    }

    fun markNotificationPermissionRequested() {
        appPrefs.edit().putBoolean(KEY_NOTIF_PERM_REQUESTED, true).apply()
    }

    suspend fun saveQqCredentials(credentials: QqCredentials) {
        withEncryptedPrefs { prefs ->
            prefs.edit().putString(KEY_QQ_CRED, json.encodeToString(credentials)).apply()
        }
    }

    suspend fun getQqCredentials(): QqCredentials? {
        val raw = withEncryptedPrefs { prefs ->
            prefs.getString(KEY_QQ_CRED, null)
        } ?: return null
        return runCatching { json.decodeFromString<QqCredentials>(raw) }.getOrNull()
    }

    suspend fun saveAppleCredentials(credentials: AppleCredentials) {
        withEncryptedPrefs { prefs ->
            prefs.edit().putString(KEY_APPLE_CRED, json.encodeToString(credentials)).apply()
        }
    }

    suspend fun getAppleCredentials(): AppleCredentials? {
        val raw = withEncryptedPrefs { prefs ->
            prefs.getString(KEY_APPLE_CRED, null)
        } ?: return null
        return runCatching { json.decodeFromString<AppleCredentials>(raw) }.getOrNull()
    }

    suspend fun clearAll() {
        withEncryptedPrefs { prefs ->
            prefs.edit().clear().apply()
        }
    }

    suspend fun clearQq() {
        withEncryptedPrefs { prefs ->
            prefs.edit().remove(KEY_QQ_CRED).apply()
        }
    }

    suspend fun clearApple() {
        withEncryptedPrefs { prefs ->
            prefs.edit().remove(KEY_APPLE_CRED).apply()
        }
    }

    private suspend fun <T> withEncryptedPrefs(block: (SharedPreferences) -> T): T? {
        return withContext(Dispatchers.IO) {
            val prefs = getOrInitPrefsLocked() ?: return@withContext null
            try {
                block(prefs)
            } catch (e: Exception) {
                if (isRecoverableCryptoFailure(e)) {
                    val rebuilt = recoverAndRebuildPrefsLocked() ?: return@withContext null
                    runCatching { block(rebuilt) }.getOrNull()
                } else {
                    throw e
                }
            }
        }
    }

    private suspend fun getOrInitPrefsLocked(): SharedPreferences? {
        cachedPrefs?.let { return it }
        return initMutex.withLock {
            cachedPrefs?.let { return@withLock it }
            createEncryptedPrefsWithRecovery().also { cachedPrefs = it }
        }
    }

    private suspend fun recoverAndRebuildPrefsLocked(): SharedPreferences? {
        return initMutex.withLock {
            cachedPrefs = null
            resetCorruptedEncryptedStore()
            runCatching { buildEncryptedPrefs() }.getOrNull().also { cachedPrefs = it }
        }
    }

    private fun createEncryptedPrefsWithRecovery(): SharedPreferences? {
        return try {
            buildEncryptedPrefs()
        } catch (e: Exception) {
            if (!isRecoverableCryptoFailure(e)) {
                throw e
            }
            resetCorruptedEncryptedStore()
            runCatching { buildEncryptedPrefs() }.getOrNull()
        }
    }

    private fun buildEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            appContext,
            PREF_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun resetCorruptedEncryptedStore() {
        runCatching {
            appContext.deleteSharedPreferences(PREF_FILE)
        }
        runCatching {
            val xmlFile = File(appContext.applicationInfo.dataDir, "shared_prefs/$PREF_FILE.xml")
            if (xmlFile.exists()) {
                xmlFile.delete()
            }
        }
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        }
    }

    private fun isRecoverableCryptoFailure(e: Throwable): Boolean {
        return generateSequence(e) { it.cause }.take(6).any { ex ->
            ex is GeneralSecurityException ||
                ex is IOException ||
                ex is SecurityException
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val PREF_FILE = "tunebridge_secure_prefs"
        const val KEY_QQ_CRED = "qq_credentials"
        const val KEY_APPLE_CRED = "apple_credentials"
        const val APP_PREF_FILE = "tunebridge_app_prefs"
        const val KEY_NOTIF_PERM_REQUESTED = "notification_permission_requested"
    }
}
