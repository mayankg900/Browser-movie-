package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.cinema.CinemaLibraryStore
import com.example.data.local.DownloadWithSegments
import com.example.data.model.DownloadFilter
import com.example.data.model.DownloadStatus
import com.example.engine.FormatUtils
import com.example.ui.components.DownloadCard
import com.example.ui.components.GlassCard
import com.example.ui.components.SpeedSparkline
import com.example.ui.components.StatusPill
import com.example.ui.theme.AeroTheme

@Composable
fun DownloadsScreen(
    downloads: List<DownloadWithSegments>,
    selectedFilter: DownloadFilter,
    aggregateSpeedBps: Long,
    peakSpeedBps: Long,
    stabilityPercent: Int,
    autoRecoveriesCount: Int,
    speedHistory: List<Long>,
    defaultThreads: Int,
    onSelectFilter: (DownloadFilter) -> Unit,
    onOpenNewDownload: () -> Unit,
    onPauseAll: () -> Unit,
    onClearCompleted: () -> Unit,
    onDownloadClick: (Long) -> Unit,
    onPauseDownload: (Long) -> Unit,
    onResumeDownload: (Long) -> Unit,
    onOpenFile: (DownloadWithSegments) -> Unit,
    onPlayInCinema: (DownloadWithSegments) -> Unit,
    onShareFile: (DownloadWithSegments) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    onQuarantineDownload: (Long) -> Unit = {},
    contentPadding: PaddingValues
) {
    val palette = AeroTheme.palette
    val activeRunning = remember(downloads) {
        downloads.filter {
            it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                it.download.downloadStatus == DownloadStatus.PROBING ||
                it.download.downloadStatus == DownloadStatus.MERGING ||
                it.download.downloadStatus == DownloadStatus.SCANNING ||
                it.download.downloadStatus == DownloadStatus.EXPORTING
        }
    }
    val activeCount = activeRunning.size
    val liveThreadCount = remember(activeRunning, defaultThreads) {
        activeRunning
            .filter {
                it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                    it.download.downloadStatus == DownloadStatus.PROBING
            }
            .maxOfOrNull { it.download.threadCount }
            ?.takeIf { it > 0 } ?: defaultThreads
    }
    val completedCount = remember(downloads) {
        downloads.count { it.download.downloadStatus == DownloadStatus.COMPLETED }
    }
    val filtered = remember(downloads, selectedFilter) {
        when (selectedFilter) {
            DownloadFilter.ALL -> downloads
            DownloadFilter.ACTIVE -> downloads.filter {
                it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                    it.download.downloadStatus == DownloadStatus.PROBING ||
                    it.download.downloadStatus == DownloadStatus.MERGING ||
                    it.download.downloadStatus == DownloadStatus.SCANNING ||
                    it.download.downloadStatus == DownloadStatus.EXPORTING ||
                    it.download.downloadStatus == DownloadStatus.QUEUED
            }
            DownloadFilter.VIDEOS -> downloads.filter {
                CinemaLibraryStore.isPlayableVideoFileName(it.download.fileName, it.download.mimeType)
            }
            DownloadFilter.COMPLETED -> downloads.filter {
                it.download.downloadStatus == DownloadStatus.COMPLETED
            }
        }
    }

    val emptyPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_downloads_1798297146858)
    } else null

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("downloads_screen_list"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 10.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${downloads.size} total • $activeCount running",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                if (activeCount > 0) {
                    IconButton(
                        onClick = onPauseAll,
                        modifier = Modifier.testTag("pause_all_button")
                    ) {
                        Icon(Icons.Outlined.PauseCircle, contentDescription = "Pause all", tint = palette.warning)
                    }
                }
                if (completedCount > 0) {
                    IconButton(
                        onClick = onClearCompleted,
                        modifier = Modifier.testTag("clear_completed_button")
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear completed", tint = palette.textSecondary)
                    }
                }
                IconButton(
                    onClick = onOpenNewDownload,
                    modifier = Modifier.testTag("downloads_add_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "New download", tint = palette.primary)
                }
            }
        }

        // Throughput Sparkline Card
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorderColor = if (activeCount > 0) palette.primary else null
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LIVE THROUGHPUT",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted
                            )
                            Spacer(Modifier.height(2.dp))
                            val (num, unit) = FormatUtils.formatSpeedNumber(aggregateSpeedBps)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = num,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = palette.textPrimary
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = unit,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.primary,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                                if (peakSpeedBps > 0L) {
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "Peak ${FormatUtils.formatSpeed(peakSpeedBps)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted,
                                        modifier = Modifier.padding(bottom = 5.dp)
                                    )
                                }
                            }
                        }
                        StatusPill(
                            label = "${liveThreadCount}T BOOST",
                            accentColor = palette.primary,
                            icon = Icons.Rounded.Bolt
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SpeedSparkline(samples = speedHistory, height = 68.dp)
                    if (stabilityPercent >= 0 || autoRecoveriesCount > 0) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (stabilityPercent >= 0) {
                                val stabColor = when {
                                    stabilityPercent >= 75 -> palette.success
                                    stabilityPercent >= 45 -> palette.warning
                                    else -> palette.error
                                }
                                Text(
                                    text = "$stabilityPercent% STABLE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = stabColor
                                )
                            }
                            if (autoRecoveriesCount > 0) {
                                Text(
                                    text = "$autoRecoveriesCount stall socket(s) recovered",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Segmented Glass Filter Chips (All, Active, Videos, Completed)
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                containerColor = palette.glassFillStrong
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DownloadFilter.entries.forEach { filter ->
                        val selected = filter == selectedFilter
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) palette.primary else Color.Transparent
                                )
                                .clickable { onSelectFilter(filter) }
                                .testTag("filter_chip_${filter.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) palette.onAccent else palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AsyncImage(
                            model = R.drawable.img_empty_downloads_1798297146858,
                            contentDescription = "No downloads yet",
                            placeholder = emptyPainter,
                            error = emptyPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(180.dp)
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(18.dp))
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = if (selectedFilter == DownloadFilter.ALL) {
                                "Queue is empty"
                            } else {
                                "No ${selectedFilter.label.lowercase()} downloads"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Paste a direct URL, .m3u8 HLS playlist, or grab videos from the browser with up to 16 parallel threads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = onOpenNewDownload,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primary,
                                contentColor = palette.onAccent
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("empty_add_download_button")
                        ) {
                            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Add Download URL",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        } else {
            items(filtered, key = { it.download.id }) { item ->
                DownloadCard(
                    item = item,
                    onCardClick = { onDownloadClick(item.download.id) },
                    onPause = { onPauseDownload(item.download.id) },
                    onResume = { onResumeDownload(item.download.id) },
                    onOpen = { onOpenFile(item) },
                    onPlayInCinema = { onPlayInCinema(item) },
                    onShare = { onShareFile(item) },
                    onDelete = { onDeleteDownload(item.download.id) },
                    onQuarantine = { onQuarantineDownload(item.download.id) }
                )
            }
        }
    }
}
