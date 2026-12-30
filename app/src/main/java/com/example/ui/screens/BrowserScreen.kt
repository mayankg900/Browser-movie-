package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.data.local.BookmarkEntity
import com.example.data.model.AppSettings
import com.example.data.model.BrowserTab
import com.example.data.model.PendingDownloadRequest
import com.example.data.model.SniffedMedia
import com.example.engine.AdShield
import com.example.engine.FormatUtils
import com.example.engine.MediaSniffer
import com.example.engine.NetworkClientProvider
import com.example.engine.PendingRedirectPrompt
import com.example.engine.RedirectDecision
import com.example.engine.ShieldEventType
import com.example.ui.components.GlassCard
import com.example.ui.theme.AeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private data class QueuedShieldEvent(
    val url: String,
    val reason: String,
    val type: ShieldEventType
)

private class TabShieldTracker(initialUrl: String = "") {
    val lastUserLinkTapMs = AtomicLong(0L)
    val lastOverlayBlockedMs = AtomicLong(0L)
    @Volatile
    var lastUserLinkHref: String = ""
    @Volatile
    var currentPageUrl: String = initialUrl

    private val pendingEvents = ConcurrentLinkedQueue<QueuedShieldEvent>()
    private val flushScheduled = AtomicBoolean(false)

    fun enqueueShieldEvent(
        view: WebView?,
        url: String,
        reason: String,
        type: ShieldEventType,
        onFlush: (List<QueuedShieldEvent>) -> Unit
    ) {
        if (pendingEvents.size < 40) {
            pendingEvents.offer(QueuedShieldEvent(url, reason, type))
        }
        if (view != null && flushScheduled.compareAndSet(false, true)) {
            view.postDelayed({
                flushScheduled.set(false)
                val batch = ArrayList<QueuedShieldEvent>()
                while (true) {
                    val ev = pendingEvents.poll() ?: break
                    batch.add(ev)
                }
                if (batch.isNotEmpty()) {
                    onFlush(batch)
                }
            }, 450L)
        }
    }
}

private data class PendingSslWarning(
    val host: String,
    val primaryErrorLabel: String,
    val handler: SslErrorHandler
)

private data class PendingJsDialog(
    val message: String,
    val isConfirm: Boolean,
    val result: JsResult
)

@Composable
fun BrowserScreen(
    tabs: List<BrowserTab>,
    activeTabId: String,
    bookmarks: List<BookmarkEntity>,
    settings: AppSettings,
    sniffedMediaMap: Map<String, List<SniffedMedia>>,
    pendingNavigation: Pair<String, String>?,
    allowedOnceRedirect: Pair<String, String>?,
    onConsumePendingNavigation: () -> Unit,
    onConsumeAllowedOnceRedirect: () -> Unit,
    onSelectTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onUpdateTabState: (
        tabId: String,
        url: String?,
        title: String?,
        isLoading: Boolean?,
        progress: Int?,
        canGoBack: Boolean?,
        canGoForward: Boolean?
    ) -> Unit,
    onRecordShieldEvent: (tabId: String, url: String, reason: String, type: ShieldEventType) -> Unit,
    onRequestRedirectPermission: (PendingRedirectPrompt) -> Unit,
    onOpenShieldSheet: () -> Unit,
    onToggleSiteShieldPause: (String) -> Unit,
    onToggleTabDesktopMode: (String) -> Unit,
    onToggleBookmark: (title: String, url: String) -> Unit,
    onRecordHistory: (title: String, url: String) -> Unit,
    onSniffedMedia: (tabId: String, media: SniffedMedia) -> Unit,
    onOpenSniffedSheet: () -> Unit,
    onInterceptDownload: (PendingDownloadRequest) -> Unit,
    onNavigateHome: () -> Unit,
    onFullscreenChanged: (Boolean) -> Unit = {},
    contentPadding: PaddingValues
) {
    val palette = AeroTheme.palette
    val context = LocalContext.current
    val activity = context as? Activity
    val focusManager = LocalFocusManager.current
    val ioScope = rememberCoroutineScope()
    val warmedHosts = remember { ConcurrentHashMap<String, Long>() }
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    val shieldTrackers = remember { mutableStateMapOf<String, TabShieldTracker>() }
    val tabRecreateKeys = remember { mutableStateMapOf<String, Int>() }
    val latestSettings by rememberUpdatedState(settings)
    val latestAllowedOnce by rememberUpdatedState(allowedOnceRedirect)

    fun preWarmIfNeeded(url: String) {
        if (!FormatUtils.isSafeHttpUrl(url) || FormatUtils.isPresignedUrl(url) || FormatUtils.isDirectDownloadUrl(url)) {
            return
        }
        val host = AdShield.extractHost(url)
        if (host.isBlank()) return
        val now = System.currentTimeMillis()
        val last = warmedHosts[host] ?: 0L
        if (now - last < 60_000L) return
        warmedHosts[host] = now
        ioScope.launch(Dispatchers.IO) {
            NetworkClientProvider.preWarmHost(url)
        }
    }

    var addressInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var isEditingAddress by remember { mutableStateOf(false) }
    var omnibarExpanded by remember { mutableStateOf(true) }
    var showTabSwitcher by remember { mutableStateOf(false) }
    var pendingSslWarning by remember { mutableStateOf<PendingSslWarning?>(null) }
    var pendingJsDialog by remember { mutableStateOf<PendingJsDialog?>(null) }

    val isCurrentSitePaused = remember(activeTab.url, settings.pausedShieldHosts) {
        AdShield.isHostPaused(activeTab.url, settings.pausedShieldHosts)
    }

    // Immersive HTML5 fullscreen video state
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var savedOrientation by remember { mutableStateOf<Int?>(null) }

    fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback?) {
        customFullscreenView = view
        customViewCallback = callback
        onFullscreenChanged(true)
        activity?.let { act ->
            if (savedOrientation == null) savedOrientation = act.requestedOrientation
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowInsetsControllerCompat(act.window, act.window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun exitFullscreen(notifyCallback: Boolean = true) {
        val cb = customViewCallback
        customFullscreenView = null
        customViewCallback = null
        onFullscreenChanged(false)
        activity?.let { act ->
            act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            act.requestedOrientation = savedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            savedOrientation = null
            WindowInsetsControllerCompat(act.window, act.window.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
        if (notifyCallback) {
            runCatching { cb?.onCustomViewHidden() }
        }
    }

    val activeSniffed = sniffedMediaMap[activeTab.id].orEmpty()
    val isCurrentBookmarked = bookmarks.any { it.url == activeTab.url }

    LaunchedEffect(activeTab.id) {
        omnibarExpanded = true
    }

    LaunchedEffect(pendingNavigation) {
        if (pendingNavigation != null) {
            val (tabId, url) = pendingNavigation
            preWarmIfNeeded(url)
            shieldTrackers[tabId]?.currentPageUrl = url
            webViews[tabId]?.loadUrl(url)
            omnibarExpanded = true
            onConsumePendingNavigation()
        }
    }

    LaunchedEffect(activeTab.id, activeTab.desktopMode) {
        val wv = webViews[activeTab.id] ?: return@LaunchedEffect
        val targetUa = if (activeTab.desktopMode) {
            NetworkClientProvider.DEFAULT_DESKTOP_UA
        } else {
            NetworkClientProvider.DEFAULT_MOBILE_UA
        }
        if (wv.settings.userAgentString != targetUa) {
            wv.settings.userAgentString = targetUa
            wv.settings.useWideViewPort = activeTab.desktopMode
            wv.reload()
        }
    }

    // Re-sync live flags and auto-reload when per-site Pause Shield toggles
    var lastPausedStateForTab by remember(activeTab.id) { mutableStateOf(isCurrentSitePaused) }
    LaunchedEffect(
        activeTab.id,
        settings.adShieldEnabled,
        settings.popupBlockEnabled,
        settings.antiOverlayEnabled,
        isCurrentSitePaused
    ) {
        val effectiveAd = settings.adShieldEnabled && !isCurrentSitePaused
        val effectivePopup = settings.popupBlockEnabled && !isCurrentSitePaused
        val effectiveOverlay = settings.antiOverlayEnabled && !isCurrentSitePaused
        val js = AdShield.buildFlagSyncScript(
            adBlockEnabled = effectiveAd,
            popupBlockEnabled = effectivePopup,
            overlayKillEnabled = effectiveOverlay
        )
        val wv = webViews[activeTab.id]
        wv?.evaluateJavascript(js, null)
        if (lastPausedStateForTab != isCurrentSitePaused) {
            lastPausedStateForTab = isCurrentSitePaused
            wv?.reload()
        }
    }

    LaunchedEffect(tabs) {
        val liveIds = tabs.map { it.id }.toSet()
        val deadKeys = webViews.keys.filterNot { it in liveIds }
        deadKeys.forEach { id ->
            shieldTrackers.remove(id)
            tabRecreateKeys.remove(id)
            webViews.remove(id)?.apply {
                stopLoading()
                destroy()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (customFullscreenView != null) {
                exitFullscreen(notifyCallback = true)
            }
            pendingSslWarning?.handler?.cancel()
            pendingSslWarning = null
            pendingJsDialog?.result?.cancel()
            pendingJsDialog = null
            webViews.values.forEach { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.destroy()
                }
            }
            webViews.clear()
            shieldTrackers.clear()
        }
    }

    BackHandler(enabled = true) {
        when {
            customFullscreenView != null -> exitFullscreen(notifyCallback = true)
            showTabSwitcher -> showTabSwitcher = false
            else -> {
                val wv = webViews[activeTab.id]
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    onNavigateHome()
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = contentPadding.calculateTopPadding(),
                    bottom = if (customFullscreenView != null) 0.dp else contentPadding.calculateBottomPadding()
                )
        ) {
            // Auto-Collapsing Glass Top Omnibox + Quick Strip
            AnimatedVisibility(
                visible = (omnibarExpanded || isEditingAddress || activeTab.isLoading) && customFullscreenView == null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(18.dp),
                        containerColor = palette.glassFillStrong
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (activeTab.isSecure) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = if (activeTab.isSecure) "Secure HTTPS" else "HTTP",
                                tint = if (activeTab.isSecure) palette.success else palette.warning,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                BasicTextField(
                                    value = if (isEditingAddress) addressInput else FormatUtils.formatHost(activeTab.url),
                                    onValueChange = {
                                        if (!isEditingAddress) isEditingAddress = true
                                        addressInput = it
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                                    cursorBrush = SolidColor(palette.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(
                                        onGo = {
                                            val target = addressInput.trim()
                                            isEditingAddress = false
                                            focusManager.clearFocus()
                                            if (target.isNotBlank()) {
                                                val normalized = FormatUtils.normalizeInputToUrl(
                                                    target,
                                                    settings.searchEngine.queryUrlPrefix
                                                )
                                                if (FormatUtils.isDirectDownloadUrl(normalized)) {
                                                    // Open NewDownloadSheet with untouched URL (never load as WebView page)
                                                    val cookies = runCatching {
                                                        CookieManager.getInstance().getCookie(normalized).orEmpty()
                                                    }.getOrDefault("")
                                                    onInterceptDownload(
                                                        PendingDownloadRequest(
                                                            url = normalized,
                                                            suggestedFileName = FormatUtils.extractFileName(normalized),
                                                            referer = activeTab.url,
                                                            origin = MediaSniffer.extractOrigin(activeTab.url).orEmpty(),
                                                            cookies = cookies,
                                                            userAgent = webViews[activeTab.id]?.settings?.userAgentString
                                                                ?: NetworkClientProvider.DEFAULT_MOBILE_UA
                                                        )
                                                    )
                                                } else {
                                                    preWarmIfNeeded(normalized)
                                                    shieldTrackers[activeTab.id]?.currentPageUrl = normalized
                                                    webViews[activeTab.id]?.loadUrl(normalized)
                                                    onUpdateTabState(activeTab.id, normalized, null, null, null, null, null)
                                                }
                                            }
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            addressInput = activeTab.url
                                            isEditingAddress = true
                                        }
                                        .testTag("browser_omnibox_input")
                                )
                            }
                            // Visual Tab Count Switcher Pill
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = palette.primary.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable { showTabSwitcher = true }
                                    .testTag("browser_tab_switcher_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (tabs.size > 99) "99" else "${tabs.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = palette.primary
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onToggleBookmark(activeTab.title, activeTab.url) },
                                modifier = Modifier.testTag("browser_bookmark_button")
                            ) {
                                Icon(
                                    imageVector = if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = "Bookmark page",
                                    tint = if (isCurrentBookmarked) palette.primary else palette.textSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    val wv = webViews[activeTab.id]
                                    if (activeTab.isLoading) wv?.stopLoading() else wv?.reload()
                                },
                                modifier = Modifier.testTag("browser_reload_button")
                            ) {
                                Icon(
                                    imageVector = if (activeTab.isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                                    contentDescription = if (activeTab.isLoading) "Stop loading" else "Reload page",
                                    tint = palette.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    // Compact quick bookmark strip (+ per-site Shield Paused pill when paused)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isCurrentSitePaused) {
                            Surface(
                                shape = CircleShape,
                                color = palette.warning.copy(alpha = 0.20f),
                                border = BorderStroke(0.75.dp, palette.warning.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .height(30.dp)
                                    .clickable { onToggleSiteShieldPause(activeTab.url) }
                                    .testTag("resume_site_shield_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = palette.warning,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Shield Paused • Resume",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = palette.warning,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        bookmarks.take(5).forEach { bm ->
                            Surface(
                                shape = CircleShape,
                                color = palette.secondary.copy(alpha = 0.14f),
                                border = BorderStroke(0.5.dp, palette.secondary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .height(30.dp)
                                    .clickable {
                                        isEditingAddress = false
                                        focusManager.clearFocus()
                                        preWarmIfNeeded(bm.url)
                                        shieldTrackers[activeTab.id]?.currentPageUrl = bm.url
                                        webViews[activeTab.id]?.loadUrl(bm.url)
                                        onOpenUrl(bm.url)
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = bm.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = activeTab.isLoading && activeTab.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { activeTab.progress / 100f },
                    color = palette.primary,
                    trackColor = palette.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }

            // WebView Container + Pulsing "Media Found" Pill FAB
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(palette.base)
            ) {
                key(activeTab.id, tabRecreateKeys[activeTab.id] ?: 0) {
                    AndroidView(
                        factory = { ctx ->
                            val tracker = shieldTrackers.getOrPut(activeTab.id) { TabShieldTracker(activeTab.url) }
                            tracker.currentPageUrl = activeTab.url
                            webViews[activeTab.id] ?: createConfiguredWebView(
                                context = ctx,
                                tabId = activeTab.id,
                                initialUrl = activeTab.url,
                                desktopMode = activeTab.desktopMode,
                                tracker = tracker,
                                currentSettings = { latestSettings },
                                consumeAllowedOnce = { url ->
                                    val allowed = latestAllowedOnce
                                    if (allowed != null && allowed.first == activeTab.id && allowed.second == url) {
                                        onConsumeAllowedOnceRedirect()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onPreWarmHost = { url -> preWarmIfNeeded(url) },
                                onOpenInNewTab = onOpenInNewTab,
                                onJsDialog = { dialog ->
                                    pendingJsDialog?.result?.cancel()
                                    pendingJsDialog = dialog
                                },
                                onScrollDirection = { showOmnibar ->
                                    omnibarExpanded = showOmnibar
                                },
                                onSslErrorWarning = { warning ->
                                    pendingSslWarning?.handler?.cancel()
                                    pendingSslWarning = warning
                                },
                                onShowCustomView = { view, cb -> enterFullscreen(view, cb) },
                                onHideCustomView = { exitFullscreen(notifyCallback = false) },
                                onRendererCrashed = { crashedTabId ->
                                    if (customFullscreenView != null) {
                                        exitFullscreen(notifyCallback = false)
                                    }
                                    webViews.remove(crashedTabId)?.let { dead ->
                                        runCatching {
                                            (dead.parent as? ViewGroup)?.removeView(dead)
                                            dead.destroy()
                                        }
                                    }
                                    tabRecreateKeys[crashedTabId] = (tabRecreateKeys[crashedTabId] ?: 0) + 1
                                },
                                onUpdateTabState = onUpdateTabState,
                                onRecordShieldEvent = onRecordShieldEvent,
                                onRequestRedirectPermission = onRequestRedirectPermission,
                                onRecordHistory = onRecordHistory,
                                onSniffedMedia = onSniffedMedia,
                                onInterceptDownload = onInterceptDownload
                            ).also { webViews[activeTab.id] = it }
                        },
                        update = { view ->
                            if (view.parent == null) {
                                view.layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Pulsing "Media Found" Pill FAB
                if (activeSniffed.isNotEmpty() || settings.autoSniffEnabled) {
                    val hasMedia = activeSniffed.isNotEmpty()
                    val pulseTransition = rememberInfiniteTransition(label = "media_pulse")
                    val pulseScale by pulseTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = if (hasMedia) 1.06f else 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(850, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "media_pulse_scale"
                    )
                    Surface(
                        onClick = onOpenSniffedSheet,
                        shape = CircleShape,
                        color = if (hasMedia) palette.primary else palette.glassFillStrong,
                        contentColor = if (hasMedia) palette.onAccent else palette.primary,
                        border = BorderStroke(
                            1.dp,
                            if (hasMedia) Color.White.copy(alpha = 0.45f) else palette.primary.copy(alpha = 0.4f)
                        ),
                        shadowElevation = if (hasMedia) 12.dp else 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp)
                            .scale(pulseScale)
                            .testTag("media_sniffer_fab")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (hasMedia) 16.dp else 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = "Detected media streams",
                                modifier = Modifier.size(20.dp)
                            )
                            if (hasMedia) {
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = "Media Found (${activeSniffed.size})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Control Strip
            if (customFullscreenView == null) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    containerColor = palette.glassFillStrong
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { webViews[activeTab.id]?.goBack() },
                            enabled = activeTab.canGoBack,
                            modifier = Modifier.testTag("browser_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = if (activeTab.canGoBack) palette.textPrimary else palette.textMuted
                            )
                        }
                        IconButton(
                            onClick = { webViews[activeTab.id]?.goForward() },
                            enabled = activeTab.canGoForward,
                            modifier = Modifier.testTag("browser_forward_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "Forward",
                                tint = if (activeTab.canGoForward) palette.textPrimary else palette.textMuted
                            )
                        }
                        IconButton(
                            onClick = onNavigateHome,
                            modifier = Modifier.testTag("browser_home_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Home,
                                contentDescription = "Home portals",
                                tint = palette.textPrimary
                            )
                        }
                        IconButton(
                            onClick = onOpenShieldSheet,
                            modifier = Modifier.testTag("browser_shield_inspector_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (activeTab.blockedCount > 0 && !isCurrentSitePaused) {
                                        Badge(
                                            containerColor = palette.success,
                                            contentColor = palette.onAccent
                                        ) {
                                            Text(
                                                text = if (activeTab.blockedCount > 99) "99+" else "${activeTab.blockedCount}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (settings.adShieldEnabled && !isCurrentSitePaused) Icons.Rounded.Shield else Icons.Outlined.Shield,
                                    contentDescription = "Open AdBlock & Redirect Shield",
                                    tint = when {
                                        isCurrentSitePaused -> palette.warning
                                        settings.adShieldEnabled -> palette.success
                                        else -> palette.textMuted
                                    }
                                )
                            }
                        }
                        IconButton(
                            onClick = { onToggleTabDesktopMode(activeTab.id) },
                            modifier = Modifier.testTag("browser_desktop_toggle")
                        ) {
                            Icon(
                                imageVector = if (activeTab.desktopMode) Icons.Outlined.DesktopWindows else Icons.Outlined.PhoneAndroid,
                                contentDescription = "Toggle desktop site",
                                tint = if (activeTab.desktopMode) palette.primary else palette.textSecondary
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, activeTab.url)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share URL"))
                                }
                            },
                            modifier = Modifier.testTag("browser_share_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share link",
                                tint = palette.textSecondary
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeTab.url)))
                                }
                            },
                            modifier = Modifier.testTag("browser_external_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.OpenInBrowser,
                                contentDescription = "Open externally",
                                tint = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Visual Tab Switcher Grid Overlay
        AnimatedVisibility(
            visible = showTabSwitcher && customFullscreenView == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            TabSwitcherGridOverlay(
                tabs = tabs,
                activeTabId = activeTab.id,
                sniffedCounts = sniffedMediaMap.mapValues { it.value.size },
                onSelect = { id ->
                    onSelectTab(id)
                    showTabSwitcher = false
                },
                onCloseTab = onCloseTab,
                onNewTab = {
                    onAddTab()
                    showTabSwitcher = false
                },
                onDismiss = { showTabSwitcher = false },
                topPadding = contentPadding.calculateTopPadding(),
                bottomPadding = contentPadding.calculateBottomPadding()
            )
        }

        // Immersive Fullscreen HTML5 Video Overlay
        customFullscreenView?.let { fsView ->
            AndroidView(
                factory = {
                    (fsView.parent as? ViewGroup)?.removeView(fsView)
                    fsView
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }
    }

    // Safe JS Alert / Confirm dialogs so button/download flows never hang
    pendingJsDialog?.let { dlg ->
        AlertDialog(
            onDismissRequest = {
                dlg.result.cancel()
                pendingJsDialog = null
            },
            containerColor = palette.glassFillStrong,
            title = {
                Text(
                    text = FormatUtils.formatHost(activeTab.url).ifBlank { "Page message" },
                    color = palette.textPrimary
                )
            },
            text = {
                Text(text = dlg.message, color = palette.textSecondary)
            },
            confirmButton = {
                Button(
                    onClick = {
                        dlg.result.confirm()
                        pendingJsDialog = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.onAccent
                    )
                ) {
                    Text(if (dlg.isConfirm) "OK" else "Close", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = if (dlg.isConfirm) {
                {
                    TextButton(
                        onClick = {
                            dlg.result.cancel()
                            pendingJsDialog = null
                        }
                    ) {
                        Text("Cancel", color = palette.textSecondary)
                    }
                }
            } else null
        )
    }

    // Safe SSL Certificate Warning Dialog (never silently proceeds!)
    pendingSslWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = {
                warning.handler.cancel()
                pendingSslWarning = null
            },
            containerColor = palette.glassFillStrong,
            icon = {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.error)
            },
            title = {
                Text("Security Certificate Warning", color = palette.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "The connection to ${warning.host} is not secure (${warning.primaryErrorLabel}).",
                        color = palette.textPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "An attacker may be trying to intercept data on this page. Going back is strongly recommended.",
                        color = palette.textSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        warning.handler.cancel()
                        pendingSslWarning = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.onAccent
                    )
                ) {
                    Text("Go Back (Safe)", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        warning.handler.proceed()
                        pendingSslWarning = null
                    }
                ) {
                    Text("Proceed Anyway", color = palette.error)
                }
            }
        )
    }
}

@Composable
private fun TabSwitcherGridOverlay(
    tabs: List<BrowserTab>,
    activeTabId: String,
    sniffedCounts: Map<String, Int>,
    onSelect: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp
) {
    val palette = AeroTheme.palette
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.base.copy(alpha = 0.94f))
            .clickable(enabled = false) {}
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = topPadding + 12.dp,
                bottom = bottomPadding + 16.dp
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Tab, contentDescription = null, tint = palette.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Open Tabs (${tabs.size})",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onNewTab)
                        .testTag("browser_new_tab_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "New tab", tint = palette.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = palette.onAccent)
                    }
                }
                Spacer(Modifier.width(6.dp))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close tab switcher", tint = palette.textSecondary)
                }
            }

            Spacer(Modifier.height(14.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val isSelected = tab.id == activeTabId
                    val sniffCount = sniffedCounts[tab.id] ?: 0
                    GlassCard(
                        shape = RoundedCornerShape(18.dp),
                        containerColor = if (isSelected) palette.elevated else palette.glassFill,
                        accentBorderColor = if (isSelected) palette.primary else null,
                        onClick = { onSelect(tab.id) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (tab.isSecure) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                    contentDescription = null,
                                    tint = if (tab.isSecure) palette.success else palette.warning,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = tab.title.ifBlank { FormatUtils.formatHost(tab.url) },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) palette.primary else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (tabs.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .clickable { onCloseTab(tab.id) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Close tab", tint = palette.textMuted, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                            Text(
                                text = FormatUtils.formatHost(tab.url),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (tab.blockedCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.success.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "${tab.blockedCount} ads",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.success,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (sniffCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.primary.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "$sniffCount media",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.primary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun sslErrorDescription(error: SslError?): String = when (error?.primaryError) {
    SslError.SSL_EXPIRED -> "Certificate expired"
    SslError.SSL_IDMISMATCH -> "Hostname mismatch"
    SslError.SSL_NOTYETVALID -> "Certificate not yet valid"
    SslError.SSL_UNTRUSTED -> "Untrusted certificate authority"
    SslError.SSL_DATE_INVALID -> "Invalid certificate date"
    else -> "SSL handshake error"
}

private fun headerIgnoreCase(headers: Map<String, String>?, name: String): String {
    if (headers.isNullOrEmpty()) return ""
    return headers[name]
        ?: headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
private fun createConfiguredWebView(
    context: android.content.Context,
    tabId: String,
    initialUrl: String,
    desktopMode: Boolean,
    tracker: TabShieldTracker,
    currentSettings: () -> AppSettings,
    consumeAllowedOnce: (String) -> Boolean,
    onPreWarmHost: (String) -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onJsDialog: (PendingJsDialog) -> Unit,
    onScrollDirection: (showOmnibar: Boolean) -> Unit,
    onSslErrorWarning: (PendingSslWarning) -> Unit,
    onShowCustomView: (View, WebChromeClient.CustomViewCallback?) -> Unit,
    onHideCustomView: () -> Unit,
    onRendererCrashed: (String) -> Unit,
    onUpdateTabState: (
        tabId: String,
        url: String?,
        title: String?,
        isLoading: Boolean?,
        progress: Int?,
        canGoBack: Boolean?,
        canGoForward: Boolean?
    ) -> Unit,
    onRecordShieldEvent: (tabId: String, url: String, reason: String, type: ShieldEventType) -> Unit,
    onRequestRedirectPermission: (PendingRedirectPrompt) -> Unit,
    onRecordHistory: (title: String, url: String) -> Unit,
    onSniffedMedia: (tabId: String, media: SniffedMedia) -> Unit,
    onInterceptDownload: (PendingDownloadRequest) -> Unit
): WebView {
    return WebView(context).apply {
        // Smooth 60/120Hz GPU-accelerated rendering
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        setBackgroundColor(android.graphics.Color.parseColor("#05080F"))
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        fun emitThrottled(url: String, reason: String, type: ShieldEventType) {
            tracker.enqueueShieldEvent(this, url, reason, type) { batch ->
                batch.forEach { ev -> onRecordShieldEvent(tabId, ev.url, ev.reason, ev.type) }
            }
        }

        fun routeUrlDecision(
            view: WebView?,
            targetUrl: String,
            hasGesture: Boolean,
            isServerRedirect: Boolean,
            openAllowedInNewTab: Boolean
        ): Boolean {
            if (targetUrl.isBlank()) return true
            val currentUrl = view?.url.orEmpty().ifBlank { tracker.currentPageUrl }
            val cfg = currentSettings()
            val sitePaused = AdShield.isHostPaused(currentUrl, cfg.pausedShieldHosts)

            var effectiveUrl = targetUrl
            if (!FormatUtils.isSafeHttpUrl(effectiveUrl)) {
                val intentFallback = FormatUtils.extractSafeIntentFallbackUrl(effectiveUrl)
                if (intentFallback != null) {
                    effectiveUrl = intentFallback
                } else {
                    if (!sitePaused && (cfg.redirectBlockEnabled || cfg.popupBlockEnabled)) {
                        emitThrottled(targetUrl, "Blocked non-web app scheme redirect", ShieldEventType.SPAM_REDIRECT)
                    }
                    return true
                }
            }
            val unwrappedFromIntent = effectiveUrl != targetUrl

            fun loadAllowedInPlaceOrNewTab(): Boolean {
                onPreWarmHost(effectiveUrl)
                return when {
                    openAllowedInNewTab -> {
                        onOpenInNewTab(effectiveUrl)
                        true
                    }
                    unwrappedFromIntent -> {
                        tracker.currentPageUrl = effectiveUrl
                        view?.loadUrl(effectiveUrl)
                        true
                    }
                    else -> false
                }
            }

            if (FormatUtils.isDirectDownloadUrl(effectiveUrl) &&
                !effectiveUrl.contains(".m3u8", ignoreCase = true) &&
                !effectiveUrl.contains(".mpd", ignoreCase = true) &&
                (sitePaused || !cfg.adShieldEnabled || !AdShield.shouldBlock(effectiveUrl))
            ) {
                val cookies = runCatching {
                    CookieManager.getInstance().getCookie(effectiveUrl)
                        ?: currentUrl.takeIf { it.isNotBlank() }?.let { CookieManager.getInstance().getCookie(it) }
                }.getOrNull().orEmpty()
                onInterceptDownload(
                    PendingDownloadRequest(
                        url = effectiveUrl,
                        suggestedFileName = FormatUtils.extractFileName(effectiveUrl),
                        referer = currentUrl,
                        origin = MediaSniffer.extractOrigin(currentUrl).orEmpty(),
                        cookies = cookies,
                        userAgent = view?.settings?.userAgentString ?: NetworkClientProvider.DEFAULT_MOBILE_UA
                    )
                )
                return true
            }

            if (consumeAllowedOnce(effectiveUrl)) {
                return loadAllowedInPlaceOrNewTab()
            }

            if (sitePaused) {
                return loadAllowedInPlaceOrNewTab()
            }

            if (!cfg.redirectBlockEnabled) {
                if (cfg.adShieldEnabled && AdShield.shouldBlock(effectiveUrl, isMainFrame = true)) {
                    emitThrottled(effectiveUrl, "Blocked ad/popunder domain", ShieldEventType.AD_TRACKER)
                    return true
                }
                return loadAllowedInPlaceOrNewTab()
            }

            val now = System.currentTimeMillis()
            val recentLinkTap = (now - tracker.lastUserLinkTapMs.get()) < 2200L &&
                (tracker.lastUserLinkHref.isBlank() || AdShield.isSameSite(tracker.lastUserLinkHref, effectiveUrl))
            val overlayJustBlocked = (now - tracker.lastOverlayBlockedMs.get()) < 2200L
            val hitType = view?.hitTestResult?.type ?: WebView.HitTestResult.UNKNOWN_TYPE
            val hitIsLink = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

            val decision = AdShield.classifyRedirect(
                currentUrl = currentUrl,
                targetUrl = effectiveUrl,
                mode = cfg.redirectGuardMode,
                trustedHosts = cfg.trustedHosts,
                hasGesture = hasGesture,
                isServerRedirect = isServerRedirect,
                recentUserLinkTap = recentLinkTap,
                recentHitTestIsLink = hitIsLink,
                overlayRecentlyBlocked = overlayJustBlocked
            )

            return when (decision) {
                RedirectDecision.Allow -> loadAllowedInPlaceOrNewTab()
                is RedirectDecision.BlockSpam -> {
                    emitThrottled(effectiveUrl, decision.reason, ShieldEventType.SPAM_REDIRECT)
                    true
                }
                is RedirectDecision.Prompt -> {
                    emitThrottled(
                        effectiveUrl,
                        decision.reason,
                        if (decision.isSuspicious) ShieldEventType.SPAM_REDIRECT else ShieldEventType.CROSS_SITE_PROMPT
                    )
                    onRequestRedirectPermission(
                        PendingRedirectPrompt(
                            id = UUID.randomUUID().toString(),
                            tabId = tabId,
                            fromHost = AdShield.extractHost(currentUrl),
                            targetUrl = effectiveUrl,
                            targetHost = AdShield.extractHost(effectiveUrl).ifBlank { effectiveUrl },
                            isSuspicious = decision.isSuspicious,
                            reason = decision.reason,
                            hasGesture = hasGesture,
                            isServerRedirect = isServerRedirect
                        )
                    )
                    true
                }
            }
        }

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                offscreenPreRaster = true
            }
            // Hardened WebSettings: block local file/content URI exfiltration
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = if (desktopMode) {
                NetworkClientProvider.DEFAULT_DESKTOP_UA
            } else {
                NetworkClientProvider.DEFAULT_MOBILE_UA
            }
        }

        // Auto-collapse/expand omnibar on WebView scroll
        setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            val dy = scrollY - oldScrollY
            if (scrollY <= 24 || dy < -28) {
                onScrollDirection(true)
            } else if (dy > 48 && scrollY > 140) {
                onScrollDirection(false)
            }
        }

        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onShieldEvent(type: String, detail: String) {
                    val now = System.currentTimeMillis()
                    when (type) {
                        "overlay" -> {
                            tracker.lastOverlayBlockedMs.set(now)
                            emitThrottled(detail, "Neutralized invisible overlay click-trap", ShieldEventType.OVERLAY_TRAP)
                        }
                        "popup" -> {
                            emitThrottled(detail, "Blocked scripted popup / synthetic redirect", ShieldEventType.POPUP_BLOCKED)
                        }
                        "user_link_tap" -> {
                            tracker.lastUserLinkTapMs.set(now)
                            tracker.lastUserLinkHref = detail
                        }
                    }
                }
            },
            "AeroShieldBridge"
        )

        webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    detail?.didCrash() == true
                } else {
                    false
                }
                Log.w("AeroBrowser", "WebView renderer gone (didCrash=$crashed) for tab=$tabId; recovering")
                view?.post { onRendererCrashed(tabId) } ?: onRendererCrashed(tabId)
                return true
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                if (handler == null) return
                val host = error?.url?.let { rawUrl ->
                    AdShield.extractHost(rawUrl).ifBlank { rawUrl }
                }
                    ?: view?.url?.let { AdShield.extractHost(it) }
                    ?: "this website"
                view?.post {
                    onSslErrorWarning(
                        PendingSslWarning(
                            host = host,
                            primaryErrorLabel = sslErrorDescription(error),
                            handler = handler
                        )
                    )
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString().orEmpty()
                return routeUrlDecision(
                    view = view,
                    targetUrl = targetUrl,
                    hasGesture = request?.hasGesture() ?: false,
                    isServerRedirect = request?.isRedirect ?: false,
                    openAllowedInNewTab = false
                )
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (reqUrl.isBlank()) return super.shouldInterceptRequest(view, request)
                val cfg = currentSettings()
                val headers = request?.requestHeaders
                val reqReferer = headerIgnoreCase(headers, "Referer")
                val isMain = request?.isForMainFrame ?: false
                // NEVER call view?.url here: shouldInterceptRequest runs on a Chromium IO thread.
                val hostForPauseCheck = if (isMain) reqUrl else reqReferer.ifBlank { tracker.currentPageUrl }
                val isPaused = AdShield.isHostPaused(hostForPauseCheck, cfg.pausedShieldHosts)
                if (!isPaused && cfg.adShieldEnabled && AdShield.shouldBlock(reqUrl, isMainFrame = isMain)) {
                    emitThrottled(reqUrl, "Blocked ad/tracker resource", ShieldEventType.AD_TRACKER)
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                val reqOrigin = headerIgnoreCase(headers, "Origin")
                    .ifBlank { MediaSniffer.extractOrigin(reqReferer).orEmpty() }
                val cookies = runCatching {
                    CookieManager.getInstance().getCookie(reqUrl)
                        ?: reqReferer.takeIf { it.isNotBlank() }?.let { CookieManager.getInstance().getCookie(it) }
                }.getOrNull().orEmpty()
                val sniffed = MediaSniffer.sniff(
                    url = reqUrl,
                    pageUrl = reqReferer.ifBlank { tracker.currentPageUrl },
                    cookies = cookies,
                    userAgent = headerIgnoreCase(headers, "User-Agent")
                        .ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA },
                    origin = reqOrigin
                )
                if (sniffed != null) {
                    view?.post { onSniffedMedia(tabId, sniffed) }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) {
                    tracker.currentPageUrl = url
                    onPreWarmHost(url)
                }
                onUpdateTabState(tabId, url, null, true, 10, view?.canGoBack(), view?.canGoForward())
                val cfg = currentSettings()
                val paused = AdShield.isHostPaused(url.orEmpty(), cfg.pausedShieldHosts)
                val effAd = cfg.adShieldEnabled && !paused
                val effPopup = cfg.popupBlockEnabled && !paused
                val effOverlay = cfg.antiOverlayEnabled && !paused
                view?.evaluateJavascript(
                    AdShield.buildFlagSyncScript(effAd, effPopup, effOverlay),
                    null
                )
                view?.evaluateJavascript(AdShield.SHIELD_SCRIPT, null)
                if (effAd) {
                    val cssJs = AdShield.dynamicFilterEngine?.cosmeticCssInjectionScript().orEmpty()
                    if (cssJs.isNotBlank()) view?.evaluateJavascript(cssJs, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank()) {
                    tracker.currentPageUrl = url
                }
                val pageTitle = view?.title
                onUpdateTabState(tabId, url, pageTitle, false, 100, view?.canGoBack(), view?.canGoForward())
                val cfg = currentSettings()
                val paused = AdShield.isHostPaused(url.orEmpty(), cfg.pausedShieldHosts)
                val effAd = cfg.adShieldEnabled && !paused
                val effPopup = cfg.popupBlockEnabled && !paused
                val effOverlay = cfg.antiOverlayEnabled && !paused
                view?.evaluateJavascript(
                    AdShield.buildFlagSyncScript(effAd, effPopup, effOverlay),
                    null
                )
                view?.evaluateJavascript(AdShield.SHIELD_SCRIPT, null)
                if (effAd) {
                    val cssJs = AdShield.dynamicFilterEngine?.cosmeticCssInjectionScript().orEmpty()
                    if (cssJs.isNotBlank()) view?.evaluateJavascript(cssJs, null)
                }
                if (!url.isNullOrBlank()) {
                    onRecordHistory(pageTitle.orEmpty(), url)
                }
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null) {
                    onShowCustomView(view, callback)
                }
            }

            override fun onHideCustomView() {
                onHideCustomView()
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                val curUrl = view?.url
                if (!curUrl.isNullOrBlank()) {
                    tracker.currentPageUrl = curUrl
                }
                onUpdateTabState(
                    tabId,
                    curUrl,
                    view?.title,
                    newProgress < 100,
                    newProgress,
                    view?.canGoBack(),
                    view?.canGoForward()
                )
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                onUpdateTabState(tabId, null, title, null, null, null, null)
            }

            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                if (result == null) return false
                onJsDialog(PendingJsDialog(message.orEmpty(), isConfirm = false, result = result))
                return true
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                if (result == null) return false
                onJsDialog(PendingJsDialog(message.orEmpty(), isConfirm = true, result = result))
                return true
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val cfg = currentSettings()
                val currentUrl = view?.url.orEmpty().ifBlank { tracker.currentPageUrl }
                val sitePaused = AdShield.isHostPaused(currentUrl, cfg.pausedShieldHosts)
                val hit = view?.hitTestResult
                val hitIsAnchor = hit?.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                    hit?.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                val hitUrl = if (hitIsAnchor) {
                    hit?.extra?.takeIf { FormatUtils.isSafeHttpUrl(it) }
                } else {
                    null
                }
                val userLinkRecent = (System.currentTimeMillis() - tracker.lastUserLinkTapMs.get()) < 1500L
                val isGenuineGesture = isUserGesture || userLinkRecent || hitUrl != null

                if (!isGenuineGesture && !sitePaused && cfg.popupBlockEnabled) {
                    emitThrottled(currentUrl, "Blocked automatic popup window", ShieldEventType.POPUP_BLOCKED)
                    return false
                }

                // Direct URL already known via hitTestResult
                if (hitUrl != null) {
                    routeUrlDecision(
                        view = view,
                        targetUrl = hitUrl,
                        hasGesture = true,
                        isServerRedirect = false,
                        openAllowedInNewTab = true
                    )
                    return false
                }

                // JS button window.open(url) / form target="_blank": capture URL through temporary WebView transport
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val tempHandled = AtomicBoolean(false)
                val tempWebView = WebView(context).apply {
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        private fun captureAndDestroy(capturedUrl: String, isRedirect: Boolean) {
                            val clean = capturedUrl.trim()
                            if (clean.isBlank() || clean.equals("about:blank", ignoreCase = true)) {
                                return
                            }
                            if (tempHandled.compareAndSet(false, true)) {
                                post {
                                    routeUrlDecision(
                                        view = view,
                                        targetUrl = clean,
                                        hasGesture = isGenuineGesture,
                                        isServerRedirect = isRedirect,
                                        openAllowedInNewTab = true
                                    )
                                    runCatching {
                                        stopLoading()
                                        destroy()
                                    }
                                }
                            }
                        }

                        override fun onRenderProcessGone(
                            tempView: WebView?,
                            detail: RenderProcessGoneDetail?
                        ): Boolean {
                            if (tempHandled.compareAndSet(false, true)) {
                                runCatching { destroy() }
                            }
                            return true
                        }

                        override fun shouldOverrideUrlLoading(
                            tempView: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val target = request?.url?.toString().orEmpty()
                            captureAndDestroy(target, request?.isRedirect ?: false)
                            return true
                        }

                        override fun onPageStarted(tempView: WebView?, url: String?, favicon: Bitmap?) {
                            captureAndDestroy(url.orEmpty(), false)
                        }
                    }
                    postDelayed({
                        if (tempHandled.compareAndSet(false, true)) {
                            runCatching {
                                stopLoading()
                                destroy()
                            }
                        }
                    }, 8_000L)
                }
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            if (!FormatUtils.isSafeHttpUrl(url)) return@setDownloadListener
            val cfg = currentSettings()
            val ref = this.url.orEmpty().ifBlank { tracker.currentPageUrl }
            val sitePaused = AdShield.isHostPaused(ref, cfg.pausedShieldHosts)
            if (!sitePaused && cfg.adShieldEnabled && AdShield.shouldBlock(url)) {
                emitThrottled(url, "Blocked malicious ad download", ShieldEventType.AD_TRACKER)
                return@setDownloadListener
            }
            val cookies = runCatching {
                CookieManager.getInstance().getCookie(url)
                    ?: ref.takeIf { it.isNotBlank() }?.let { CookieManager.getInstance().getCookie(it) }
            }.getOrNull().orEmpty()
            val fileName = FormatUtils.extractFileName(url, contentDisposition, mimeType)
            onInterceptDownload(
                PendingDownloadRequest(
                    url = url,
                    suggestedFileName = fileName,
                    mimeType = mimeType.orEmpty(),
                    contentLength = contentLength,
                    referer = ref,
                    origin = MediaSniffer.extractOrigin(ref).orEmpty(),
                    cookies = cookies,
                    userAgent = userAgent?.takeIf { it.isNotBlank() } ?: this.settings.userAgentString
                )
            )
        }

        onPreWarmHost(initialUrl)
        loadUrl(initialUrl)
    }
}
