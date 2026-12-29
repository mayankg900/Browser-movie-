package com.example.data.model

import com.example.engine.RedirectGuardMode
import com.example.ui.theme.AeroThemeId

enum class DownloadStatus {
    QUEUED,
    PROBING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class SegmentStatus {
    PENDING,
    ACTIVE,
    DONE,
    ERROR
}

enum class BoostProfile(
    val label: String,
    val description: String,
    val defaultThreads: Int,
    val maxConcurrent: Int,
    val bufferSizeKb: Int
) {
    BALANCED("Balanced", "Low battery & smooth multitasking", 4, 2, 128),
    TURBO("Turbo", "Parallel multi-stream acceleration", 8, 3, 256),
    HYPER("Hyper", "Maximum 16-thread pipeline", 16, 4, 512)
}

enum class SearchEngine(val label: String, val queryUrlPrefix: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("Google", "https://www.google.com/search?q=")
}

enum class DownloadFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    VIDEOS("Videos"),
    COMPLETED("Completed")
}

data class SniffedMedia(
    val url: String,
    val fileName: String,
    val mimeType: String,
    val extension: String,
    val contentLength: Long = -1L,
    val pageUrl: String = "",
    val referer: String = "",
    val origin: String = "",
    val cookies: String = "",
    val userAgent: String = "",
    val discoveredAt: Long = System.currentTimeMillis()
)

data class BrowserTab(
    val id: String,
    val title: String,
    val url: String,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecure: Boolean = true,
    val desktopMode: Boolean = false,
    val blockedCount: Int = 0
)

data class PingResult(
    val label: String,
    val url: String,
    val latencyMs: Long?,
    val reachable: Boolean,
    val statusCode: Int? = null,
    val checkedAt: Long = System.currentTimeMillis()
)

data class NetworkStatus(
    val isConnected: Boolean = false,
    val transportLabel: String = "Offline",
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val isUnmetered: Boolean = false,
    val isVpn: Boolean = false,
    val liveRxBps: Long = 0L,
    val liveTxBps: Long = 0L
)

data class AppSettings(
    val appTheme: AeroThemeId = AeroThemeId.OBSIDIAN_CYAN,
    val boostProfile: BoostProfile = BoostProfile.TURBO,
    val defaultThreads: Int = 8,
    val maxConcurrentDownloads: Int = 3,
    val parallelSocketsEnabled: Boolean = true,
    val dynamicStealingEnabled: Boolean = true,
    val stabilityLockEnabled: Boolean = true,
    val adShieldEnabled: Boolean = true,
    val popupBlockEnabled: Boolean = true,
    val redirectBlockEnabled: Boolean = true,
    val antiOverlayEnabled: Boolean = true,
    val redirectGuardMode: RedirectGuardMode = RedirectGuardMode.SMART,
    val trustedHosts: Set<String> = emptySet(),
    val autoSniffEnabled: Boolean = true,
    val wifiOnly: Boolean = false,
    val desktopModeDefault: Boolean = false,
    val speedLimitKbPerSec: Int = 0,
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val autoExportToDownloads: Boolean = true,
    val githubRepo: String = "mayankg900/Browser-movie-",
    val autoCheckUpdates: Boolean = true
)

data class PendingDownloadRequest(
    val url: String,
    val suggestedFileName: String = "",
    val mimeType: String = "",
    val contentLength: Long = -1L,
    val referer: String = "",
    val origin: String = "",
    val cookies: String = "",
    val userAgent: String = ""
)

object PresetSites {
    const val HDHUB4U_PRIMARY_URL = "https://hdhub4u.eat/"
    const val HDHUB4U_MIRROR_URL = "https://new19.hdhub4u.cl/?utm=mn1"
}
