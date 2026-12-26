package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadWithSegments
import com.example.data.model.DownloadStatus
import com.example.engine.FormatUtils
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletSecondary

@Composable
fun DownloadCard(
    item: DownloadWithSegments,
    onCardClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entity = item.download
    val status = entity.downloadStatus
    val isActive = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.PROBING
    val isCompleted = status == DownloadStatus.COMPLETED
    val isFailed = status == DownloadStatus.FAILED

    val accent = when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.PROBING -> CyanPrimary
        DownloadStatus.COMPLETED -> EmeraldSuccess
        DownloadStatus.PAUSED -> AmberWarning
        DownloadStatus.QUEUED -> VioletSecondary
        DownloadStatus.FAILED -> CoralError
    }

    val fileIcon = resolveFileIcon(entity.mimeType, entity.fileName)
    val ext = FormatUtils.fileExtension(entity.fileName).ifBlank { "FILE" }
    val percentText = if (entity.totalBytes > 0L) {
        "${(entity.progressFraction * 100f).toInt()}%"
    } else if (isCompleted) {
        "100%"
    } else {
        "..."
    }

    val sizeLine = buildString {
        append(FormatUtils.formatBytes(entity.downloadedBytes))
        if (entity.totalBytes > 0L && !isCompleted) {
            append(" / ")
            append(FormatUtils.formatBytes(entity.totalBytes))
        }
    }

    val eta = if (isActive && entity.totalBytes > 0L) {
        FormatUtils.formatEta(entity.totalBytes - entity.downloadedBytes, entity.speedBytesPerSec)
    } else {
        "--"
    }

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("download_item_card_${entity.id}"),
        accentBorderColor = if (isActive) CyanPrimary else null,
        onClick = onCardClick
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = fileIcon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entity.fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = accent.copy(alpha = 0.14f),
                            border = BorderStroke(0.5.dp, accent.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = ext,
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                        if (entity.threadCount > 1 && entity.supportsRanges) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "${entity.threadCount}T",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanPrimary
                                )
                            }
                        }
                        if (isCompleted && entity.securityVerdict != com.example.engine.SecurityVerdict.UNSCANNED) {
                            val secColor = when (entity.securityVerdict) {
                                com.example.engine.SecurityVerdict.CLEAN -> EmeraldSuccess
                                com.example.engine.SecurityVerdict.CAUTION -> AmberWarning
                                com.example.engine.SecurityVerdict.DANGEROUS -> CoralError
                                else -> CyanPrimary
                            }
                            val secLabel = when (entity.securityVerdict) {
                                com.example.engine.SecurityVerdict.CLEAN -> "SAFE"
                                com.example.engine.SecurityVerdict.CAUTION -> "CAUTION"
                                com.example.engine.SecurityVerdict.DANGEROUS -> "RISK"
                                com.example.engine.SecurityVerdict.SCANNING -> "SCAN"
                                else -> ""
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = secColor.copy(alpha = 0.16f),
                                border = BorderStroke(0.5.dp, secColor.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = secLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = secColor,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = FormatUtils.formatHost(entity.url),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = percentText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }

            Spacer(Modifier.height(12.dp))

            SegmentMapBar(
                segments = item.segments,
                overallProgress = entity.progressFraction,
                isCompleted = isCompleted,
                height = 7.dp
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isCompleted) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldSuccess,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Completed • $sizeLine",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldSuccess
                            )
                        } else if (isFailed) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = CoralError,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = entity.errorMessage.ifBlank { "Download failed" },
                                style = MaterialTheme.typography.labelMedium,
                                color = CoralError,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = when (status) {
                                    DownloadStatus.PROBING -> "Probing server..."
                                    DownloadStatus.QUEUED -> "Queued • $sizeLine"
                                    DownloadStatus.PAUSED -> "Paused • $sizeLine"
                                    else -> "${FormatUtils.formatSpeed(entity.speedBytesPerSec)} • ETA $eta"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) CyanPrimary else TextSecondary
                            )
                        }
                    }
                    if (isActive) {
                        Text(
                            text = sizeLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }

                // Actions with guaranteed 48.dp touch targets
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        isCompleted -> {
                            IconButton(
                                onClick = onOpen,
                                modifier = Modifier.testTag("open_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInNew,
                                    contentDescription = "Open file",
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = onShare,
                                modifier = Modifier.testTag("share_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = "Share file",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        isActive || status == DownloadStatus.QUEUED -> {
                            IconButton(
                                onClick = onPause,
                                modifier = Modifier.testTag("pause_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Pause,
                                    contentDescription = "Pause download",
                                    tint = AmberWarning,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        isFailed -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.testTag("retry_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = "Retry download",
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                        else -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.testTag("resume_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = "Resume download",
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_download_${entity.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete download",
                            tint = TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

fun resolveFileIcon(mimeType: String, fileName: String): ImageVector {
    val ext = FormatUtils.fileExtension(fileName).lowercase()
    return when {
        mimeType.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "avi", "mov", "m3u8") ->
            Icons.Outlined.Movie
        mimeType.startsWith("audio/") || ext in setOf("mp3", "m4a", "flac", "aac", "wav", "ogg") ->
            Icons.Outlined.AudioFile
        ext in setOf("zip", "rar", "7z", "tar", "gz", "iso") ->
            Icons.Outlined.FolderZip
        ext in setOf("pdf", "epub", "txt", "doc", "docx") ->
            Icons.Outlined.Description
        else -> Icons.Outlined.InsertDriveFile
    }
}
