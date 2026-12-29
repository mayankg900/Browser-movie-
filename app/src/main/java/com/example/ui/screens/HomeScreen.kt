package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.cinema.CinemaLibraryStore
import com.example.cinema.CinemaMath
import com.example.cinema.CinemaVideoItem
import com.example.cinema.VideoThumbnailCache
import com.example.data.local.BookmarkEntity
import com.example.data.local.DownloadWithSegments
import com.example.data.model.AppSettings
import com.example.data.model.DownloadStatus
import com.example.data.model.NetworkStatus
import com.example.engine.FormatUtils
import com.example.ui.components.DownloadCard
import com.example.ui.components.GlassCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AeroTheme

@Composable
fun HomeScreen(
    bookmarks: List<BookmarkEntity>,
    downloads: List<DownloadWithSegments>,
    settings: AppSettings,
    networkStatus: NetworkStatus,
    aggregateSpeedBps: Long,
    onOpenSite: (String) -> Unit,
    onAddBookmark: (title: String, url: String) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onOpenNewDownload: () -> Unit,
    onOpenDownloadsTab: () -> Unit,
    onOpenBoostTab: () -> Unit,
    onDownloadClick: (Long) -> Unit,
    onPauseDownload: (Long) -> Unit,
    onResumeDownload: (Long) -> Unit,
    onOpenFile: (DownloadWithSegments) -> Unit,
    onPlayInCinema: (DownloadWithSegments) -> Unit,
    onShareFile: (DownloadWithSegments) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    onOpenCinemaHub: () -> Unit,
    onResumeCinemaItem: (CinemaVideoItem) -> Unit,
    contentPadding: PaddingValues
) {
    val palette = AeroTheme.palette
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    val cinemaHistory by CinemaLibraryStore.historyFlow.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        CinemaLibraryStore.loadHistory(context)
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                CinemaLibraryStore.loadHistory(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val continueWatching = remember(cinemaHistory) {
        cinemaHistory.filter { item ->
            item.positionMs > 0L && (item.durationMs <= 5_000L || item.progressFraction < 0.96f)
        }.ifEmpty { cinemaHistory.take(6) }.take(10)
    }

    val activeDownloads = remember(downloads) {
        downloads.filter {
            it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                it.download.downloadStatus == DownloadStatus.PROBING ||
                it.download.downloadStatus == DownloadStatus.MERGING ||
                it.download.downloadStatus == DownloadStatus.SCANNING ||
                it.download.downloadStatus == DownloadStatus.EXPORTING ||
                it.download.downloadStatus == DownloadStatus.QUEUED
        }
    }
    val completedCount = remember(downloads) {
        downloads.count { it.download.downloadStatus == DownloadStatus.COMPLETED }
    }
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_banner_1798297147013)
    } else null

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 10.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header brand bar + Cinema Hub shortcut
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Aero",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "DL",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.primary
                        )
                    }
                    Text(
                        text = "${settings.appTheme.label} • ${settings.defaultThreads}-Thread Engine",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.primary.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.42f)),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenCinemaHub)
                            .testTag("home_open_cinema_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = "Open Aero Cinema", tint = palette.primary, modifier = Modifier.size(14.dp))
                            Text(
                                "Cinema",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.primary
                            )
                        }
                    }
                    StatusPill(
                        label = if (networkStatus.isConnected) networkStatus.transportLabel else "Offline",
                        accentColor = if (networkStatus.isConnected) palette.success else palette.textMuted,
                        icon = Icons.Rounded.Wifi
                    )
                }
            }
        }

        // Flagship Glass Hero Banner
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                accentBorderColor = palette.primary
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                ) {
                    AsyncImage(
                        model = R.drawable.img_hero_banner_1798297147013,
                        contentDescription = "AeroDL high-speed engine banner",
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        palette.base.copy(alpha = 0.92f),
                                        palette.base.copy(alpha = 0.56f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatusPill(
                            label = if (settings.adShieldEnabled) "AD SHIELD ON" else "SHIELD OFF",
                            accentColor = if (settings.adShieldEnabled) palette.primary else palette.textMuted,
                            icon = Icons.Rounded.Shield
                        )
                        Column {
                            val (speedNum, speedUnit) = FormatUtils.formatSpeedNumber(aggregateSpeedBps)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = speedNum,
                                    style = MaterialTheme.typography.displaySmall,
                                    color = palette.textPrimary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = speedUnit,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.primary,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                            Text(
                                text = if (activeDownloads.isNotEmpty()) {
                                    "${activeDownloads.size} active multi-thread transfer(s)"
                                } else {
                                    "16-thread downloader & GPU HDR Cinema"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Continue Watching Cinema Carousel
        if (continueWatching.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Continue Watching",
                    trailing = {
                        TextButton(onClick = onOpenCinemaHub) {
                            Text("Open Cinema", color = palette.primary)
                        }
                    },
                    bottomPadding = 2.dp
                )
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.testTag("home_continue_watching_carousel")
                ) {
                    items(continueWatching, key = { it.uri }) { video ->
                        ContinueWatchingCard(
                            item = video,
                            onClick = { onResumeCinemaItem(video) }
                        )
                    }
                }
            }
        }

        // Quick Telemetry Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickStatCard(
                    label = "Active",
                    value = "${activeDownloads.size}",
                    accent = palette.primary,
                    icon = Icons.Rounded.Download,
                    onClick = onOpenDownloadsTab,
                    modifier = Modifier.weight(1f)
                )
                QuickStatCard(
                    label = "Done",
                    value = "$completedCount",
                    accent = palette.success,
                    icon = Icons.Rounded.CheckCircle,
                    onClick = onOpenDownloadsTab,
                    modifier = Modifier.weight(1f)
                )
                QuickStatCard(
                    label = "Threads",
                    value = "${settings.defaultThreads}x",
                    accent = palette.secondary,
                    icon = Icons.Rounded.Bolt,
                    onClick = onOpenBoostTab,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Direct URL Action Bar
        item {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_add_url_card"),
                onClick = onOpenNewDownload
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(palette.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Direct Turbo / HLS Download",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Paste MP4, MKV, .m3u8 HLS or file URL",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.primary
                    ) {
                        Text(
                            text = "Add URL",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.onAccent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        // Movie Portals & Bookmarks
        item {
            SectionHeader(
                title = "Web Portals & Browser",
                trailing = {
                    TextButton(
                        onClick = { showAddBookmarkDialog = true },
                        modifier = Modifier.testTag("add_bookmark_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Add Site", color = palette.primary)
                    }
                },
                bottomPadding = 2.dp
            )
        }

        items(bookmarks.chunked(2)) { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowItems.forEach { bookmark ->
                    PortalCard(
                        bookmark = bookmark,
                        onOpen = { onOpenSite(bookmark.url) },
                        onDelete = if (!bookmark.isPinned) {
                            { onDeleteBookmark(bookmark.id) }
                        } else null,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        // Open Any Site Banner
        item {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_open_browser_card"),
                onClick = { onOpenSite(bookmarks.firstOrNull()?.url ?: "https://hdhub4u.eat/") }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        tint = palette.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Open Inbuilt Smart Browser",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Fullscreen video, Ad Shield & live HLS sniffer",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Active Downloads Peek
        if (activeDownloads.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Active Transfers",
                    trailing = {
                        TextButton(onClick = onOpenDownloadsTab) {
                            Text("View All", color = palette.primary)
                        }
                    },
                    bottomPadding = 2.dp
                )
            }
            items(activeDownloads.take(3), key = { it.download.id }) { item ->
                DownloadCard(
                    item = item,
                    onCardClick = { onDownloadClick(item.download.id) },
                    onPause = { onPauseDownload(item.download.id) },
                    onResume = { onResumeDownload(item.download.id) },
                    onOpen = { onOpenFile(item) },
                    onPlayInCinema = { onPlayInCinema(item) },
                    onShare = { onShareFile(item) },
                    onDelete = { onDeleteDownload(item.download.id) }
                )
            }
        }
    }

    if (showAddBookmarkDialog) {
        AddBookmarkDialog(
            onDismiss = { showAddBookmarkDialog = false },
            onSave = { title, url ->
                onAddBookmark(title, url)
                showAddBookmarkDialog = false
            }
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    item: CinemaVideoItem,
    onClick: () -> Unit
) {
    val palette = AeroTheme.palette
    val context = LocalContext.current
    var thumb by remember(item.uri) { mutableStateOf<Bitmap?>(VideoThumbnailCache.peekThumbnail(item.uri)) }
    var resPill by remember(item.uri) { mutableStateOf(item.resolutionLabel.ifBlank { VideoThumbnailCache.peekResolution(item.uri) }) }

    LaunchedEffect(item.uri) {
        if (thumb == null || resPill.isBlank()) {
            val meta = VideoThumbnailCache.load(context, item.uri, item.positionMs)
            if (meta.thumbnail != null) thumb = meta.thumbnail
            if (resPill.isBlank() && meta.resolutionLabel.isNotBlank()) resPill = meta.resolutionLabel
        }
    }

    GlassCard(
        modifier = Modifier.width(198.dp),
        shape = RoundedCornerShape(20.dp),
        accentBorderColor = palette.primary.copy(alpha = 0.55f),
        onClick = onClick
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(palette.elevated),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null && !thumb!!.isRecycled) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Movie,
                        contentDescription = null,
                        tint = palette.primary.copy(alpha = 0.65f),
                        modifier = Modifier.size(30.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))
                        )
                )
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
                if (resPill.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.68f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = resPill,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (item.progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { item.progressFraction },
                        color = palette.primary,
                        trackColor = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.BottomCenter)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val timeLine = if (item.durationMs > 1_000L) {
                    val left = (item.durationMs - item.positionMs).coerceAtLeast(0L)
                    "${CinemaMath.formatTimecode(left)} left"
                } else {
                    item.sourceTag
                }
                Text(
                    text = timeLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.primary
                )
            }
        }
    }
}

@Composable
private fun QuickStatCard(
    label: String,
    value: String,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = AeroTheme.palette
    GlassCard(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        onClick = onClick
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(6.dp))
            Text(text = value, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
    }
}

@Composable
private fun PortalCard(
    bookmark: BookmarkEntity,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val palette = AeroTheme.palette
    val accent = when (bookmark.accentKey) {
        "violet" -> palette.secondary
        "emerald" -> palette.success
        else -> palette.primary
    }

    GlassCard(
        modifier = modifier.testTag("portal_card_${bookmark.id}"),
        shape = RoundedCornerShape(20.dp),
        accentBorderColor = if (bookmark.isPinned) accent else null,
        onClick = onOpen
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (bookmark.isPinned) Icons.Outlined.Movie else Icons.Outlined.Language,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Remove site",
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = accent.copy(alpha = 0.14f),
                        border = BorderStroke(0.5.dp, accent.copy(alpha = 0.35f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(13.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = bookmark.title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = FormatUtils.formatHost(bookmark.url),
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AddBookmarkDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, url: String) -> Unit
) {
    val palette = AeroTheme.palette
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.glassFillStrong,
        title = { Text("Add Website Bookmark", color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Site Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.glassBorderTop,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    )
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL or Domain") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.glassBorderTop,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, url) },
                enabled = url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onAccent,
                    disabledContainerColor = palette.elevated
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textSecondary)
            }
        }
    )
}
