package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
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
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GlassBorderTop
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletSecondary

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
    onShareFile: (DownloadWithSegments) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    contentPadding: PaddingValues
) {
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    val activeDownloads = remember(downloads) {
        downloads.filter {
            it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                it.download.downloadStatus == DownloadStatus.PROBING ||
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
        // Header brand bar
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
                            color = TextPrimary
                        )
                        Text(
                            text = "DL",
                            style = MaterialTheme.typography.headlineMedium,
                            color = CyanPrimary
                        )
                    }
                    Text(
                        text = "${settings.boostProfile.label} • ${settings.defaultThreads}-Thread Engine",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                StatusPill(
                    label = if (networkStatus.isConnected) networkStatus.transportLabel else "Offline",
                    accentColor = if (networkStatus.isConnected) EmeraldSuccess else TextMuted,
                    icon = Icons.Rounded.Wifi
                )
            }
        }

        // Flagship Glass Hero Banner
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                accentBorderColor = CyanPrimary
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
                    // Atmospheric left-to-right scrim for crisp readability
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        ObsidianBase.copy(alpha = 0.90f),
                                        ObsidianBase.copy(alpha = 0.56f),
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
                            accentColor = if (settings.adShieldEnabled) CyanPrimary else TextMuted,
                            icon = Icons.Rounded.Shield
                        )
                        Column {
                            val (speedNum, speedUnit) = FormatUtils.formatSpeedNumber(aggregateSpeedBps)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = speedNum,
                                    style = MaterialTheme.typography.displaySmall,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = speedUnit,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyanPrimary,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                            Text(
                                text = if (activeDownloads.isNotEmpty()) {
                                    "${activeDownloads.size} active multi-thread transfer(s)"
                                } else {
                                    "Ready for 16-thread turbo downloads"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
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
                    accent = CyanPrimary,
                    icon = Icons.Rounded.Download,
                    onClick = onOpenDownloadsTab,
                    modifier = Modifier.weight(1f)
                )
                QuickStatCard(
                    label = "Done",
                    value = "$completedCount",
                    accent = EmeraldSuccess,
                    icon = Icons.Rounded.CheckCircle,
                    onClick = onOpenDownloadsTab,
                    modifier = Modifier.weight(1f)
                )
                QuickStatCard(
                    label = "Threads",
                    value = "${settings.defaultThreads}x",
                    accent = VioletSecondary,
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
                            .background(CyanPrimary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = null,
                            tint = CyanPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Direct Turbo Download",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Paste any video or file URL to accelerate",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CyanPrimary
                    ) {
                        Text(
                            text = "Add URL",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextOnAccent,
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
                            tint = CyanPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Add Site", color = CyanPrimary)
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
                        tint = VioletSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Open Inbuilt Smart Browser",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Browse any website with Ad Shield & video sniffer",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = TextSecondary,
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
                            Text("View All", color = CyanPrimary)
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
private fun QuickStatCard(
    label: String,
    value: String,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        onClick = onClick
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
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
    val accent = when (bookmark.accentKey) {
        "violet" -> VioletSecondary
        "emerald" -> EmeraldSuccess
        else -> CyanPrimary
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
                            tint = TextMuted,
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
                color = TextPrimary,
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
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassFillStrong,
        title = { Text("Add Website Bookmark", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Site Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPrimary,
                        unfocusedBorderColor = GlassBorderTop,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL or Domain") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPrimary,
                        unfocusedBorderColor = GlassBorderTop,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, url) },
                enabled = url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPrimary,
                    contentColor = TextOnAccent,
                    disabledContainerColor = ObsidianElevated
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
