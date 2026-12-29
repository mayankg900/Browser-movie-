package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.cinema.CinemaLibraryStore
import com.example.cinema.VideoThumbnailCache
import com.example.data.local.DownloadWithSegments
import com.example.data.model.DownloadStatus
import com.example.engine.FormatUtils
import com.example.engine.HlsStreamDownloader
import com.example.engine.SecurityVerdict
import com.example.ui.theme.AeroTheme

@Composable
fun DownloadCard(
    item: DownloadWithSegments,
    onCardClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onPlayInCinema: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = AeroTheme.palette
    val context = LocalContext.current
    val entity = item.download
    val status = entity.downloadStatus
    val isActive = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.PROBING
    val isCompleted = status == DownloadStatus.COMPLETED
    val isFailed = status == DownloadStatus.FAILED
    val isVideo = CinemaLibraryStore.isPlayableVideoFileName(entity.fileName, entity.mimeType)
    val isHls = HlsStreamDownloader.isHlsUrl(entity.url, entity.mimeType)

    val thumbSource = if (isCompleted && isVideo) {
        entity.mediaStoreUri.ifBlank { entity.savePath }
    } else ""

    var thumbBitmap by remember(thumbSource) {
        mutableStateOf<Bitmap?>(if (thumbSource.isNotBlank()) VideoThumbnailCache.peekThumbnail(thumbSource) else null)
    }
    var resolutionPill by remember(thumbSource) {
        mutableStateOf(if (thumbSource.isNotBlank()) VideoThumbnailCache.peekResolution(thumbSource) else "")
    }

    LaunchedEffect(thumbSource) {
        if (thumbSource.isNotBlank() && (thumbBitmap == null || resolutionPill.isBlank())) {
            val meta = VideoThumbnailCache.load(context, thumbSource)
            if (meta.thumbnail != null) thumbBitmap = meta.thumbnail
            if (meta.resolutionLabel.isNotBlank()) resolutionPill = meta.resolutionLabel
        }
    }

    val accent = when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.PROBING -> palette.primary
        DownloadStatus.COMPLETED -> palette.success
        DownloadStatus.PAUSED -> palette.warning
        DownloadStatus.QUEUED -> palette.secondary
        DownloadStatus.FAILED -> palette.error
    }

    val fileIcon = resolveFileIcon(entity.mimeType, entity.fileName)
    val extLabel = when {
        isHls && !isCompleted -> "HLS"
        FormatUtils.fileExtension(entity.fileName).isNotBlank() -> FormatUtils.fileExtension(entity.fileName)
        else -> "FILE"
    }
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
        accentBorderColor = if (isActive) palette.primary else null,
        onClick = onCardClick
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Async cached video thumbnail or file icon box
                Box(
                    modifier = Modifier
                        .size(width = if (thumbBitmap != null) 66.dp else 44.dp, height = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbBitmap != null && !thumbBitmap!!.isRecycled) {
                        Image(
                            bitmap = thumbBitmap!!.asImageBitmap(),
                            contentDescription = entity.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircle,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = fileIcon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entity.fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        PillTag(label = extLabel, color = if (isHls) palette.primary else accent)
                        if (resolutionPill.isNotBlank()) {
                            PillTag(label = resolutionPill, color = palette.secondary)
                        }
                        if (entity.threadCount > 1 && entity.supportsRanges) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = palette.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "${entity.threadCount}T",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.primary
                                )
                            }
                        }
                        if (isCompleted && entity.securityVerdict != SecurityVerdict.UNSCANNED) {
                            val secColor = when (entity.securityVerdict) {
                                SecurityVerdict.CLEAN -> palette.success
                                SecurityVerdict.CAUTION -> palette.warning
                                SecurityVerdict.DANGEROUS -> palette.error
                                else -> palette.primary
                            }
                            val secLabel = when (entity.securityVerdict) {
                                SecurityVerdict.CLEAN -> "Verified Safe"
                                SecurityVerdict.CAUTION -> "Caution"
                                SecurityVerdict.DANGEROUS -> "Risk"
                                SecurityVerdict.SCANNING -> "Scanning"
                                else -> ""
                            }
                            if (secLabel.isNotBlank()) {
                                PillTag(
                                    label = secLabel,
                                    color = secColor,
                                    leadingIcon = if (entity.securityVerdict == SecurityVerdict.CLEAN) Icons.Rounded.VerifiedUser else null
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = percentText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }

            Spacer(Modifier.height(11.dp))

            SegmentMapBar(
                segments = item.segments,
                overallProgress = entity.progressFraction,
                isCompleted = isCompleted,
                height = 7.dp
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isCompleted) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = palette.success,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Completed • $sizeLine",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.success,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (isFailed) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = palette.error,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = entity.errorMessage.ifBlank { "Download failed" },
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = when (status) {
                                    DownloadStatus.PROBING -> if (isHls) "Parsing HLS..." else "Probing server..."
                                    DownloadStatus.QUEUED -> "Queued • $sizeLine"
                                    DownloadStatus.PAUSED -> "Paused • $sizeLine"
                                    else -> "${FormatUtils.formatSpeed(entity.speedBytesPerSec)} • ETA $eta"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) palette.primary else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (isActive) {
                        Text(
                            text = sizeLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        isCompleted && isVideo && onPlayInCinema != null -> {
                            IconButton(
                                onClick = onPlayInCinema,
                                modifier = Modifier.testTag("play_cinema_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayCircle,
                                    contentDescription = "Play in Cinema",
                                    tint = palette.primary,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                            IconButton(
                                onClick = onShare,
                                modifier = Modifier.testTag("share_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = "Share file",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        isCompleted -> {
                            IconButton(
                                onClick = onOpen,
                                modifier = Modifier.testTag("open_download_${entity.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInNew,
                                    contentDescription = "Open file",
                                    tint = palette.primary,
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
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(19.dp)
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
                                    tint = palette.warning,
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
                                    tint = palette.primary,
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
                                    tint = palette.primary,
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
                            tint = palette.textMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PillTag(
    label: String,
    color: Color,
    leadingIcon: ImageVector? = null
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = color, modifier = Modifier.size(10.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = color,
                maxLines = 1
            )
        }
    }
}

fun resolveFileIcon(mimeType: String, fileName: String): ImageVector {
    val ext = FormatUtils.fileExtension(fileName).lowercase()
    return when {
        mimeType.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "avi", "mov", "m3u8", "ts") ->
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
