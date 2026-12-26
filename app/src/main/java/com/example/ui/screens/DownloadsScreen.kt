package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.DownloadWithSegments
import com.example.data.model.DownloadFilter
import com.example.data.model.DownloadStatus
import com.example.engine.FormatUtils
import com.example.ui.components.DownloadCard
import com.example.ui.components.GlassCard
import com.example.ui.components.SpeedSparkline
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.GlassBorderTop
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
    onShareFile: (DownloadWithSegments) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    contentPadding: PaddingValues
) {
    val activeCount = remember(downloads) {
        downloads.count {
            it.download.downloadStatus == DownloadStatus.DOWNLOADING ||
                it.download.downloadStatus == DownloadStatus.PROBING
        }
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
                    it.download.downloadStatus == DownloadStatus.QUEUED
            }
            DownloadFilter.PAUSED -> downloads.filter {
                it.download.downloadStatus == DownloadStatus.PAUSED ||
                    it.download.downloadStatus == DownloadStatus.FAILED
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
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "${downloads.size} total • $activeCount running",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                if (activeCount > 0) {
                    IconButton(
                        onClick = onPauseAll,
                        modifier = Modifier.testTag("pause_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PauseCircle,
                            contentDescription = "Pause all",
                            tint = AmberWarning
                        )
                    }
                }
                if (completedCount > 0) {
                    IconButton(
                        onClick = onClearCompleted,
                        modifier = Modifier.testTag("clear_completed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = "Clear completed",
                            tint = TextSecondary
                        )
                    }
                }
                IconButton(
                    onClick = onOpenNewDownload,
                    modifier = Modifier.testTag("downloads_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "New download",
                        tint = CyanPrimary
                    )
                }
            }
        }

        // Real-Time Throughput Sparkline Card
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorderColor = if (activeCount > 0) CyanPrimary else null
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
                                color = TextMuted
                            )
                            Spacer(Modifier.height(2.dp))
                            val (num, unit) = FormatUtils.formatSpeedNumber(aggregateSpeedBps)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = num,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = unit,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyanPrimary,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                                if (peakSpeedBps > 0L) {
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "Peak ${FormatUtils.formatSpeed(peakSpeedBps)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        modifier = Modifier.padding(bottom = 5.dp)
                                    )
                                }
                            }
                        }
                        StatusPill(
                            label = "${defaultThreads}T BOOST",
                            accentColor = CyanPrimary,
                            icon = Icons.Rounded.Bolt
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SpeedSparkline(
                        samples = speedHistory,
                        height = 68.dp
                    )
                    if (stabilityPercent >= 0 || autoRecoveriesCount > 0) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (stabilityPercent >= 0) {
                                val stabColor = when {
                                    stabilityPercent >= 75 -> com.example.ui.theme.EmeraldSuccess
                                    stabilityPercent >= 45 -> AmberWarning
                                    else -> com.example.ui.theme.CoralError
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
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Filter Chips
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadFilter.entries.forEach { filter ->
                    val selected = filter == selectedFilter
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectFilter(filter) },
                        label = {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPrimary.copy(alpha = 0.20f),
                            selectedLabelColor = CyanPrimary,
                            containerColor = ObsidianElevated.copy(alpha = 0.8f),
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (selected) CyanPrimary else GlassBorderTop
                        ),
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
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
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Paste a direct URL or grab videos straight from the inbuilt browser with up to 16 parallel threads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = onOpenNewDownload,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanPrimary,
                                contentColor = TextOnAccent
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
                    onShare = { onShareFile(item) },
                    onDelete = { onDeleteDownload(item.download.id) }
                )
            }
        }
    }
}
