package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.SniffedMedia
import com.example.engine.FormatUtils
import com.example.engine.HlsQualityVariant
import com.example.engine.HlsStreamDownloader
import com.example.ui.theme.AeroTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SniffedMediaSheet(
    items: List<SniffedMedia>,
    onDismiss: () -> Unit,
    onSelectMedia: (SniffedMedia) -> Unit,
    onStreamInCinema: (SniffedMedia) -> Unit,
    onClearAll: () -> Unit
) {
    val palette = AeroTheme.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Radar,
                    contentDescription = null,
                    tint = palette.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Detected Media (${items.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (items.isNotEmpty()) {
                    IconButton(
                        onClick = onClearAll,
                        modifier = Modifier.testTag("clear_sniffed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = "Clear detected media",
                            tint = palette.textSecondary
                        )
                    }
                }
            }

            Text(
                text = "Stream ad-free in Aero Cinema or download with multi-threading & HLS quality picking.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )

            Spacer(Modifier.height(14.dp))

            if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Play a video or tap a download link in the browser to capture it here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textMuted
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = { it.url }) { media ->
                        val isVideo = media.mimeType.startsWith("video/") ||
                            HlsStreamDownloader.isHlsUrl(media.url, media.mimeType) ||
                            media.extension.equals("MPD", ignoreCase = true)
                        val isHls = HlsStreamDownloader.isHlsUrl(media.url, media.mimeType)

                        var variantsExpanded by remember(media.url) { mutableStateOf(false) }
                        var loadingVariants by remember(media.url) { mutableStateOf(false) }
                        var variants by remember(media.url) { mutableStateOf<List<HlsQualityVariant>>(emptyList()) }
                        var selectedVariantUrl by remember(media.url) { mutableStateOf<String?>(null) }

                        val effectiveMedia = remember(media, selectedVariantUrl) {
                            if (selectedVariantUrl != null) {
                                media.copy(url = selectedVariantUrl!!)
                            } else {
                                media
                            }
                        }

                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = palette.elevated,
                            accentBorderColor = if (isHls) palette.primary else null
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                (if (isHls) palette.primary else palette.secondary).copy(alpha = 0.16f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isHls) "HLS" else media.extension.take(4),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (isHls) palette.primary else palette.secondary
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = media.fileName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = FormatUtils.formatHost(media.url),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isHls) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = palette.primary.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.35f)),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    variantsExpanded = !variantsExpanded
                                                    if (variantsExpanded && variants.isEmpty() && !loadingVariants) {
                                                        loadingVariants = true
                                                        scope.launch {
                                                            variants = HlsStreamDownloader.fetchQualityVariants(
                                                                url = media.url,
                                                                referer = media.referer,
                                                                origin = media.origin,
                                                                cookies = media.cookies,
                                                                userAgent = media.userAgent
                                                            )
                                                            loadingVariants = false
                                                        }
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = variants.firstOrNull { it.url == selectedVariantUrl }?.label?.substringBefore(' ')
                                                        ?: "Quality",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = palette.primary
                                                )
                                                Icon(
                                                    imageVector = Icons.Rounded.ExpandMore,
                                                    contentDescription = "Select HLS quality",
                                                    tint = palette.primary,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Expandable HLS Quality Picker
                                AnimatedVisibility(visible = isHls && variantsExpanded) {
                                    if (loadingVariants) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = palette.primary,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                "Scanning #EXT-X-STREAM-INF qualities…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.textSecondary
                                            )
                                        }
                                    } else if (variants.isEmpty()) {
                                        Text(
                                            "Single-bitrate media playlist (Auto)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textMuted
                                        )
                                    } else {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            val autoSelected = selectedVariantUrl == null
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (autoSelected) palette.primary else palette.surface,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (autoSelected) palette.primary else palette.glassBorderTop
                                                ),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { selectedVariantUrl = null }
                                            ) {
                                                Text(
                                                    text = "Auto (Best)",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = if (autoSelected) palette.onAccent else palette.textPrimary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                            variants.forEach { variant ->
                                                val chosen = selectedVariantUrl == variant.url
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = if (chosen) palette.primary else palette.surface,
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (chosen) palette.primary else palette.glassBorderTop
                                                    ),
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .clickable { selectedVariantUrl = variant.url }
                                                ) {
                                                    Text(
                                                        text = variant.label,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = if (chosen) palette.onAccent else palette.textPrimary,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isVideo) {
                                        Button(
                                            onClick = { onStreamInCinema(effectiveMedia) },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.primary,
                                                contentColor = palette.onAccent
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(42.dp)
                                                .testTag("stream_in_cinema_button")
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                "Stream Ad-Free in Cinema",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { onSelectMedia(effectiveMedia) },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.55f)),
                                        modifier = Modifier
                                            .then(if (isVideo) Modifier else Modifier.fillMaxWidth())
                                            .height(42.dp)
                                    ) {
                                        Icon(Icons.Rounded.Download, null, tint = palette.primary, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Download", color = palette.primary, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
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
