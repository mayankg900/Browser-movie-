package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.local.BookmarkEntity
import com.example.data.model.AppSettings
import com.example.data.model.BrowserTab
import com.example.data.model.PendingDownloadRequest
import com.example.data.model.SniffedMedia
import com.example.engine.AdShield
import com.example.engine.FormatUtils
import com.example.engine.MediaSniffer
import com.example.engine.NetworkClientProvider
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GlassBorderTop
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletSecondary
import java.io.ByteArrayInputStream

@Composable
fun BrowserScreen(
    tabs: List<BrowserTab>,
    activeTabId: String,
    bookmarks: List<BookmarkEntity>,
    settings: AppSettings,
    sniffedMediaMap: Map<String, List<SniffedMedia>>,
    pendingNavigation: Pair<String, String>?,
    onConsumePendingNavigation: () -> Unit,
    onSelectTab: (String) -> Unit,
    onAddTab: () -> Unit,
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
    onIncrementBlocked: (String) -> Unit,
    onToggleTabDesktopMode: (String) -> Unit,
    onToggleAdShield: (Boolean) -> Unit,
    onToggleBookmark: (title: String, url: String) -> Unit,
    onRecordHistory: (title: String, url: String) -> Unit,
    onSniffedMedia: (tabId: String, media: SniffedMedia) -> Unit,
    onOpenSniffedSheet: () -> Unit,
    onInterceptDownload: (PendingDownloadRequest) -> Unit,
    onNavigateHome: () -> Unit,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    var addressInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var isEditingAddress by remember { mutableStateOf(false) }

    val activeSniffed = sniffedMediaMap[activeTab.id].orEmpty()
    val isCurrentBookmarked = bookmarks.any { it.url == activeTab.url }

    // Execute explicit navigation triggers from Home or Omnibox
    LaunchedEffect(pendingNavigation) {
        if (pendingNavigation != null) {
            val (tabId, url) = pendingNavigation
            webViews[tabId]?.loadUrl(url)
            onConsumePendingNavigation()
        }
    }

    // Apply desktop mode changes live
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

    // Clean up closed tabs
    LaunchedEffect(tabs) {
        val liveIds = tabs.map { it.id }.toSet()
        val deadKeys = webViews.keys.filterNot { it in liveIds }
        deadKeys.forEach { id ->
            webViews.remove(id)?.apply {
                stopLoading()
                destroy()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViews.values.forEach { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.destroy()
                }
            }
            webViews.clear()
        }
    }

    BackHandler(enabled = true) {
        val wv = webViews[activeTab.id]
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onNavigateHome()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding()
            )
    ) {
        // Glass Top Omnibox
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(18.dp),
            containerColor = GlassFillStrong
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
                    tint = if (activeTab.isSecure) EmeraldSuccess else AmberWarning,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = if (isEditingAddress) addressInput else FormatUtils.formatHost(activeTab.url),
                        onValueChange = {
                            if (!isEditingAddress) isEditingAddress = true
                            addressInput = it
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                        cursorBrush = SolidColor(CyanPrimary),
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
                                    webViews[activeTab.id]?.loadUrl(normalized)
                                    onUpdateTabState(activeTab.id, normalized, null, null, null, null, null)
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
                IconButton(
                    onClick = { onToggleBookmark(activeTab.title, activeTab.url) },
                    modifier = Modifier.testTag("browser_bookmark_button")
                ) {
                    Icon(
                        imageVector = if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Bookmark page",
                        tint = if (isCurrentBookmarked) CyanPrimary else TextSecondary,
                        modifier = Modifier.size(20.dp)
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
                        tint = CyanPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Quick Site Pills & Tab Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val isSelected = tab.id == activeTab.id
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) CyanPrimary.copy(alpha = 0.20f) else ObsidianElevated.copy(alpha = 0.72f),
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) CyanPrimary else GlassBorderTop
                    ),
                    modifier = Modifier
                        .height(36.dp)
                        .clickable { onSelectTab(tab.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tab.title.take(14),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) CyanPrimary else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tabs.size > 1) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { onCloseTab(tab.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Close tab",
                                    tint = TextMuted,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        } else {
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                }
            }

            Surface(
                shape = CircleShape,
                color = ObsidianElevated,
                border = BorderStroke(1.dp, GlassBorderTop),
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onAddTab)
                    .testTag("browser_new_tab_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "New tab",
                        tint = CyanPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.width(4.dp))

            bookmarks.take(4).forEach { bm ->
                Surface(
                    shape = CircleShape,
                    color = VioletSecondary.copy(alpha = 0.14f),
                    border = BorderStroke(0.5.dp, VioletSecondary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .height(34.dp)
                        .clickable {
                            isEditingAddress = false
                            focusManager.clearFocus()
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
                            color = VioletSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Loading Progress Line
        AnimatedVisibility(visible = activeTab.isLoading && activeTab.progress in 1..99) {
            LinearProgressIndicator(
                progress = { activeTab.progress / 100f },
                color = CyanPrimary,
                trackColor = ObsidianSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            )
        }

        // WebView Container + Floating Media Sniffer FAB
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(ObsidianBase)
        ) {
            key(activeTab.id) {
                AndroidView(
                    factory = { ctx ->
                        webViews[activeTab.id] ?: createConfiguredWebView(
                            context = ctx,
                            tabId = activeTab.id,
                            initialUrl = activeTab.url,
                            desktopMode = activeTab.desktopMode,
                            adShieldEnabled = { settings.adShieldEnabled },
                            onUpdateTabState = onUpdateTabState,
                            onIncrementBlocked = onIncrementBlocked,
                            onRecordHistory = onRecordHistory,
                            onSniffedMedia = onSniffedMedia,
                            onInterceptDownload = onInterceptDownload
                        ).also { webViews[activeTab.id] = it }
                    },
                    update = { view ->
                        val parent = view.parent as? ViewGroup
                        if (parent == null) {
                            view.layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Floating 1DM-style Media Sniffer Badge
            if (activeSniffed.isNotEmpty() || settings.autoSniffEnabled) {
                FloatingActionButton(
                    onClick = onOpenSniffedSheet,
                    containerColor = if (activeSniffed.isNotEmpty()) CyanPrimary else GlassFillStrong,
                    contentColor = if (activeSniffed.isNotEmpty()) TextOnAccent else CyanPrimary,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 14.dp)
                        .testTag("media_sniffer_fab")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radar,
                            contentDescription = "Detected media streams",
                            modifier = Modifier.size(20.dp)
                        )
                        if (activeSniffed.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${activeSniffed.size}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }

        // Sleek Browser Bottom Control Strip
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(18.dp),
            containerColor = GlassFillStrong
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
                        tint = if (activeTab.canGoBack) TextPrimary else TextMuted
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
                        tint = if (activeTab.canGoForward) TextPrimary else TextMuted
                    )
                }
                IconButton(
                    onClick = onNavigateHome,
                    modifier = Modifier.testTag("browser_home_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Home,
                        contentDescription = "Home portals",
                        tint = TextPrimary
                    )
                }
                IconButton(
                    onClick = { onToggleAdShield(!settings.adShieldEnabled) },
                    modifier = Modifier.testTag("browser_shield_toggle")
                ) {
                    Icon(
                        imageVector = if (settings.adShieldEnabled) Icons.Rounded.Shield else Icons.Outlined.Shield,
                        contentDescription = "Toggle Ad Shield",
                        tint = if (settings.adShieldEnabled) EmeraldSuccess else TextMuted
                    )
                }
                IconButton(
                    onClick = { onToggleTabDesktopMode(activeTab.id) },
                    modifier = Modifier.testTag("browser_desktop_toggle")
                ) {
                    Icon(
                        imageVector = if (activeTab.desktopMode) Icons.Outlined.DesktopWindows else Icons.Outlined.PhoneAndroid,
                        contentDescription = "Toggle desktop site",
                        tint = if (activeTab.desktopMode) CyanPrimary else TextSecondary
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
                        tint = TextSecondary
                    )
                }
                IconButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(activeTab.url))
                            context.startActivity(intent)
                        }
                    },
                    modifier = Modifier.testTag("browser_external_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInBrowser,
                        contentDescription = "Open externally",
                        tint = TextSecondary
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: android.content.Context,
    tabId: String,
    initialUrl: String,
    desktopMode: Boolean,
    adShieldEnabled: () -> Boolean,
    onUpdateTabState: (
        tabId: String,
        url: String?,
        title: String?,
        isLoading: Boolean?,
        progress: Int?,
        canGoBack: Boolean?,
        canGoForward: Boolean?
    ) -> Unit,
    onIncrementBlocked: (String) -> Unit,
    onRecordHistory: (title: String, url: String) -> Unit,
    onSniffedMedia: (tabId: String, media: SniffedMedia) -> Unit,
    onInterceptDownload: (PendingDownloadRequest) -> Unit
): WebView {
    return WebView(context).apply {
        setBackgroundColor(android.graphics.Color.parseColor("#05080F"))
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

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
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = if (desktopMode) {
                NetworkClientProvider.DEFAULT_DESKTOP_UA
            } else {
                NetworkClientProvider.DEFAULT_MOBILE_UA
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString().orEmpty()
                if (!FormatUtils.isSafeHttpUrl(targetUrl)) {
                    // Block non-HTTP(S) ad redirects & intent hijacks
                    onIncrementBlocked(tabId)
                    return true
                }
                if (adShieldEnabled() && AdShield.shouldBlock(targetUrl)) {
                    onIncrementBlocked(tabId)
                    return true
                }
                if (MediaSniffer.isDownloadableFileUrl(targetUrl) && !targetUrl.contains(".m3u8")) {
                    val cookies = CookieManager.getInstance().getCookie(targetUrl).orEmpty()
                    onInterceptDownload(
                        PendingDownloadRequest(
                            url = targetUrl,
                            suggestedFileName = FormatUtils.extractFileName(targetUrl),
                            referer = view?.url.orEmpty(),
                            cookies = cookies,
                            userAgent = view?.settings?.userAgentString.orEmpty()
                        )
                    )
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (adShieldEnabled() && AdShield.shouldBlock(reqUrl)) {
                    onIncrementBlocked(tabId)
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                val sniffed = MediaSniffer.sniff(
                    url = reqUrl,
                    pageUrl = request?.requestHeaders?.get("Referer").orEmpty(),
                    cookies = CookieManager.getInstance().getCookie(reqUrl).orEmpty(),
                    userAgent = request?.requestHeaders?.get("User-Agent")
                        ?: NetworkClientProvider.DEFAULT_MOBILE_UA
                )
                if (sniffed != null) {
                    view?.post { onSniffedMedia(tabId, sniffed) }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                onUpdateTabState(
                    tabId,
                    url,
                    null,
                    true,
                    10,
                    view?.canGoBack(),
                    view?.canGoForward()
                )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val pageTitle = view?.title
                onUpdateTabState(
                    tabId,
                    url,
                    pageTitle,
                    false,
                    100,
                    view?.canGoBack(),
                    view?.canGoForward()
                )
                if (!url.isNullOrBlank()) {
                    onRecordHistory(pageTitle.orEmpty(), url)
                }
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onUpdateTabState(
                    tabId,
                    view?.url,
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

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                // Prevent unwanted popunder ad windows
                if (adShieldEnabled()) {
                    onIncrementBlocked(tabId)
                }
                return false
            }
        }

        setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            if (!FormatUtils.isSafeHttpUrl(url)) return@setDownloadListener
            val cookies = CookieManager.getInstance().getCookie(url).orEmpty()
            val fileName = FormatUtils.extractFileName(url, contentDisposition, mimeType)
            onInterceptDownload(
                PendingDownloadRequest(
                    url = url,
                    suggestedFileName = fileName,
                    mimeType = mimeType.orEmpty(),
                    contentLength = contentLength,
                    referer = this.url.orEmpty(),
                    cookies = cookies,
                    userAgent = userAgent.orEmpty()
                )
            )
        }

        loadUrl(initialUrl)
    }
}
