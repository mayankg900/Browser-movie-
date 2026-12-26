package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.BoostProfile
import com.example.data.model.SearchEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aeroDataStore: DataStore<Preferences> by preferencesDataStore(name = "aerodl_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val BOOST_PROFILE = stringPreferencesKey("boost_profile")
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val AD_SHIELD = booleanPreferencesKey("ad_shield")
        val AUTO_SNIFF = booleanPreferencesKey("auto_sniff")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val SPEED_LIMIT_KB = intPreferencesKey("speed_limit_kb")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val AUTO_EXPORT = booleanPreferencesKey("auto_export")
    }

    val settingsFlow: Flow<AppSettings> = context.aeroDataStore.data.map { prefs ->
        val profile = runCatching {
            BoostProfile.valueOf(prefs[Keys.BOOST_PROFILE] ?: BoostProfile.TURBO.name)
        }.getOrDefault(BoostProfile.TURBO)
        val searchEngine = runCatching {
            SearchEngine.valueOf(prefs[Keys.SEARCH_ENGINE] ?: SearchEngine.DUCKDUCKGO.name)
        }.getOrDefault(SearchEngine.DUCKDUCKGO)

        AppSettings(
            boostProfile = profile,
            defaultThreads = (prefs[Keys.DEFAULT_THREADS] ?: profile.defaultThreads).coerceIn(1, 16),
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: profile.maxConcurrent).coerceIn(1, 6),
            adShieldEnabled = prefs[Keys.AD_SHIELD] ?: true,
            autoSniffEnabled = prefs[Keys.AUTO_SNIFF] ?: true,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            desktopModeDefault = prefs[Keys.DESKTOP_MODE] ?: false,
            speedLimitKbPerSec = (prefs[Keys.SPEED_LIMIT_KB] ?: 0).coerceAtLeast(0),
            searchEngine = searchEngine,
            autoExportToDownloads = prefs[Keys.AUTO_EXPORT] ?: true
        )
    }

    suspend fun setBoostProfile(profile: BoostProfile) {
        context.aeroDataStore.edit { prefs ->
            prefs[Keys.BOOST_PROFILE] = profile.name
            prefs[Keys.DEFAULT_THREADS] = profile.defaultThreads
            prefs[Keys.MAX_CONCURRENT] = profile.maxConcurrent
        }
    }

    suspend fun setDefaultThreads(threads: Int) {
        context.aeroDataStore.edit { it[Keys.DEFAULT_THREADS] = threads.coerceIn(1, 16) }
    }

    suspend fun setMaxConcurrent(maxConcurrent: Int) {
        context.aeroDataStore.edit { it[Keys.MAX_CONCURRENT] = maxConcurrent.coerceIn(1, 6) }
    }

    suspend fun setAdShieldEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.AD_SHIELD] = enabled }
    }

    suspend fun setAutoSniffEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.AUTO_SNIFF] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setDesktopModeDefault(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.DESKTOP_MODE] = enabled }
    }

    suspend fun setSpeedLimitKbPerSec(limitKb: Int) {
        context.aeroDataStore.edit { it[Keys.SPEED_LIMIT_KB] = limitKb.coerceAtLeast(0) }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.aeroDataStore.edit { it[Keys.SEARCH_ENGINE] = engine.name }
    }

    suspend fun setAutoExport(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.AUTO_EXPORT] = enabled }
    }
}
