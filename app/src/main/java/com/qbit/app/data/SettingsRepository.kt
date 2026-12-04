package com.qbit.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "qbit_settings")

data class AppSettings(
    val maxConcurrent: Int = 3,
    val maxSegments: Int = 8,
    val speedLimitKib: Long = 0, // KiB/s, 0 = unlimited
    val wifiOnly: Boolean = false,
    val theme: String = "system", // system | light | dark
    val clipboardMonitor: Boolean = true,
    val saveDirUri: String? = null, // global save folder (content tree URI string)
    val autoRetry: Boolean = true,
    val maxRetries: Int = 3,
    val onlyOnCharging: Boolean = false,
    val startAfterMillis: Long = 0, // scheduled start time; 0 = start immediately
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val MAX_SEGMENTS = intPreferencesKey("max_segments")
        val SPEED_LIMIT = longPreferencesKey("speed_limit_kib")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val THEME = stringPreferencesKey("theme")
        val CLIPBOARD_MONITOR = booleanPreferencesKey("clipboard_monitor")
        val SAVE_DIR_URI = stringPreferencesKey("save_dir_uri")
        val AUTO_RETRY = booleanPreferencesKey("auto_retry")
        val MAX_RETRIES = intPreferencesKey("max_retries")
        val ONLY_ON_CHARGING = booleanPreferencesKey("only_on_charging")
        val START_AFTER = longPreferencesKey("start_after")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            maxConcurrent = p[Keys.MAX_CONCURRENT] ?: 3,
            maxSegments = p[Keys.MAX_SEGMENTS] ?: 8,
            speedLimitKib = p[Keys.SPEED_LIMIT] ?: 0L,
            wifiOnly = p[Keys.WIFI_ONLY] ?: false,
            theme = p[Keys.THEME] ?: "system",
            clipboardMonitor = p[Keys.CLIPBOARD_MONITOR] ?: true,
            saveDirUri = p[Keys.SAVE_DIR_URI],
            autoRetry = p[Keys.AUTO_RETRY] ?: true,
            maxRetries = p[Keys.MAX_RETRIES] ?: 3,
            onlyOnCharging = p[Keys.ONLY_ON_CHARGING] ?: false,
            startAfterMillis = p[Keys.START_AFTER] ?: 0L,
        )
    }

    suspend fun setMaxConcurrent(v: Int) = context.dataStore.edit { it[Keys.MAX_CONCURRENT] = v }
    suspend fun setMaxSegments(v: Int) = context.dataStore.edit { it[Keys.MAX_SEGMENTS] = v }
    suspend fun setSpeedLimit(v: Long) = context.dataStore.edit { it[Keys.SPEED_LIMIT] = v }
    suspend fun setWifiOnly(v: Boolean) = context.dataStore.edit { it[Keys.WIFI_ONLY] = v }
    suspend fun setTheme(v: String) = context.dataStore.edit { it[Keys.THEME] = v }
    suspend fun setClipboardMonitor(v: Boolean) = context.dataStore.edit { it[Keys.CLIPBOARD_MONITOR] = v }
    suspend fun setSaveDirUri(v: String?) = context.dataStore.edit { if (v == null) it.remove(Keys.SAVE_DIR_URI) else it[Keys.SAVE_DIR_URI] = v }
    suspend fun setAutoRetry(v: Boolean) = context.dataStore.edit { it[Keys.AUTO_RETRY] = v }
    suspend fun setMaxRetries(v: Int) = context.dataStore.edit { it[Keys.MAX_RETRIES] = v }
    suspend fun setOnlyOnCharging(v: Boolean) = context.dataStore.edit { it[Keys.ONLY_ON_CHARGING] = v }
    suspend fun setStartAfterMillis(v: Long) = context.dataStore.edit { it[Keys.START_AFTER] = v }
}
