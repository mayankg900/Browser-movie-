package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AeroApplication
import com.example.data.local.BookmarkEntity
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadWithSegments
import com.example.data.local.HistoryEntity
import com.example.data.model.AppSettings
import com.example.data.model.BoostProfile
import com.example.data.model.BrowserTab
import com.example.data.model.DownloadFilter
import com.example.data.model.NetworkStatus
import com.example.data.model.PendingDownloadRequest
import com.example.data.model.PingResult
import com.example.data.model.PresetSites
import com.example.data.model.SearchEngine
import com.example.data.model.SniffedMedia
import com.example.data.repository.AeroRepository
import com.example.engine.AdShield
import com.example.engine.FileSecurityScanner
import com.example.engine.FilterEngineStats
import com.example.engine.FilterListEngine
import com.example.engine.FormatUtils
import com.example.engine.GitHubUpdateChecker
import com.example.engine.MultiThreadDownloadEngine
import com.example.engine.NetworkClientProvider
import com.example.engine.NetworkDiagnostics
import com.example.engine.PendingRedirectPrompt
import com.example.engine.RedirectGuardMode
import com.example.engine.ShieldEvent
import com.example.engine.ShieldEventType
import com.example.engine.SpeedBenchmarkEngine
import com.example.engine.SpeedBenchmarkState
import com.example.engine.UpdateCheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class AppDestination(val label: String) {
    HOME("Home"),
    BROWSER("Browser"),
    DOWNLOADS("Downloads"),
    BOOST("Boost")
}

class MainViewModel(
    private val repository: AeroRepository,
    private val downloadEngine: MultiThreadDownloadEngine,
    private val networkDiagnostics: NetworkDiagnostics,
    private val filterListEngine: FilterListEngine
) : ViewModel() {

    val filterStats: StateFlow<FilterEngineStats> = filterListEngine.stats

    val downloads: StateFlow<List<DownloadWithSegments>> = repository.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<HistoryEntity>> = repository.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val networkStatus: StateFlow<NetworkStatus> = networkDiagnostics.networkStatus
    val aggregateSpeedBps: StateFlow<Long> = downloadEngine.aggregateSpeedBps
    val peakAggregateSpeedBps: StateFlow<Long> = downloadEngine.peakAggregateSpeedBps
    val speedStabilityPercent: StateFlow<Int> = downloadEngine.speedStabilityPercent
    val autoRecoveriesCount: StateFlow<Int> = downloadEngine.autoRecoveriesCount
    val speedHistory: StateFlow<List<Long>> = downloadEngine.speedHistory
    val engineNotice: StateFlow<String?> = downloadEngine.lastNotice
    val tempCacheSizeBytes: StateFlow<Long> = downloadEngine.tempCacheSizeBytes

    private val _currentDestination = MutableStateFlow(AppDestination.HOME)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _selectedFilter = MutableStateFlow(DownloadFilter.ALL)
    val selectedFilter: StateFlow<DownloadFilter> = _selectedFilter.asStateFlow()

    private val _pendingDownloadRequest = MutableStateFlow<PendingDownloadRequest?>(null)
    val pendingDownloadRequest: StateFlow<PendingDownloadRequest?> = _pendingDownloadRequest.asStateFlow()

    private val _showNewDownloadSheet = MutableStateFlow(false)
    val showNewDownloadSheet: StateFlow<Boolean> = _showNewDownloadSheet.asStateFlow()

    private val _selectedDownloadId = MutableStateFlow<Long?>(null)
    val selectedDownloadId: StateFlow<Long?> = _selectedDownloadId.asStateFlow()

    // Multi-tab browser state
    private val initialTabId = UUID.randomUUID().toString()
    private val _tabs = MutableStateFlow(
        listOf(
            BrowserTab(
                id = initialTabId,
                title = "HDHub4u",
                url = PresetSites.HDHUB4U_PRIMARY_URL
            )
        )
    )
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(initialTabId)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    // Sniffed media per tab (keyed by tabId)
    private val _sniffedMediaMap = MutableStateFlow<Map<String, List<SniffedMedia>>>(emptyMap())
    val sniffedMediaMap: StateFlow<Map<String, List<SniffedMedia>>> = _sniffedMediaMap.asStateFlow()

    private val _showSniffedSheet = MutableStateFlow(false)
    val showSniffedSheet: StateFlow<Boolean> = _showSniffedSheet.asStateFlow()

    // AdBlock & Redirect Shield per-tab events
    private val _shieldEventsMap = MutableStateFlow<Map<String, List<ShieldEvent>>>(emptyMap())
    val shieldEventsMap: StateFlow<Map<String, List<ShieldEvent>>> = _shieldEventsMap.asStateFlow()

    private val _showShieldSheet = MutableStateFlow(false)
    val showShieldSheet: StateFlow<Boolean> = _showShieldSheet.asStateFlow()

    private val _pendingRedirectPrompt = MutableStateFlow<PendingRedirectPrompt?>(null)
    val pendingRedirectPrompt: StateFlow<PendingRedirectPrompt?> = _pendingRedirectPrompt.asStateFlow()

    // One-time allowed redirect bypass (tabId to url)
    private val _allowedOnceRedirect = MutableStateFlow<Pair<String, String>?>(null)
    val allowedOnceRedirect: StateFlow<Pair<String, String>?> = _allowedOnceRedirect.asStateFlow()

    // Pending URL load trigger for WebView (tabId to url)
    private val _pendingTabNavigation = MutableStateFlow<Pair<String, String>?>(null)
    val pendingTabNavigation: StateFlow<Pair<String, String>?> = _pendingTabNavigation.asStateFlow()

    // Ping benchmark state
    private val _pingResults = MutableStateFlow<List<PingResult>>(emptyList())
    val pingResults: StateFlow<List<PingResult>> = _pingResults.asStateFlow()

    private val _isPinging = MutableStateFlow(false)
    val isPinging: StateFlow<Boolean> = _isPinging.asStateFlow()

    private val _speedBenchmark = MutableStateFlow(SpeedBenchmarkState())
    val speedBenchmark: StateFlow<SpeedBenchmarkState> = _speedBenchmark.asStateFlow()
    private var speedBenchmarkJob: Job? = null

    private val _preWarmMessage = MutableStateFlow<String?>(null)
    val preWarmMessage: StateFlow<String?> = _preWarmMessage.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateState: StateFlow<UpdateCheckResult> = _updateState.asStateFlow()

    private var autoCheckedThisSession = false

    init {
        viewModelScope.launch {
            repository.settings.collect { cfg ->
                if (!autoCheckedThisSession && cfg.autoCheckUpdates && cfg.githubRepo.isNotBlank()) {
                    autoCheckedThisSession = true
                    checkForAppUpdate(cfg.githubRepo, silent = true)
                }
            }
        }
    }

    fun navigateTo(destination: AppDestination) {
        _currentDestination.value = destination
    }

    fun openUrlInBrowser(url: String, inNewTab: Boolean = false) {
        val normalized = FormatUtils.normalizeInputToUrl(url, settings.value.searchEngine.queryUrlPrefix)
        if (!FormatUtils.isSafeHttpUrl(normalized)) return

        if (inNewTab || _tabs.value.isEmpty()) {
            val newTab = BrowserTab(
                id = UUID.randomUUID().toString(),
                title = FormatUtils.formatHost(normalized),
                url = normalized,
                desktopMode = settings.value.desktopModeDefault
            )
            _tabs.update { it + newTab }
            _activeTabId.value = newTab.id
            _pendingTabNavigation.value = newTab.id to normalized
        } else {
            val targetId = _activeTabId.value
            _tabs.update { list ->
                list.map { if (it.id == targetId) it.copy(url = normalized, title = FormatUtils.formatHost(normalized)) else it }
            }
            _pendingTabNavigation.value = targetId to normalized
        }
        _currentDestination.value = AppDestination.BROWSER
    }

    fun consumePendingTabNavigation() {
        _pendingTabNavigation.value = null
    }

    fun addNewTab(url: String = PresetSites.HDHUB4U_PRIMARY_URL) {
        val newTab = BrowserTab(
            id = UUID.randomUUID().toString(),
            title = FormatUtils.formatHost(url),
            url = url,
            desktopMode = settings.value.desktopModeDefault
        )
        _tabs.update { it + newTab }
        _activeTabId.value = newTab.id
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            _activeTabId.value = tabId
        }
    }

    fun closeTab(tabId: String) {
        val current = _tabs.value
        if (current.size <= 1) {
            openUrlInBrowser(PresetSites.HDHUB4U_PRIMARY_URL, inNewTab = false)
            return
        }
        val remaining = current.filterNot { it.id == tabId }
        _tabs.value = remaining
        _sniffedMediaMap.update { it - tabId }
        if (_activeTabId.value == tabId) {
            _activeTabId.value = remaining.last().id
        }
    }

    fun updateTabState(
        tabId: String,
        url: String? = null,
        title: String? = null,
        isLoading: Boolean? = null,
        progress: Int? = null,
        canGoBack: Boolean? = null,
        canGoForward: Boolean? = null
    ) {
        _tabs.update { list ->
            list.map { tab ->
                if (tab.id != tabId) tab
                else tab.copy(
                    url = url ?: tab.url,
                    title = title?.takeIf { it.isNotBlank() } ?: tab.title,
                    isLoading = isLoading ?: tab.isLoading,
                    progress = progress ?: tab.progress,
                    canGoBack = canGoBack ?: tab.canGoBack,
                    canGoForward = canGoForward ?: tab.canGoForward,
                    isSecure = (url ?: tab.url).startsWith("https://", ignoreCase = true)
                )
            }
        }
    }

    fun incrementBlockedCount(tabId: String) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(blockedCount = it.blockedCount + 1) else it }
        }
    }

    fun toggleTabDesktopMode(tabId: String) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(desktopMode = !it.desktopMode) else it }
        }
    }

    fun addSniffedMedia(tabId: String, media: SniffedMedia) {
        if (!settings.value.autoSniffEnabled) return
        _sniffedMediaMap.update { map ->
            val current = map[tabId].orEmpty()
            if (current.any { it.url == media.url }) map
            else map + (tabId to (listOf(media) + current).take(30))
        }
    }

    fun clearSniffedMedia(tabId: String) {
        _sniffedMediaMap.update { it + (tabId to emptyList()) }
    }

    fun setShowSniffedSheet(show: Boolean) {
        _showSniffedSheet.value = show
    }

    fun recordShieldEvent(tabId: String, url: String, reason: String, type: ShieldEventType) {
        val host = AdShield.extractHost(url).ifBlank { url.take(40) }
        val event = ShieldEvent(
            id = UUID.randomUUID().toString(),
            url = url,
            host = host,
            reason = reason,
            type = type
        )
        _shieldEventsMap.update { map ->
            val current = map[tabId].orEmpty()
            val updated = (listOf(event) + current).take(50)
            map + (tabId to updated)
        }
        incrementBlockedCount(tabId)
    }

    fun clearShieldEvents(tabId: String) {
        _shieldEventsMap.update { it + (tabId to emptyList()) }
    }

    fun setShowShieldSheet(show: Boolean) {
        _showShieldSheet.value = show
    }

    fun requestRedirectPermission(prompt: PendingRedirectPrompt) {
        _pendingRedirectPrompt.value = prompt
    }

    fun dismissRedirectPrompt() {
        _pendingRedirectPrompt.value = null
    }

    fun allowRedirectOnce(prompt: PendingRedirectPrompt) {
        _pendingRedirectPrompt.value = null
        _allowedOnceRedirect.value = prompt.tabId to prompt.targetUrl
        _pendingTabNavigation.value = prompt.tabId to prompt.targetUrl
    }

    fun trustHostAndAllow(prompt: PendingRedirectPrompt) {
        _pendingRedirectPrompt.value = null
        viewModelScope.launch {
            repository.addTrustedHost(prompt.targetUrl)
        }
        _allowedOnceRedirect.value = prompt.tabId to prompt.targetUrl
        _pendingTabNavigation.value = prompt.tabId to prompt.targetUrl
    }

    fun allowBlockedUrlFromLog(tabId: String, url: String) {
        _showShieldSheet.value = false
        _allowedOnceRedirect.value = tabId to url
        _pendingTabNavigation.value = tabId to url
    }

    fun consumeAllowedOnceRedirect() {
        _allowedOnceRedirect.value = null
    }

    fun recordHistory(title: String, url: String) {
        viewModelScope.launch {
            repository.recordHistory(title, url)
        }
    }

    fun toggleBookmark(title: String, url: String) {
        viewModelScope.launch {
            val existing = bookmarks.value.firstOrNull { it.url == url }
            if (existing != null && !existing.isPinned) {
                repository.removeBookmark(existing.id)
            } else if (existing == null) {
                repository.addBookmark(title, url)
            }
        }
    }

    fun addCustomBookmark(title: String, rawUrl: String) {
        val url = FormatUtils.normalizeInputToUrl(rawUrl, settings.value.searchEngine.queryUrlPrefix)
        if (!FormatUtils.isSafeHttpUrl(url)) return
        viewModelScope.launch {
            repository.addBookmark(title.trim(), url, subtitle = FormatUtils.formatHost(url))
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            repository.removeBookmark(id)
        }
    }

    fun openNewDownloadDialog(request: PendingDownloadRequest? = null) {
        _pendingDownloadRequest.value = request
        _showNewDownloadSheet.value = true
    }

    fun dismissNewDownloadDialog() {
        _showNewDownloadSheet.value = false
        _pendingDownloadRequest.value = null
    }

    fun startDownload(request: PendingDownloadRequest, threads: Int) {
        _showNewDownloadSheet.value = false
        _pendingDownloadRequest.value = null
        viewModelScope.launch {
            val id = downloadEngine.enqueue(request, threads)
            if (id > 0L) {
                _currentDestination.value = AppDestination.DOWNLOADS
            }
        }
    }

    fun startSniffedDownload(media: SniffedMedia) {
        _showSniffedSheet.value = false
        openNewDownloadDialog(
            PendingDownloadRequest(
                url = media.url,
                suggestedFileName = media.fileName,
                mimeType = media.mimeType,
                contentLength = media.contentLength,
                referer = media.referer,
                origin = media.origin,
                cookies = media.cookies,
                userAgent = media.userAgent
            )
        )
    }

    fun selectFilter(filter: DownloadFilter) {
        _selectedFilter.value = filter
    }

    fun selectDownloadForDetail(id: Long?) {
        _selectedDownloadId.value = id
    }

    fun pauseDownload(id: Long) = downloadEngine.pause(id)
    fun resumeDownload(id: Long) = downloadEngine.resume(id)
    fun pauseAllDownloads() = downloadEngine.pauseAll()
    fun deleteDownload(id: Long) = downloadEngine.delete(id, deleteLocalFile = true)
    fun rescanDownload(id: Long, fullHash: Boolean = false) = downloadEngine.rescanFile(id, fullHash)
    fun quarantineDownload(id: Long) = downloadEngine.quarantineDownload(id)
    fun refreshTempCacheSize() = downloadEngine.refreshTempCacheSize()
    fun clearTempCache() = downloadEngine.clearTempCache()
    fun verifyOnVirusTotal(sha256: String) {
        _selectedDownloadId.value = null
        openUrlInBrowser(FileSecurityScanner.virusTotalLookupUrl(sha256), inNewTab = true)
    }
    fun openDownloadedFile(entity: DownloadEntity) = downloadEngine.openFile(entity)
    fun shareDownloadedFile(entity: DownloadEntity) = downloadEngine.shareFile(entity)
    fun clearNotice() = downloadEngine.clearNotice()

    fun clearCompletedDownloads() {
        viewModelScope.launch { repository.clearCompletedDownloads() }
    }

    fun clearBrowserHistory() {
        viewModelScope.launch { repository.clearHistory() }
    }

    fun runLatencyBenchmark() {
        if (_isPinging.value) return
        _isPinging.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                networkDiagnostics.refresh()
                val targets = listOf(
                    "HDHub4u" to PresetSites.HDHUB4U_PRIMARY_URL,
                    "HDHub4u CL" to PresetSites.HDHUB4U_MIRROR_URL,
                    "Cloudflare Edge" to "https://1.1.1.1/cdn-cgi/trace"
                )
                val results = targets.map { (label, url) ->
                    async { networkDiagnostics.pingUrl(label, url) }
                }.awaitAll()
                _pingResults.value = results
            } finally {
                _isPinging.value = false
            }
        }
    }

    fun preWarmConnections() {
        viewModelScope.launch(Dispatchers.IO) {
            _preWarmMessage.value = "Warming DNS cache & HTTP sockets..."
            listOf(
                PresetSites.HDHUB4U_PRIMARY_URL,
                PresetSites.HDHUB4U_MIRROR_URL,
                "https://speed.cloudflare.com/__down?bytes=0"
            ).forEach { NetworkClientProvider.preWarmHost(it) }
            val pooled = NetworkClientProvider.totalConnections()
            val dnsCount = NetworkClientProvider.cachedDnsCount()
            _preWarmMessage.value = "Ready: $pooled sockets warm • $dnsCount DNS hosts cached"
        }
    }

    fun startSpeedBenchmark() {
        if (_speedBenchmark.value.isRunning) return
        speedBenchmarkJob = viewModelScope.launch {
            try {
                SpeedBenchmarkEngine.runFullBenchmark(
                    useParallelSockets = settings.value.parallelSocketsEnabled
                ) { updated ->
                    _speedBenchmark.value = updated
                }
            } catch (_: CancellationException) {
                _speedBenchmark.value = SpeedBenchmarkState()
            }
        }
    }

    fun cancelSpeedBenchmark() {
        speedBenchmarkJob?.cancel()
        speedBenchmarkJob = null
        _speedBenchmark.value = SpeedBenchmarkState()
    }

    fun clearPreWarmMessage() {
        _preWarmMessage.value = null
    }

    fun updateFilterLists() {
        viewModelScope.launch {
            _preWarmMessage.value = "Updating EasyList, EasyPrivacy & uBlock Badware..."
            val ok = filterListEngine.updateAllLists()
            val stats = filterListEngine.stats.value
            _preWarmMessage.value = if (ok) {
                "Updated ${stats.totalRules} active filter rules"
            } else {
                stats.lastError.ifBlank { "Filter update failed" }
            }
        }
    }

    fun setAppTheme(themeId: com.example.ui.theme.AeroThemeId) {
        viewModelScope.launch { repository.setAppTheme(themeId) }
    }

    fun setBoostProfile(profile: BoostProfile) {
        viewModelScope.launch { repository.setBoostProfile(profile) }
    }

    fun setDefaultThreads(threads: Int) {
        viewModelScope.launch { repository.setDefaultThreads(threads) }
    }

    fun setMaxConcurrent(maxConcurrent: Int) {
        viewModelScope.launch { repository.setMaxConcurrent(maxConcurrent) }
    }

    fun setParallelSocketsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setParallelSocketsEnabled(enabled) }
    }

    fun setDynamicStealingEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setDynamicStealingEnabled(enabled) }
    }

    fun setStabilityLockEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setStabilityLockEnabled(enabled) }
    }

    fun setAdShieldEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAdShieldEnabled(enabled) }
    }

    fun setPopupBlockEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setPopupBlockEnabled(enabled) }
    }

    fun setRedirectBlockEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setRedirectBlockEnabled(enabled) }
    }

    fun setAntiOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAntiOverlayEnabled(enabled) }
    }

    fun toggleSiteShieldPause(urlOrHost: String) {
        val host = AdShield.extractRootDomain(urlOrHost)
        if (host.isBlank()) return
        viewModelScope.launch {
            val pausedNow = repository.togglePausedShieldHost(host)
            _preWarmMessage.value = if (pausedNow) {
                "Shield paused on $host"
            } else {
                "Shield resumed on $host"
            }
        }
    }

    fun setStorageMode(mode: com.example.data.model.StorageMode) {
        viewModelScope.launch { repository.setStorageMode(mode) }
    }

    fun setCustomTreeUri(uri: String) {
        viewModelScope.launch {
            repository.setCustomTreeUri(uri)
            if (uri.isNotBlank()) {
                repository.setStorageMode(com.example.data.model.StorageMode.CUSTOM_SAF)
                _preWarmMessage.value = "Custom download folder selected"
            }
        }
    }

    fun setGithubRepo(repo: String) {
        viewModelScope.launch { repository.setGithubRepo(repo) }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoCheckUpdates(enabled) }
    }

    fun checkForAppUpdate(repoOverride: String? = null, silent: Boolean = false) {
        val repo = (repoOverride ?: settings.value.githubRepo).trim()
        viewModelScope.launch {
            if (!silent) _updateState.value = UpdateCheckResult.Checking
            val result = GitHubUpdateChecker.checkLatestRelease(repo)
            _updateState.value = result
            if (result is UpdateCheckResult.UpdateAvailable) {
                _preWarmMessage.value = "Update ${result.latestVersion} available on GitHub!"
            } else if (!silent && result is UpdateCheckResult.UpToDate) {
                _preWarmMessage.value = "AeroDL ${result.currentVersion} is up to date"
            }
        }
    }

    fun downloadUpdateApk(update: UpdateCheckResult.UpdateAvailable) {
        val apkUrl = update.apkDownloadUrl ?: run {
            openUrlInBrowser(update.htmlUrl, inNewTab = true)
            return
        }
        startDownload(
            PendingDownloadRequest(
                url = apkUrl,
                suggestedFileName = update.apkFileName ?: "AeroDL-${update.latestVersion}.apk",
                mimeType = "application/vnd.android.package-archive",
                contentLength = update.apkSizeBytes
            ),
            threads = settings.value.defaultThreads
        )
    }

    fun setRedirectGuardMode(mode: RedirectGuardMode) {
        viewModelScope.launch { repository.setRedirectGuardMode(mode) }
    }

    fun removeTrustedHost(host: String) {
        viewModelScope.launch { repository.removeTrustedHost(host) }
    }

    fun setAutoSniffEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoSniffEnabled(enabled) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { repository.setWifiOnly(enabled) }
    }

    fun setDesktopModeDefault(enabled: Boolean) {
        viewModelScope.launch { repository.setDesktopModeDefault(enabled) }
    }

    fun setSpeedLimitKbPerSec(limitKb: Int) {
        viewModelScope.launch { repository.setSpeedLimitKbPerSec(limitKb) }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { repository.setSearchEngine(engine) }
    }

    fun setAutoExport(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoExport(enabled) }
    }

    class Factory(private val app: AeroApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                repository = app.repository,
                downloadEngine = app.downloadEngine,
                networkDiagnostics = app.networkDiagnostics,
                filterListEngine = app.filterListEngine
            ) as T
        }
    }
}
