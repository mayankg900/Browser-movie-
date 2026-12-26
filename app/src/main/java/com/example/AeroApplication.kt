package com.example

import android.app.Application
import com.example.data.local.AeroDatabase
import com.example.data.local.SettingsStore
import com.example.data.repository.AeroRepository
import com.example.engine.AdShield
import com.example.engine.FilterListEngine
import com.example.engine.MultiThreadDownloadEngine
import com.example.engine.NetworkDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AeroApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AeroDatabase by lazy { AeroDatabase.getInstance(this) }
    val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    val repository: AeroRepository by lazy {
        AeroRepository(
            downloadDao = database.downloadDao(),
            bookmarkDao = database.bookmarkDao(),
            historyDao = database.historyDao(),
            settingsStore = settingsStore
        )
    }
    val networkDiagnostics: NetworkDiagnostics by lazy { NetworkDiagnostics(this) }
    val filterListEngine: FilterListEngine by lazy {
        FilterListEngine(this).also { AdShield.dynamicFilterEngine = it }
    }
    val downloadEngine: MultiThreadDownloadEngine by lazy {
        MultiThreadDownloadEngine(
            context = this,
            repository = repository,
            networkDiagnostics = networkDiagnostics
        )
    }

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            repository.seedDefaultBookmarksIfEmpty()
            filterListEngine.loadCachedLists()
        }
    }
}
