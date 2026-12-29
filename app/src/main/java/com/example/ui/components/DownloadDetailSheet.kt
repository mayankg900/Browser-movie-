package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.cinema.CinemaLibraryStore
import com.example.cinema.VideoThumbnailCache
import com.example.data.local.DownloadWithSegments
import com.example.data.model.DownloadStatus
import com.example.data.model.SegmentStatus
import com.example.engine.FormatUtils
import com.example.engine.HlsStreamDownloader
import com.example.engine.SecurityVerdict
import com.example.ui.theme.AeroTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadDetailSheet(
    item: DownloadWithSegments,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRescan: () -> Unit,
    onFullSha256: () -> Unit = {},
    onQuarantine: () -> Unit = {},
    onDelete: () -> Unit = {},
    onVerifyVirusTotal: (sha256: String) -> Unit,
    onPlayInCinema: (() -> Unit)? = null
) {
    val palette = AeroTheme.palette
    val context = LocalContext.current
    val entity = item.download
    val status = entity.downloadStatus
    val isPostPhase = status == DownloadStatus.MERGING ||
        status == DownloadStatus.SCANNING ||
        status == DownloadStatus.EXPORTING
    val isBlockedThreat = entity.isQuarantined || entity.securityVerdict == SecurityVerdict.DANGEROUS
    val sortedSegments = item.segments.sortedBy { it.segmentIndex }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val isVideo = CinemaLibraryStore.isPlayableVideoFileName(entity.fileName, entity.mimeType)
    val isHls = HlsStreamDownloader.isHlsUrl(entity.url, entity.mimeType)

    val thumbSource = if (status == DownloadStatus.COMPLETED && isVideo && !isBlockedThreat) {
        entity.mediaStoreUri.ifBlank { entity.savePath }
    } else ""
    var thumbBitmap by remember(thumbSource) {
        mutableStateOf<Bitmap?>(if (thumbSource.isNotBlank()) VideoThumbnailCache.peekThumbnail(thumbSource) else null)
    }
    var resolutionPill by remember(thumbSource) {
        mutableStateOf(if (thumbSource.isNotBlank()) VideoThumbnailCache.peekResolution(thumbSource) else "")
    }
    LaunchedEffect(thumbSource) {
        if (thumbSource.isNotBlank()) {
            val meta = VideoThumbnailCache.load(context, thumbSource)
            if (meta.thumbnail != null) thumbBitmap = meta.thumbnail
            if (meta.resolutionLabel.isNotBlank()) resolutionPill = meta.resolutionLabel
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.glassFillStrong,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            if (thumbBitmap != null && !thumbBitmap!!.isRecycled) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 7f)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onPlayInCinema?.invoke() }
                ) {
                    Image(
                        bitmap = thumbBitmap!!.asImageBitmap(),
                        contentDescription = entity.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                    )
                    Icon(
                        imageVector = Icons.Rounded.PlayCircle,
                        contentDescription = "Play in Cinema",
                        tint = Color.White,
                        modifier = Modifier
                            .size(46.dp)
                            .align(Alignment.Center)
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(label = if (isHls) "HLS" else FormatUtils.fileExtension(entity.fileName).ifBlank { "VIDEO" })
                        if (resolutionPill.isNotBlank()) {
                            StatusPill(label = resolutionPill, accentColor = palette.secondary)
                        }
                        if (entity.securityVerdict == SecurityVerdict.CLEAN) {
                            StatusPill(label = "Verified Clean", accentColor = palette.success, icon = Icons.Rounded.VerifiedUser)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Text(
                text = entity.fileName,
                style = MaterialTheme.typography.titleLarge,
                color = palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = entity.url,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = if (isPostPhase) "PHASE" else "LIVE SPEED",
                    value = if (isPostPhase) status.name else FormatUtils.formatSpeed(entity.speedBytesPerSec),
                    color = palette.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "PEAK",
                    value = FormatUtils.formatSpeed(entity.peakSpeedBytesPerSec),
                    color = palette.success,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "THREADS",
                    value = if (isHls) "${entity.threadCount}x HLS" else if (entity.supportsRanges) "${entity.threadCount}x Range" else "1x Stream",
                    color = palette.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            if (status == DownloadStatus.COMPLETED || status == DownloadStatus.SCANNING) {
                Spacer(Modifier.height(14.dp))
                val verdict = entity.securityVerdict
                val secColor = when {
                    entity.isQuarantined -> palette.error
                    verdict == SecurityVerdict.CLEAN -> palette.success
                    verdict == SecurityVerdict.CAUTION -> palette.warning
                    verdict == SecurityVerdict.DANGEROUS -> palette.error
                    else -> palette.primary
                }
                val secIcon = when {
                    entity.isQuarantined || verdict == SecurityVerdict.DANGEROUS -> Icons.Rounded.GppBad
                    verdict == SecurityVerdict.CAUTION -> Icons.Rounded.GppMaybe
                    else -> Icons.Rounded.VerifiedUser
                }
                val secTitle = when {
                    entity.isQuarantined -> "Quarantined (Blocked)"
                    entity.securityScore >= 0 -> "${verdict.label} (${entity.securityScore}/100)"
                    else -> verdict.label
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = secColor.copy(alpha = 0.09f),
                    border = BorderStroke(1.dp, secColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(secIcon, null, tint = secColor, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Checkpost: $secTitle",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = secColor
                                )
                                Text(
                                    text = entity.securitySummary.ifBlank { "On-device heuristic & integrity checkpost (:scanner)" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (entity.findingsList.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            entity.findingsList.take(4).forEach { finding ->
                                Text(
                                    text = "• $finding",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textPrimary.copy(alpha = 0.85f)
                                )
                            }
                        }

                        if (entity.sha256Hash.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.elevated.copy(alpha = 0.7f))
                                    .clickable { clipboard.setText(AnnotatedString(entity.sha256Hash)) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${if (entity.isSampledHash) "Sampled" else "Full"} SHA-256: ${entity.sha256Hash.take(14)}…${entity.sha256Hash.takeLast(8)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy SHA-256",
                                    tint = palette.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = onRescan,
                                modifier = Modifier.testTag("rescan_file_button")
                            ) {
                                Icon(Icons.Outlined.Refresh, null, tint = palette.primary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Re-Scan", color = palette.primary, style = MaterialTheme.typography.labelMedium)
                            }
                            if (entity.isSampledHash) {
                                TextButton(
                                    onClick = onFullSha256,
                                    modifier = Modifier.testTag("full_sha256_button")
                                ) {
                                    Text("Full SHA-256", color = palette.warning, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (entity.sha256Hash.isNotBlank() && !entity.isSampledHash) {
                                TextButton(
                                    onClick = { onVerifyVirusTotal(entity.sha256Hash) },
                                    modifier = Modifier.testTag("virustotal_check_button")
                                ) {
                                    Icon(Icons.Rounded.OpenInNew, null, tint = palette.secondary, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("VirusTotal", color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            SegmentMapBar(
                segments = sortedSegments,
                overallProgress = if (isPostPhase && entity.phaseProgress >= 0) {
                    (entity.phaseProgress / 100f).coerceIn(0f, 1f)
                } else {
                    entity.progressFraction
                },
                isCompleted = status == DownloadStatus.COMPLETED,
                height = 10.dp
            )

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = palette.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Thread Map (${sortedSegments.size} segments)",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary
                )
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 150.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sortedSegments, key = { it.segmentIndex }) { seg ->
                    val segColor = when (seg.segmentStatus) {
                        SegmentStatus.DONE -> palette.success
                        SegmentStatus.ACTIVE -> palette.primary
                        SegmentStatus.ERROR -> palette.error
                        SegmentStatus.PENDING -> palette.secondary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.elevated.copy(alpha = 0.7f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "T${seg.segmentIndex + 1}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = segColor,
                            modifier = Modifier.width(34.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            LinearProgressIndicator(
                                progress = { seg.progressFraction },
                                color = segColor,
                                trackColor = palette.textMuted.copy(alpha = 0.2f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${(seg.progressFraction * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = segColor
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (status == DownloadStatus.COMPLETED && isBlockedThreat) {
                    if (!entity.isQuarantined) {
                        Button(
                            onClick = onQuarantine,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.warning,
                                contentColor = palette.onAccent
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_quarantine_button")
                        ) {
                            Icon(Icons.Rounded.GppBad, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Quarantine", fontWeight = FontWeight.Bold)
                        }
                    }
                    Button(
                        onClick = {
                            onDelete()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.error,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("detail_delete_threat_button")
                    ) {
                        Text("Delete File", fontWeight = FontWeight.Bold)
                    }
                } else if (status == DownloadStatus.COMPLETED && isVideo && onPlayInCinema != null) {
                    Button(
                        onClick = onPlayInCinema,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .weight(1.2f)
                            .height(48.dp)
                            .testTag("detail_play_cinema_button")
                    ) {
                        Icon(Icons.Rounded.PlayCircle, null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play in Cinema", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpen,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(0.8f)
                            .height(48.dp)
                            .testTag("detail_open_with_button")
                    ) {
                        Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open", maxLines = 1)
                    }
                } else if (status == DownloadStatus.COMPLETED) {
                    Button(
                        onClick = onOpen,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open File")
                    }
                    OutlinedButton(
                        onClick = onShare,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                } else if (isPostPhase) {
                    Button(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = palette.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(entity.phaseMessage.ifBlank { "Finalizing…" })
                    }
                } else if (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.PROBING) {
                    Button(
                        onClick = onPause,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.warning,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Pause, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pause All Threads")
                    }
                } else {
                    Button(
                        onClick = onResume,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume Transfer")
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val palette = AeroTheme.palette
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.elevated.copy(alpha = 0.8f))
            .padding(10.dp)
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = color,
                maxLines = 1
            )
        }
    }
}
