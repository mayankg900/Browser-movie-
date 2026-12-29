package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.BoostProfile
import com.example.data.model.SearchEngine
import com.example.engine.AdShield
import com.example.engine.RedirectGuardMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aeroDataStore: DataStore<Preferences> by preferencesDataStore(name = "aerodl_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val APP_THEME = stringPreferencesKey("app_theme_id")
        val BOOST_PROFILE = stringPreferencesKey("boost_profile")
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val PARALLEL_SOCKETS = booleanPreferencesKey("parallel_sockets")
        val DYNAMIC_STEALING = booleanPreferencesKey("dynamic_stealing")
        val STABILITY_LOCK = booleanPreferencesKey("stability_lock")
        val AD_SHIELD = booleanPreferencesKey("ad_shield")
        val POPUP_BLOCK = booleanPreferencesKey("popup_block")
        val REDIRECT_BLOCK = booleanPreferencesKey("redirect_block")
        val ANTI_OVERLAY = booleanPreferencesKey("anti_overlay")
        val REDIRECT_MODE = stringPreferencesKey("redirect_mode")
        val TRUSTED_HOSTS = stringSetPreferencesKey("trusted_hosts")
        val PAUSED_SHIELD_HOSTS = stringSetPreferencesKey("paused_shield_hosts")
        val AUTO_SNIFF = booleanPreferencesKey("auto_sniff")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val SPEED_LIMIT_KB = intPreferencesKey("speed_limit_kb")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val AUTO_EXPORT = booleanPreferencesKey("auto_export")
        val STORAGE_MODE = stringPreferencesKey("storage_mode")
        val CUSTOM_TREE_URI = stringPreferencesKey("custom_tree_uri")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    }

    val settingsFlow: Flow<AppSettings> = context.aeroDataStore.data.map { prefs ->
        val themeId = com.example.ui.theme.AeroThemeId.fromId(prefs[Keys.APP_THEME])
        com.example.ui.theme.AeroThemePrefs.save(context, themeId)
        val profile = runCatching {
            BoostProfile.valueOf(prefs[Keys.BOOST_PROFILE] ?: BoostProfile.TURBO.name)
        }.getOrDefault(BoostProfile.TURBO)
        val searchEngine = runCatching {
            SearchEngine.valueOf(prefs[Keys.SEARCH_ENGINE] ?: SearchEngine.DUCKDUCKGO.name)
        }.getOrDefault(SearchEngine.DUCKDUCKGO)
        val redirectMode = runCatching {
            RedirectGuardMode.valueOf(prefs[Keys.REDIRECT_MODE] ?: RedirectGuardMode.SMART.name)
        }.getOrDefault(RedirectGuardMode.SMART)
        val storageMode = com.example.data.model.StorageMode.fromName(prefs[Keys.STORAGE_MODE])

        AppSettings(
            appTheme = themeId,
            boostProfile = profile,
            defaultThreads = (prefs[Keys.DEFAULT_THREADS] ?: profile.defaultThreads).coerceIn(1, 16),
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: profile.maxConcurrent).coerceIn(1, 6),
            parallelSocketsEnabled = prefs[Keys.PARALLEL_SOCKETS] ?: true,
            dynamicStealingEnabled = prefs[Keys.DYNAMIC_STEALING] ?: true,
            stabilityLockEnabled = prefs[Keys.STABILITY_LOCK] ?: true,
            adShieldEnabled = prefs[Keys.AD_SHIELD] ?: true,
            popupBlockEnabled = prefs[Keys.POPUP_BLOCK] ?: true,
            redirectBlockEnabled = prefs[Keys.REDIRECT_BLOCK] ?: true,
            antiOverlayEnabled = prefs[Keys.ANTI_OVERLAY] ?: true,
            redirectGuardMode = redirectMode,
            trustedHosts = prefs[Keys.TRUSTED_HOSTS] ?: emptySet(),
            pausedShieldHosts = prefs[Keys.PAUSED_SHIELD_HOSTS] ?: emptySet(),
            autoSniffEnabled = prefs[Keys.AUTO_SNIFF] ?: true,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            desktopModeDefault = prefs[Keys.DESKTOP_MODE] ?: false,
            speedLimitKbPerSec = (prefs[Keys.SPEED_LIMIT_KB] ?: 0).coerceAtLeast(0),
            searchEngine = searchEngine,
            autoExportToDownloads = prefs[Keys.AUTO_EXPORT] ?: true,
            storageMode = storageMode,
            customTreeUri = prefs[Keys.CUSTOM_TREE_URI].orEmpty(),
            githubRepo = prefs[Keys.GITHUB_REPO]?.takeIf { it.isNotBlank() } ?: "mayankg900/Browser-movie-",
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true
        )
    }

    suspend fun setAppTheme(themeId: com.example.ui.theme.AeroThemeId) {
        com.example.ui.theme.AeroThemePrefs.save(context, themeId)
        context.aeroDataStore.edit { it[Keys.APP_THEME] = themeId.name }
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

    suspend fun setParallelSocketsEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.PARALLEL_SOCKETS] = enabled }
    }

    suspend fun setDynamicStealingEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.DYNAMIC_STEALING] = enabled }
    }

    suspend fun setStabilityLockEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.STABILITY_LOCK] = enabled }
    }

    suspend fun setAdShieldEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.AD_SHIELD] = enabled }
    }

    suspend fun setPopupBlockEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.POPUP_BLOCK] = enabled }
    }

    suspend fun setRedirectBlockEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.REDIRECT_BLOCK] = enabled }
    }

    suspend fun setAntiOverlayEnabled(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.ANTI_OVERLAY] = enabled }
    }

    suspend fun setRedirectGuardMode(mode: RedirectGuardMode) {
        context.aeroDataStore.edit { it[Keys.REDIRECT_MODE] = mode.name }
    }

    suspend fun addTrustedHost(hostOrUrl: String) {
        val root = AdShield.extractRootDomain(hostOrUrl)
        if (root.isBlank()) return
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.TRUSTED_HOSTS] ?: emptySet()
            prefs[Keys.TRUSTED_HOSTS] = current + root
        }
    }

    suspend fun removeTrustedHost(host: String) {
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.TRUSTED_HOSTS] ?: emptySet()
            prefs[Keys.TRUSTED_HOSTS] = current - host
        }
    }

    suspend fun togglePausedShieldHost(hostOrUrl: String): Boolean {
        val root = AdShield.extractRootDomain(hostOrUrl)
        if (root.isBlank()) return false
        var nowPaused = false
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.PAUSED_SHIELD_HOSTS] ?: emptySet()
            if (root in current) {
                prefs[Keys.PAUSED_SHIELD_HOSTS] = current - root
                nowPaused = false
            } else {
                prefs[Keys.PAUSED_SHIELD_HOSTS] = current + root
                nowPaused = true
            }
        }
        return nowPaused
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

    suspend fun setStorageMode(mode: com.example.data.model.StorageMode) {
        context.aeroDataStore.edit { it[Keys.STORAGE_MODE] = mode.name }
    }

    suspend fun setCustomTreeUri(uri: String) {
        context.aeroDataStore.edit { it[Keys.CUSTOM_TREE_URI] = uri.trim() }
    }

    suspend fun setGithubRepo(repo: String) {
        context.aeroDataStore.edit { it[Keys.GITHUB_REPO] = repo.trim() }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }
}
