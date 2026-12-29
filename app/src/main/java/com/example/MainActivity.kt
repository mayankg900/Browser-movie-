package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cinema.CinemaPlayerActivity
import com.example.data.local.DownloadWithSegments
import com.example.data.model.DownloadStatus
import com.example.engine.FormatUtils
import com.example.ui.components.DownloadDetailSheet
import com.example.ui.components.NewDownloadSheet
import com.example.ui.components.ObsidianAuroraBackground
import com.example.ui.components.RedirectPermissionSheet
import com.example.ui.components.ShieldInspectorSheet
import com.example.ui.components.SniffedMediaSheet
import com.example.ui.screens.BoostScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.AeroTheme
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.AppDestination
import com.example.ui.viewmodel.MainViewModel
import java.io.File

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application as AeroApplication)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            MyApplicationTheme(themeId = settings.appTheme) {
                AeroAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val incomingUrl = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.let { text ->
                Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)?.value
            }
            else -> null
        } ?: return

        if (!FormatUtils.isSafeHttpUrl(incomingUrl)) return
        if (FormatUtils.isDirectDownloadUrl(incomingUrl)) {
            viewModel.openNewDownloadDialog(
                com.example.data.model.PendingDownloadRequest(
                    url = incomingUrl,
                    suggestedFileName = FormatUtils.extractFileName(incomingUrl),
                    mimeType = intent.type?.takeIf { it != "text/plain" }.orEmpty()
                )
            )
        } else {
            viewModel.openUrlInBrowser(incomingUrl, inNewTab = true)
        }
    }
}

@Composable
private fun AeroAppRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val currentDestination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val networkStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val aggregateSpeedBps by viewModel.aggregateSpeedBps.collectAsStateWithLifecycle()
    val peakAggregateSpeedBps by viewModel.peakAggregateSpeedBps.collectAsStateWithLifecycle()
    val speedStabilityPercent by viewModel.speedStabilityPercent.collectAsStateWithLifecycle()
    val autoRecoveriesCount by viewModel.autoRecoveriesCount.collectAsStateWithLifecycle()
    val speedHistory by viewModel.speedHistory.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val showNewDownloadSheet by viewModel.showNewDownloadSheet.collectAsStateWithLifecycle()
    val pendingDownloadRequest by viewModel.pendingDownloadRequest.collectAsStateWithLifecycle()
    val selectedDownloadId by viewModel.selectedDownloadId.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val sniffedMediaMap by viewModel.sniffedMediaMap.collectAsStateWithLifecycle()
    val showSniffedSheet by viewModel.showSniffedSheet.collectAsStateWithLifecycle()
    val shieldEventsMap by viewModel.shieldEventsMap.collectAsStateWithLifecycle()
    val showShieldSheet by viewModel.showShieldSheet.collectAsStateWithLifecycle()
    val pendingRedirectPrompt by viewModel.pendingRedirectPrompt.collectAsStateWithLifecycle()
    val allowedOnceRedirect by viewModel.allowedOnceRedirect.collectAsStateWithLifecycle()
    val filterStats by viewModel.filterStats.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val pendingTabNavigation by viewModel.pendingTabNavigation.collectAsStateWithLifecycle()
    val pingResults by viewModel.pingResults.collectAsStateWithLifecycle()
    val isPinging by viewModel.isPinging.collectAsStateWithLifecycle()
    val speedBenchmark by viewModel.speedBenchmark.collectAsStateWithLifecycle()
    val engineNotice by viewModel.engineNotice.collectAsStateWithLifecycle()
    val preWarmMessage by viewModel.preWarmMessage.collectAsStateWithLifecycle()
    val tempCacheBytes by viewModel.tempCacheSizeBytes.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var isBrowserFullscreen by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue downloads regardless */ }

    val customFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            viewModel.setCustomTreeUri(uri.toString())
        }
    }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun playDownloadInCinema(item: DownloadWithSegments) {
        val entity = item.download
        if (entity.isQuarantined || entity.securityVerdict == com.example.engine.SecurityVerdict.DANGEROUS) {
            viewModel.openDownloadedFile(entity) // Emits honest blocked notice
            return
        }
        val targetUri = when {
            entity.mediaStoreUri.isNotBlank() -> entity.mediaStoreUri
            entity.savePath.isNotBlank() -> Uri.fromFile(File(entity.savePath)).toString()
            else -> entity.url
        }
        viewModel.selectDownloadForDetail(null)
        CinemaPlayerActivity.launch(
            context = context,
            videoUri = targetUri,
            title = entity.fileName.substringBeforeLast('.'),
            sourceTag = "AeroDL",
            referer = entity.referer,
            origin = entity.origin,
            cookies = entity.cookies,
            userAgent = entity.userAgent,
            resumeFromSaved = true
        )
    }

    LaunchedEffect(engineNotice) {
        if (!engineNotice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(engineNotice!!)
            viewModel.clearNotice()
        }
    }

    LaunchedEffect(preWarmMessage) {
        if (!preWarmMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(preWarmMessage!!)
            viewModel.clearPreWarmMessage()
        }
    }

    LaunchedEffect(currentDestination) {
        if (currentDestination == AppDestination.BOOST) {
            viewModel.refreshTempCacheSize()
        }
    }

    val activeDownloadCount = remember(downloads) {
        downloads.count {
            it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                it.download.downloadStatus == DownloadStatus.PROBING ||
                it.download.downloadStatus == DownloadStatus.MERGING ||
                it.download.downloadStatus == DownloadStatus.SCANNING ||
                it.download.downloadStatus == DownloadStatus.EXPORTING ||
                it.download.downloadStatus == DownloadStatus.QUEUED
        }
    }

    val palette = AeroTheme.palette

    ObsidianAuroraBackground {
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = palette.glassFillStrong,
                        contentColor = palette.textPrimary,
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            },
            bottomBar = {
                if (!(currentDestination == AppDestination.BROWSER && isBrowserFullscreen)) {
                    GlassBottomNavBar(
                        current = currentDestination,
                        activeDownloadCount = activeDownloadCount,
                        onSelect = { viewModel.navigateTo(it) }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                when (currentDestination) {
                    AppDestination.HOME -> HomeScreen(
                        bookmarks = bookmarks,
                        downloads = downloads,
                        settings = settings,
                        networkStatus = networkStatus,
                        aggregateSpeedBps = aggregateSpeedBps,
                        onOpenSite = { url -> viewModel.openUrlInBrowser(url, inNewTab = false) },
                        onAddBookmark = viewModel::addCustomBookmark,
                        onDeleteBookmark = viewModel::deleteBookmark,
                        onOpenNewDownload = { viewModel.openNewDownloadDialog(null) },
                        onOpenDownloadsTab = { viewModel.navigateTo(AppDestination.DOWNLOADS) },
                        onOpenBoostTab = { viewModel.navigateTo(AppDestination.BOOST) },
                        onDownloadClick = { viewModel.selectDownloadForDetail(it) },
                        onPauseDownload = viewModel::pauseDownload,
                        onResumeDownload = {
                            ensureNotificationPermission()
                            viewModel.resumeDownload(it)
                        },
                        onOpenFile = { viewModel.openDownloadedFile(it.download) },
                        onPlayInCinema = { playDownloadInCinema(it) },
                        onShareFile = { viewModel.shareDownloadedFile(it.download) },
                        onDeleteDownload = viewModel::deleteDownload,
                        onOpenCinemaHub = { CinemaPlayerActivity.launch(context = context) },
                        onResumeCinemaItem = { video ->
                            CinemaPlayerActivity.launch(
                                context = context,
                                videoUri = video.uri,
                                title = video.title,
                                sourceTag = video.sourceTag,
                                referer = video.refererUrl,
                                origin = video.originUrl,
                                userAgent = video.userAgent,
                                resumeFromSaved = true
                            )
                        },
                        contentPadding = innerPadding
                    )

                    AppDestination.BROWSER -> BrowserScreen(
                        tabs = tabs,
                        activeTabId = activeTabId,
                        bookmarks = bookmarks,
                        settings = settings,
                        sniffedMediaMap = sniffedMediaMap,
                        pendingNavigation = pendingTabNavigation,
                        allowedOnceRedirect = allowedOnceRedirect,
                        onConsumePendingNavigation = viewModel::consumePendingTabNavigation,
                        onConsumeAllowedOnceRedirect = viewModel::consumeAllowedOnceRedirect,
                        onSelectTab = viewModel::selectTab,
                        onAddTab = { viewModel.addNewTab() },
                        onOpenInNewTab = { url -> viewModel.openUrlInBrowser(url, inNewTab = true) },
                        onCloseTab = viewModel::closeTab,
                        onOpenUrl = { url -> viewModel.openUrlInBrowser(url, inNewTab = false) },
                        onUpdateTabState = viewModel::updateTabState,
                        onRecordShieldEvent = viewModel::recordShieldEvent,
                        onRequestRedirectPermission = viewModel::requestRedirectPermission,
                        onOpenShieldSheet = { viewModel.setShowShieldSheet(true) },
                        onToggleSiteShieldPause = viewModel::toggleSiteShieldPause,
                        onToggleTabDesktopMode = viewModel::toggleTabDesktopMode,
                        onToggleBookmark = viewModel::toggleBookmark,
                        onRecordHistory = viewModel::recordHistory,
                        onSniffedMedia = viewModel::addSniffedMedia,
                        onOpenSniffedSheet = { viewModel.setShowSniffedSheet(true) },
                        onInterceptDownload = { req -> viewModel.openNewDownloadDialog(req) },
                        onNavigateHome = { viewModel.navigateTo(AppDestination.HOME) },
                        onFullscreenChanged = { isBrowserFullscreen = it },
                        contentPadding = innerPadding
                    )

                    AppDestination.DOWNLOADS -> DownloadsScreen(
                        downloads = downloads,
                        selectedFilter = selectedFilter,
                        aggregateSpeedBps = aggregateSpeedBps,
                        peakSpeedBps = peakAggregateSpeedBps,
                        stabilityPercent = speedStabilityPercent,
                        autoRecoveriesCount = autoRecoveriesCount,
                        speedHistory = speedHistory,
                        defaultThreads = settings.defaultThreads,
                        onSelectFilter = viewModel::selectFilter,
                        onOpenNewDownload = { viewModel.openNewDownloadDialog(null) },
                        onPauseAll = viewModel::pauseAllDownloads,
                        onClearCompleted = viewModel::clearCompletedDownloads,
                        onDownloadClick = { viewModel.selectDownloadForDetail(it) },
                        onPauseDownload = viewModel::pauseDownload,
                        onResumeDownload = {
                            ensureNotificationPermission()
                            viewModel.resumeDownload(it)
                        },
                        onOpenFile = { viewModel.openDownloadedFile(it.download) },
                        onPlayInCinema = { playDownloadInCinema(it) },
                        onShareFile = { viewModel.shareDownloadedFile(it.download) },
                        onDeleteDownload = viewModel::deleteDownload,
                        onQuarantineDownload = viewModel::quarantineDownload,
                        contentPadding = innerPadding
                    )

                    AppDestination.BOOST -> BoostScreen(
                        settings = settings,
                        networkStatus = networkStatus,
                        pingResults = pingResults,
                        isPinging = isPinging,
                        speedBenchmark = speedBenchmark,
                        historyCount = history.size,
                        onStartSpeedTest = viewModel::startSpeedBenchmark,
                        onCancelSpeedTest = viewModel::cancelSpeedBenchmark,
                        onRunLatencyTest = viewModel::runLatencyBenchmark,
                        onPreWarmPool = viewModel::preWarmConnections,
                        onSelectTheme = viewModel::setAppTheme,
                        onSelectProfile = viewModel::setBoostProfile,
                        onChangeThreads = viewModel::setDefaultThreads,
                        onChangeMaxConcurrent = viewModel::setMaxConcurrent,
                        onToggleParallelSockets = viewModel::setParallelSocketsEnabled,
                        onToggleDynamicStealing = viewModel::setDynamicStealingEnabled,
                        onToggleStabilityLock = viewModel::setStabilityLockEnabled,
                        onChangeSpeedLimitKb = viewModel::setSpeedLimitKbPerSec,
                        onToggleAdShield = viewModel::setAdShieldEnabled,
                        onTogglePopupBlock = viewModel::setPopupBlockEnabled,
                        onToggleRedirectBlock = viewModel::setRedirectBlockEnabled,
                        onToggleAntiOverlay = viewModel::setAntiOverlayEnabled,
                        onSelectRedirectMode = viewModel::setRedirectGuardMode,
                        onToggleAutoSniff = viewModel::setAutoSniffEnabled,
                        onToggleWifiOnly = viewModel::setWifiOnly,
                        onToggleDesktopDefault = viewModel::setDesktopModeDefault,
                        onToggleAutoExport = viewModel::setAutoExport,
                        onSelectSearchEngine = viewModel::setSearchEngine,
                        updateState = updateState,
                        onSaveGithubRepo = viewModel::setGithubRepo,
                        onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                        onCheckForUpdate = { repo -> viewModel.checkForAppUpdate(repo) },
                        onDownloadUpdateApk = { update -> viewModel.downloadUpdateApk(update) },
                        onClearCompleted = viewModel::clearCompletedDownloads,
                        onClearHistory = viewModel::clearBrowserHistory,
                        tempCacheBytes = tempCacheBytes,
                        onSelectStorageMode = viewModel::setStorageMode,
                        onPickCustomFolder = { customFolderLauncher.launch(null) },
                        onClearTempCache = viewModel::clearTempCache,
                        contentPadding = PaddingValues(
                            top = innerPadding.calculateTopPadding(),
                            bottom = innerPadding.calculateBottomPadding()
                        )
                    )
                }
            }
        }
    }

    if (showNewDownloadSheet) {
        NewDownloadSheet(
            initialRequest = pendingDownloadRequest,
            defaultThreads = settings.defaultThreads,
            defaultStorageMode = settings.storageMode,
            defaultCustomTreeUri = settings.customTreeUri,
            onPickCustomFolder = { customFolderLauncher.launch(null) },
            onDismiss = viewModel::dismissNewDownloadDialog,
            onStartDownload = { req, threads ->
                ensureNotificationPermission()
                viewModel.startDownload(req, threads)
            }
        )
    }

    val selectedDownload = remember(downloads, selectedDownloadId) {
        selectedDownloadId?.let { id -> downloads.firstOrNull { it.download.id == id } }
    }
    if (selectedDownload != null) {
        DownloadDetailSheet(
            item = selectedDownload,
            onDismiss = { viewModel.selectDownloadForDetail(null) },
            onPause = { viewModel.pauseDownload(selectedDownload.download.id) },
            onResume = {
                ensureNotificationPermission()
                viewModel.resumeDownload(selectedDownload.download.id)
            },
            onOpen = { viewModel.openDownloadedFile(selectedDownload.download) },
            onShare = { viewModel.shareDownloadedFile(selectedDownload.download) },
            onRescan = { viewModel.rescanDownload(selectedDownload.download.id, fullHash = false) },
            onFullSha256 = { viewModel.rescanDownload(selectedDownload.download.id, fullHash = true) },
            onQuarantine = { viewModel.quarantineDownload(selectedDownload.download.id) },
            onDelete = { viewModel.deleteDownload(selectedDownload.download.id) },
            onVerifyVirusTotal = { sha -> viewModel.verifyOnVirusTotal(sha) },
            onPlayInCinema = { playDownloadInCinema(selectedDownload) }
        )
    }

    if (showSniffedSheet) {
        SniffedMediaSheet(
            items = sniffedMediaMap[activeTabId].orEmpty(),
            onDismiss = { viewModel.setShowSniffedSheet(false) },
            onSelectMedia = { media -> viewModel.startSniffedDownload(media) },
            onStreamInCinema = { media ->
                viewModel.setShowSniffedSheet(false)
                CinemaPlayerActivity.launch(
                    context = context,
                    videoUri = media.url,
                    title = media.fileName.substringBeforeLast('.'),
                    sourceTag = media.extension.ifBlank { "Stream" },
                    referer = media.referer,
                    origin = media.origin,
                    cookies = media.cookies,
                    userAgent = media.userAgent,
                    resumeFromSaved = false
                )
            },
            onClearAll = { viewModel.clearSniffedMedia(activeTabId) }
        )
    }

    if (showShieldSheet) {
        val activeTab = tabs.firstOrNull { it.id == activeTabId }
        val activeTabBlocked = activeTab?.blockedCount ?: 0
        val activeHost = com.example.engine.AdShield.extractRootDomain(activeTab?.url.orEmpty())
        val isSiteShieldPaused = com.example.engine.AdShield.isHostPaused(
            activeTab?.url.orEmpty(),
            settings.pausedShieldHosts
        )
        ShieldInspectorSheet(
            settings = settings,
            activeHost = activeHost,
            isSiteShieldPaused = isSiteShieldPaused,
            filterStats = filterStats,
            totalBlockedCount = activeTabBlocked,
            events = shieldEventsMap[activeTabId].orEmpty(),
            onDismiss = { viewModel.setShowShieldSheet(false) },
            onToggleSiteShieldPause = {
                if (activeTab != null && activeTab.url.isNotBlank()) {
                    viewModel.toggleSiteShieldPause(activeTab.url)
                }
            },
            onToggleAdShield = viewModel::setAdShieldEnabled,
            onTogglePopupBlock = viewModel::setPopupBlockEnabled,
            onToggleRedirectBlock = viewModel::setRedirectBlockEnabled,
            onToggleAntiOverlay = viewModel::setAntiOverlayEnabled,
            onSelectRedirectMode = viewModel::setRedirectGuardMode,
            onUpdateFilters = viewModel::updateFilterLists,
            onRemoveTrustedHost = viewModel::removeTrustedHost,
            onAllowBlockedUrl = { url -> viewModel.allowBlockedUrlFromLog(activeTabId, url) },
            onClearEvents = { viewModel.clearShieldEvents(activeTabId) }
        )
    }

    val redirectPrompt = pendingRedirectPrompt
    if (redirectPrompt != null) {
        RedirectPermissionSheet(
            prompt = redirectPrompt,
            onKeepBlocked = viewModel::dismissRedirectPrompt,
            onAllowOnce = { viewModel.allowRedirectOnce(redirectPrompt) },
            onAlwaysAllowHost = { viewModel.trustHostAndAllow(redirectPrompt) }
        )
    }
}

@Composable
private fun GlassBottomNavBar(
    current: AppDestination,
    activeDownloadCount: Int,
    onSelect: (AppDestination) -> Unit
) {
    val palette = AeroTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(26.dp),
            color = palette.glassFillStrong,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(listOf(palette.glassBorderTop, palette.glassBorderBottom))
            ),
            shadowElevation = 16.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavItem(
                    label = "Home",
                    selected = current == AppDestination.HOME,
                    selectedIcon = Icons.Rounded.Home,
                    unselectedIcon = Icons.Outlined.Home,
                    badgeCount = 0,
                    tag = "nav_home",
                    onClick = { onSelect(AppDestination.HOME) },
                    modifier = Modifier.weight(1f)
                )
                NavItem(
                    label = "Browser",
                    selected = current == AppDestination.BROWSER,
                    selectedIcon = Icons.Rounded.Language,
                    unselectedIcon = Icons.Outlined.Language,
                    badgeCount = 0,
                    tag = "nav_browser",
                    onClick = { onSelect(AppDestination.BROWSER) },
                    modifier = Modifier.weight(1f)
                )
                NavItem(
                    label = "Downloads",
                    selected = current == AppDestination.DOWNLOADS,
                    selectedIcon = Icons.Rounded.Download,
                    unselectedIcon = Icons.Outlined.Download,
                    badgeCount = activeDownloadCount,
                    tag = "nav_downloads",
                    onClick = { onSelect(AppDestination.DOWNLOADS) },
                    modifier = Modifier.weight(1f)
                )
                NavItem(
                    label = "Boost",
                    selected = current == AppDestination.BOOST,
                    selectedIcon = Icons.Rounded.Bolt,
                    unselectedIcon = Icons.Outlined.Bolt,
                    badgeCount = 0,
                    tag = "nav_boost",
                    onClick = { onSelect(AppDestination.BOOST) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun NavItem(
    label: String,
    selected: Boolean,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    badgeCount: Int,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = AeroTheme.palette
    Column(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) palette.primary.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        BadgedBox(
            badge = {
                if (badgeCount > 0) {
                    Badge(
                        containerColor = palette.primary,
                        contentColor = palette.onAccent,
                        modifier = Modifier.clip(CircleShape)
                    ) {
                        Text(
                            text = if (badgeCount > 9) "9+" else "$badgeCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        ) {
            Icon(
                imageVector = if (selected) selectedIcon else unselectedIcon,
                contentDescription = label,
                tint = if (selected) palette.primary else palette.textMuted,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) palette.primary else palette.textMuted,
            maxLines = 1
        )
    }
}
