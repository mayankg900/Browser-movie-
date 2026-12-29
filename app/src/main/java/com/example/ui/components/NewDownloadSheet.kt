package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.PendingDownloadRequest
import com.example.engine.FormatUtils
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.GlassBorderTop
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewDownloadSheet(
    initialRequest: PendingDownloadRequest?,
    defaultThreads: Int,
    defaultStorageMode: com.example.data.model.StorageMode = com.example.data.model.StorageMode.INTERNAL_DOWNLOADS,
    defaultCustomTreeUri: String = "",
    onPickCustomFolder: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onStartDownload: (request: PendingDownloadRequest, threads: Int) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current

    var url by remember(initialRequest) { mutableStateOf(initialRequest?.url.orEmpty()) }
    var fileName by remember(initialRequest) {
        mutableStateOf(
            initialRequest?.suggestedFileName?.ifBlank {
                if (initialRequest.url.isNotBlank()) {
                    FormatUtils.extractFileName(initialRequest.url, mimeType = initialRequest.mimeType)
                } else ""
            }.orEmpty()
        )
    }
    var threadCount by remember(defaultThreads) { mutableIntStateOf(defaultThreads.coerceIn(1, 16)) }
    val volumes = remember(defaultCustomTreeUri) {
        com.example.engine.StorageManager.detectVolumes(context, defaultCustomTreeUri)
    }
    var selectedMode by remember(defaultStorageMode, initialRequest) {
        mutableStateOf(
            if (!initialRequest?.storageMode.isNullOrBlank()) {
                com.example.data.model.StorageMode.fromName(initialRequest?.storageMode)
            } else {
                defaultStorageMode
            }
        )
    }
    val selectedVol = volumes.firstOrNull { it.mode == selectedMode }
    val isUrlValid = FormatUtils.isSafeHttpUrl(url.trim())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = GlassFillStrong,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = CyanPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "New Multi-Thread Download",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Splits supported files across parallel HTTP byte-range streams",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = url,
                onValueChange = { updated ->
                    url = updated
                    if (fileName.isBlank() && FormatUtils.isSafeHttpUrl(updated.trim())) {
                        fileName = FormatUtils.extractFileName(updated.trim())
                    }
                },
                label = { Text("Direct File or Video URL") },
                placeholder = { Text("https://example.com/movie.mp4") },
                singleLine = true,
                trailingIcon = {
                    IconButton(
                        onClick = {
                            val pasted = clipboard.getText()?.text?.trim().orEmpty()
                            if (pasted.isNotBlank()) {
                                url = pasted
                                if (FormatUtils.isSafeHttpUrl(pasted)) {
                                    fileName = FormatUtils.extractFileName(pasted)
                                }
                            }
                        },
                        modifier = Modifier.testTag("paste_url_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = "Paste URL",
                            tint = CyanPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyanPrimary,
                    unfocusedBorderColor = GlassBorderTop,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = CyanPrimary,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = CyanPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("download_url_input")
            )

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("File Name (optional)") },
                placeholder = { Text("Auto-detected from server") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyanPrimary,
                    unfocusedBorderColor = GlassBorderTop,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = CyanPrimary,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = CyanPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("download_filename_input")
            )

            if (initialRequest != null && initialRequest.contentLength > 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Reported size: ${FormatUtils.formatBytes(initialRequest.contentLength)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanPrimary
                )
            }

            if (FormatUtils.isPresignedUrl(url.trim())) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Signed S3/R2 URL detected — query signature preserved verbatim",
                    style = MaterialTheme.typography.labelSmall,
                    color = com.example.ui.theme.EmeraldSuccess
                )
            }

            Spacer(Modifier.height(14.dp))

            // Compact per-download Save To destination selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Save To",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                selectedVol?.takeIf { it.freeBytes >= 0L }?.let { vol ->
                    Text(
                        text = "${FormatUtils.formatBytes(vol.freeBytes)} free",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (vol.isLowSpace) com.example.ui.theme.CoralError else TextSecondary
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                volumes.forEach { vol ->
                    val selected = selectedMode == vol.mode
                    val shortLabel = when (vol.mode) {
                        com.example.data.model.StorageMode.INTERNAL_DOWNLOADS -> "Internal"
                        com.example.data.model.StorageMode.SD_CARD -> "SD Card"
                        com.example.data.model.StorageMode.CUSTOM_SAF -> "Custom"
                    }
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (vol.mode == com.example.data.model.StorageMode.CUSTOM_SAF && !vol.isAvailable && onPickCustomFolder != null) {
                                onPickCustomFolder()
                            } else {
                                selectedMode = vol.mode
                            }
                        },
                        enabled = vol.mode == com.example.data.model.StorageMode.CUSTOM_SAF || vol.isAvailable,
                        label = {
                            Text(
                                text = shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPrimary.copy(alpha = 0.20f),
                            selectedLabelColor = CyanPrimary,
                            containerColor = ObsidianElevated,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (selected) CyanPrimary else GlassBorderTop),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Parallel Threads",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(label = "$threadCount streams", accentColor = CyanPrimary)
            }

            Slider(
                value = threadCount.toFloat(),
                onValueChange = { threadCount = it.toInt().coerceIn(1, 16) },
                valueRange = 1f..16f,
                steps = 14,
                colors = SliderDefaults.colors(
                    thumbColor = CyanPrimary,
                    activeTrackColor = CyanPrimary,
                    inactiveTrackColor = ObsidianElevated
                ),
                modifier = Modifier.testTag("thread_count_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1, 4, 8, 12, 16).forEach { preset ->
                    FilterChip(
                        selected = threadCount == preset,
                        onClick = { threadCount = preset },
                        label = {
                            Text(
                                text = "${preset}T",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPrimary.copy(alpha = 0.20f),
                            selectedLabelColor = CyanPrimary,
                            containerColor = ObsidianElevated,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (threadCount == preset) CyanPrimary else GlassBorderTop
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = {
                    val req = PendingDownloadRequest(
                        url = url.trim(),
                        suggestedFileName = fileName.trim(),
                        mimeType = initialRequest?.mimeType.orEmpty(),
                        contentLength = initialRequest?.contentLength ?: -1L,
                        referer = initialRequest?.referer.orEmpty(),
                        origin = initialRequest?.origin.orEmpty(),
                        cookies = initialRequest?.cookies.orEmpty(),
                        userAgent = initialRequest?.userAgent.orEmpty(),
                        storageMode = selectedMode.name,
                        customTreeUri = if (selectedMode == com.example.data.model.StorageMode.CUSTOM_SAF) {
                            defaultCustomTreeUri
                        } else ""
                    )
                    onStartDownload(req, threadCount)
                },
                enabled = isUrlValid,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPrimary,
                    contentColor = TextOnAccent,
                    disabledContainerColor = ObsidianElevated,
                    disabledContentColor = TextMuted
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("start_download_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Launch Accelerated Download",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}
