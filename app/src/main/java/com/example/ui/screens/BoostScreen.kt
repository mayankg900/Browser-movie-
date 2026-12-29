package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.model.AppSettings
import com.example.data.model.BoostProfile
import com.example.data.model.NetworkStatus
import com.example.data.model.PingResult
import com.example.data.model.SearchEngine
import com.example.engine.FormatUtils
import com.example.engine.NetworkClientProvider
import com.example.engine.RedirectGuardMode
import com.example.engine.UpdateCheckResult
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.engine.SpeedBenchmarkState
import com.example.engine.SpeedTestPhase
import com.example.ui.components.GlassCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.SpeedSparkline
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GlassBorderBottom
import com.example.ui.theme.GlassBorderTop
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletSecondary
import java.util.Locale

@Composable
fun BoostScreen(
    settings: AppSettings,
    networkStatus: NetworkStatus,
    pingResults: List<PingResult>,
    isPinging: Boolean,
    speedBenchmark: SpeedBenchmarkState,
    historyCount: Int,
    onStartSpeedTest: () -> Unit,
    onCancelSpeedTest: () -> Unit,
    onRunLatencyTest: () -> Unit,
    onPreWarmPool: () -> Unit,
    onSelectTheme: (com.example.ui.theme.AeroThemeId) -> Unit,
    onSelectProfile: (BoostProfile) -> Unit,
    onChangeThreads: (Int) -> Unit,
    onChangeMaxConcurrent: (Int) -> Unit,
    onToggleParallelSockets: (Boolean) -> Unit,
    onToggleDynamicStealing: (Boolean) -> Unit,
    onToggleStabilityLock: (Boolean) -> Unit,
    onChangeSpeedLimitKb: (Int) -> Unit,
    onToggleAdShield: (Boolean) -> Unit,
    onTogglePopupBlock: (Boolean) -> Unit,
    onToggleRedirectBlock: (Boolean) -> Unit,
    onToggleAntiOverlay: (Boolean) -> Unit,
    onSelectRedirectMode: (RedirectGuardMode) -> Unit,
    onToggleAutoSniff: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleDesktopDefault: (Boolean) -> Unit,
    onToggleAutoExport: (Boolean) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    updateState: UpdateCheckResult,
    onSaveGithubRepo: (String) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdate: (String) -> Unit,
    onDownloadUpdateApk: (UpdateCheckResult.UpdateAvailable) -> Unit,
    onClearCompleted: () -> Unit,
    onClearHistory: () -> Unit,
    tempCacheBytes: Long = 0L,
    onSelectStorageMode: (com.example.data.model.StorageMode) -> Unit = {},
    onPickCustomFolder: () -> Unit = {},
    onClearTempCache: () -> Unit = {},
    contentPadding: PaddingValues
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val volumes = remember(settings.customTreeUri, settings.storageMode) {
        com.example.engine.StorageManager.detectVolumes(context, settings.customTreeUri)
    }
    val palette = com.example.ui.theme.AeroTheme.palette
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("boost_screen_list"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 10.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Column {
                Text(
                    text = "Speed Boost Lab",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )
                Text(
                    text = "Cinema Aura themes, HTTP/2 pipeline & telemetry",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        // 5-Theme Cinema Aura Engine Picker
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorderColor = palette.primary
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Cinema Aura Theme",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = settings.appTheme.label,
                            accentColor = palette.primary
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        com.example.ui.theme.AeroThemeId.entries.forEach { theme ->
                            val selected = settings.appTheme == theme
                            val swatch = androidx.compose.ui.graphics.Color(theme.swatchHex)
                            val secondarySwatch = androidx.compose.ui.graphics.Color(theme.secondarySwatchHex)
                            val canvasBg = androidx.compose.ui.graphics.Color(theme.canvasHex)
                            GlassCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_option_${theme.name.lowercase()}"),
                                shape = RoundedCornerShape(14.dp),
                                containerColor = canvasBg.copy(alpha = 0.92f),
                                accentBorderColor = if (selected) swatch else null,
                                onClick = { onSelectTheme(theme) }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(
                                                androidx.compose.ui.graphics.Brush.linearGradient(
                                                    listOf(swatch, secondarySwatch)
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = androidx.compose.ui.graphics.Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = theme.label.substringBefore(' '),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (selected) swatch else palette.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = settings.appTheme.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                }
            }
        }

        // Live Network Capabilities Card
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorderColor = if (networkStatus.isConnected) CyanPrimary else CoralError
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (networkStatus.isConnected) EmeraldSuccess else CoralError,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (networkStatus.isConnected) {
                                "${networkStatus.transportLabel} Connected"
                            } else {
                                "Offline"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = if (networkStatus.isUnmetered) "UNMETERED" else "METERED",
                            accentColor = if (networkStatus.isUnmetered) EmeraldSuccess else AmberWarning
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DiagStatTile(
                            label = "LIVE DOWN",
                            value = FormatUtils.formatSpeed(networkStatus.liveRxBps),
                            accent = CyanPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        DiagStatTile(
                            label = "LIVE UP",
                            value = FormatUtils.formatSpeed(networkStatus.liveTxBps),
                            accent = VioletSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        DiagStatTile(
                            label = "POOL / DNS",
                            value = "${NetworkClientProvider.totalConnections()} / ${NetworkClientProvider.cachedDnsCount()}",
                            accent = EmeraldSuccess,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onRunLatencyTest,
                            enabled = !isPinging,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanPrimary,
                                contentColor = TextOnAccent
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("run_latency_test_button")
                        ) {
                            if (isPinging) {
                                CircularProgressIndicator(
                                    color = TextOnAccent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(Icons.Outlined.NetworkCheck, null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isPinging) "Testing..." else "Ping Sites",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        OutlinedButton(
                            onClick = onPreWarmPool,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CyanPrimary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("prewarm_pool_button")
                        ) {
                            Icon(
                                Icons.Rounded.RocketLaunch,
                                null,
                                tint = CyanPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Warm Pool", color = CyanPrimary)
                        }
                    }

                    if (pingResults.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = GlassBorderBottom)
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            pingResults.forEach { result ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (result.reachable) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (result.reachable) EmeraldSuccess else CoralError,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = result.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val latencyColor = when {
                                        result.latencyMs == null -> CoralError
                                        result.latencyMs < 250L -> EmeraldSuccess
                                        result.latencyMs < 700L -> AmberWarning
                                        else -> CoralError
                                    }
                                    Text(
                                        text = result.latencyMs?.let { "${it} ms" } ?: "Unreachable",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = latencyColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Flagship Real Download & Upload Speed Test Card
        item {
            SpeedBenchmarkCard(
                state = speedBenchmark,
                isConnected = networkStatus.isConnected,
                useParallelSockets = settings.parallelSocketsEnabled,
                onStart = onStartSpeedTest,
                onCancel = onCancelSpeedTest
            )
        }

        // Boost Profile Selector
        item {
            SectionHeader(title = "Acceleration Profile", bottomPadding = 6.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BoostProfile.entries.forEach { profile ->
                    val selected = settings.boostProfile == profile
                    GlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("boost_profile_${profile.name.lowercase()}"),
                        shape = RoundedCornerShape(18.dp),
                        accentBorderColor = if (selected) CyanPrimary else null,
                        containerColor = if (selected) CyanPrimary.copy(alpha = 0.14f) else ObsidianElevated,
                        onClick = { onSelectProfile(profile) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = if (selected) CyanPrimary else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = profile.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) CyanPrimary else TextPrimary
                            )
                            Text(
                                text = "${profile.defaultThreads}T • ${profile.bufferSizeKb}KB",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Multi-Thread Sliders & Speed Cap
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Speed, null, tint = CyanPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Engine Tuning",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Default Parallel Threads", style = MaterialTheme.typography.bodyMedium, color = TextSecondary, modifier = Modifier.weight(1f))
                            Text("${settings.defaultThreads}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CyanPrimary)
                        }
                        Slider(
                            value = settings.defaultThreads.toFloat(),
                            onValueChange = { onChangeThreads(it.toInt()) },
                            valueRange = 1f..16f,
                            steps = 14,
                            colors = SliderDefaults.colors(
                                thumbColor = CyanPrimary,
                                activeTrackColor = CyanPrimary,
                                inactiveTrackColor = ObsidianElevated
                            )
                        )
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Max Concurrent Downloads", style = MaterialTheme.typography.bodyMedium, color = TextSecondary, modifier = Modifier.weight(1f))
                            Text("${settings.maxConcurrentDownloads}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = VioletSecondary)
                        }
                        Slider(
                            value = settings.maxConcurrentDownloads.toFloat(),
                            onValueChange = { onChangeMaxConcurrent(it.toInt()) },
                            valueRange = 1f..6f,
                            steps = 4,
                            colors = SliderDefaults.colors(
                                thumbColor = VioletSecondary,
                                activeTrackColor = VioletSecondary,
                                inactiveTrackColor = ObsidianElevated
                            )
                        )
                    }

                    Column {
                        Text(
                            text = "Bandwidth Limit",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        val limits = listOf(0 to "Max", 2048 to "2 MB/s", 5120 to "5 MB/s", 10240 to "10 MB/s")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            limits.forEach { (kb, label) ->
                                val selected = settings.speedLimitKbPerSec == kb
                                FilterChip(
                                    selected = selected,
                                    onClick = { onChangeSpeedLimitKb(kb) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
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
                    }

                    HorizontalDivider(color = GlassBorderBottom)

                    SettingToggleRow(
                        title = "Parallel TCP Sockets (HTTP/1.1)",
                        subtitle = "Bypasses HTTP/2 single-socket throttling on movie CDNs",
                        checked = settings.parallelSocketsEnabled,
                        onCheckedChange = onToggleParallelSockets
                    )
                    SettingToggleRow(
                        title = "Dynamic Work-Stealing",
                        subtitle = "Splits slow tail segments automatically like IDM/1DM",
                        checked = settings.dynamicStealingEnabled,
                        onCheckedChange = onToggleDynamicStealing
                    )
                    SettingToggleRow(
                        title = "Speed Stability Lock",
                        subtitle = "Low-latency Wi-Fi/CPU lock + stall socket auto-recovery",
                        checked = settings.stabilityLockEnabled,
                        onCheckedChange = onToggleStabilityLock
                    )
                }
            }
        }

        // Browser & Protection Toggles
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Shield & Browser Engine",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    SettingToggleRow(
                        title = "Ad & Popup Shield",
                        subtitle = "Block 150+ ad trackers without breaking sites",
                        checked = settings.adShieldEnabled,
                        onCheckedChange = onToggleAdShield
                    )
                    SettingToggleRow(
                        title = "Popup Blocker",
                        subtitle = "Stop window.open() popups & hidden synthetic clicks",
                        checked = settings.popupBlockEnabled,
                        onCheckedChange = onTogglePopupBlock
                    )
                    SettingToggleRow(
                        title = "Redirect Blocker",
                        subtitle = "Block or ask permission on cross-site redirects",
                        checked = settings.redirectBlockEnabled,
                        onCheckedChange = onToggleRedirectBlock
                    )
                    SettingToggleRow(
                        title = "Anti-Overlay Trap Killer",
                        subtitle = "Neutralize invisible clickjacking layers on pages",
                        checked = settings.antiOverlayEnabled,
                        onCheckedChange = onToggleAntiOverlay
                    )
                    if (settings.redirectBlockEnabled) {
                        Spacer(Modifier.height(6.dp))
                        Text("Redirect Guard Mode", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RedirectGuardMode.entries.forEach { mode ->
                                val selected = settings.redirectGuardMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectRedirectMode(mode) },
                                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldSuccess.copy(alpha = 0.20f),
                                        selectedLabelColor = EmeraldSuccess,
                                        containerColor = ObsidianElevated,
                                        labelColor = TextSecondary
                                    ),
                                    border = BorderStroke(1.dp, if (selected) EmeraldSuccess else GlassBorderTop),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Text(
                            text = settings.redirectGuardMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    SettingToggleRow(
                        title = "Auto Video & File Sniffer",
                        subtitle = "Capture MP4, MKV, M3U8, ZIP streams automatically",
                        checked = settings.autoSniffEnabled,
                        onCheckedChange = onToggleAutoSniff
                    )
                    SettingToggleRow(
                        title = "Wi-Fi Only Downloads",
                        subtitle = "Pause large transfers on metered cellular data",
                        checked = settings.wifiOnly,
                        onCheckedChange = onToggleWifiOnly
                    )
                    SettingToggleRow(
                        title = "Export to Public Downloads",
                        subtitle = "Save completed files to Downloads/AeroDL",
                        checked = settings.autoExportToDownloads,
                        onCheckedChange = onToggleAutoExport
                    )
                    SettingToggleRow(
                        title = "Desktop Mode by Default",
                        subtitle = "Use desktop User-Agent in new browser tabs",
                        checked = settings.desktopModeDefault,
                        onCheckedChange = onToggleDesktopDefault
                    )

                    Spacer(Modifier.height(8.dp))
                    Text("Search Engine", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchEngine.entries.forEach { engine ->
                            val selected = settings.searchEngine == engine
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSearchEngine(engine) },
                                label = { Text(engine.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = VioletSecondary.copy(alpha = 0.20f),
                                    selectedLabelColor = VioletSecondary,
                                    containerColor = ObsidianElevated,
                                    labelColor = TextSecondary
                                ),
                                border = BorderStroke(1.dp, if (selected) VioletSecondary else GlassBorderTop)
                            )
                        }
                    }
                }
            }
        }

        // GitHub Releases Auto-Update Checker
        item {
            var repoInput by remember(settings.githubRepo) { mutableStateOf(settings.githubRepo) }
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.SystemUpdateAlt,
                            null,
                            tint = VioletSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GitHub Auto-Update",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Installed version: v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        label = { Text("GitHub Repository") },
                        placeholder = { Text("owner/AeroDL") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanPrimary,
                            unfocusedBorderColor = GlassBorderTop,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_repo_input")
                    )
                    Spacer(Modifier.height(6.dp))
                    SettingToggleRow(
                        title = "Auto-check on launch",
                        subtitle = "Checks GitHub Releases for newer APK tags",
                        checked = settings.autoCheckUpdates,
                        onCheckedChange = { enabled ->
                            onSaveGithubRepo(repoInput)
                            onToggleAutoCheckUpdates(enabled)
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = {
                            onSaveGithubRepo(repoInput)
                            onCheckForUpdate(repoInput)
                        },
                        enabled = updateState !is UpdateCheckResult.Checking && repoInput.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VioletSecondary,
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("check_github_update_button")
                    ) {
                        Text(
                            text = if (updateState is UpdateCheckResult.Checking) "Checking GitHub..." else "Check for Update",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }

                    when (updateState) {
                        is UpdateCheckResult.UpToDate -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Up to date (v${updateState.currentVersion})",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldSuccess
                            )
                        }
                        is UpdateCheckResult.Error -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = updateState.message,
                                style = MaterialTheme.typography.labelMedium,
                                color = CoralError
                            )
                        }
                        is UpdateCheckResult.UpdateAvailable -> {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(EmeraldSuccess.copy(alpha = 0.12f))
                                    .padding(12.dp)
                            ) {
                                Column {
                                    Text(
                                        text = "New Release: ${updateState.latestVersion}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = EmeraldSuccess
                                    )
                                    if (updateState.apkSizeBytes > 0L) {
                                        Text(
                                            text = "${updateState.apkFileName ?: "APK"} • ${FormatUtils.formatBytes(updateState.apkSizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        onClick = { onDownloadUpdateApk(updateState) },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = CyanPrimary,
                                            contentColor = TextOnAccent
                                        ),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text("Download APK (${updateState.latestVersion})")
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        // Storage Destination Picker & Zero-Bloat Temp Cache Cleaner
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Storage & Cache",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Write directly to Internal, SD Card, or SAF folder",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                        StatusPill(
                            label = FormatUtils.formatBytes(tempCacheBytes),
                            accentColor = if (tempCacheBytes > 50L * 1024L * 1024L) palette.warning else palette.success
                        )
                    }

                    volumes.forEach { vol ->
                        val selected = settings.storageMode == vol.mode
                        val subtitle = buildString {
                            append(vol.detail)
                            if (vol.freeBytes >= 0L) {
                                append(" • ${FormatUtils.formatBytes(vol.freeBytes)} free")
                            }
                            if (vol.totalBytes > 0L) {
                                append(" / ${FormatUtils.formatBytes(vol.totalBytes)}")
                            }
                        }
                        GlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("storage_option_${vol.mode.name.lowercase()}"),
                            shape = RoundedCornerShape(14.dp),
                            containerColor = if (selected) palette.primary.copy(alpha = 0.14f) else palette.elevated,
                            accentBorderColor = when {
                                selected -> palette.primary
                                vol.isLowSpace -> palette.error
                                else -> null
                            },
                            onClick = {
                                if (vol.mode == com.example.data.model.StorageMode.CUSTOM_SAF && !vol.isAvailable) {
                                    onPickCustomFolder()
                                } else {
                                    onSelectStorageMode(vol.mode)
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = when {
                                        selected -> palette.primary
                                        vol.isAvailable -> palette.textSecondary
                                        else -> palette.warning
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = vol.label,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (selected) palette.primary else palette.textPrimary
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (vol.isLowSpace) palette.error else palette.textSecondary
                                    )
                                }
                                if (vol.mode == com.example.data.model.StorageMode.CUSTOM_SAF) {
                                    OutlinedButton(
                                        onClick = onPickCustomFolder,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("choose_custom_folder_button")
                                    ) {
                                        Text(
                                            text = if (vol.isAvailable) "Change" else "Choose",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onClearTempCache,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("clear_temp_cache_button")
                    ) {
                        Icon(Icons.Outlined.CleaningServices, null, tint = palette.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (tempCacheBytes > 0L) {
                                "Clear Temp Cache (${FormatUtils.formatBytes(tempCacheBytes)})"
                            } else {
                                "Clear Temp Cache (Clean)"
                            },
                            color = palette.primary
                        )
                    }
                }
            }
        }

        // Maintenance
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onClearCompleted,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Outlined.CleaningServices, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Done", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onClearHistory,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Outlined.History, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("History ($historyCount)", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagStatTile(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianElevated.copy(alpha = 0.78f))
            .padding(10.dp)
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextOnAccent,
                checkedTrackColor = CyanPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = ObsidianElevated
            )
        )
    }
}

@Composable
private fun SpeedBenchmarkCard(
    state: SpeedBenchmarkState,
    isConnected: Boolean,
    useParallelSockets: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    val activeAccent = when (state.phase) {
        SpeedTestPhase.UPLOAD -> VioletSecondary
        SpeedTestPhase.COMPLETE -> EmeraldSuccess
        SpeedTestPhase.ERROR -> CoralError
        else -> CyanPrimary
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("speed_benchmark_card"),
        accentBorderColor = if (state.isRunning) activeAccent else null
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Radar,
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Throughput Benchmark",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (useParallelSockets) {
                            "${state.phase.label} • 4× Parallel HTTP/1.1"
                        } else {
                            "${state.phase.label} • HTTP/2 Multiplexed"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                if (state.protocol.isNotBlank()) {
                    StatusPill(
                        label = state.protocol,
                        accentColor = EmeraldSuccess
                    )
                }
            }

            if (state.isRunning) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { state.progress.coerceIn(0f, 1f) },
                    color = activeAccent,
                    trackColor = ObsidianElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianElevated.copy(alpha = 0.85f))
                        .padding(12.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = CyanPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("DOWNLOAD", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (state.avgDownloadMbps > 0.0) {
                                String.format(Locale.US, "%.1f Mbps", state.avgDownloadMbps)
                            } else "--",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = CyanPrimary
                        )
                        if (state.peakDownloadMbps > 0.0) {
                            Text(
                                text = String.format(Locale.US, "Peak %.1f Mbps", state.peakDownloadMbps),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianElevated.copy(alpha = 0.85f))
                        .padding(12.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = null,
                                tint = VioletSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("UPLOAD", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (state.avgUploadMbps > 0.0) {
                                String.format(Locale.US, "%.1f Mbps", state.avgUploadMbps)
                            } else "--",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = VioletSecondary
                        )
                        if (state.peakUploadMbps > 0.0) {
                            Text(
                                text = String.format(Locale.US, "Peak %.1f Mbps", state.peakUploadMbps),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            if (state.phase != SpeedTestPhase.IDLE) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DiagStatTile(
                        label = "PING",
                        value = state.pingMs?.let { "${it} ms" } ?: "--",
                        accent = EmeraldSuccess,
                        modifier = Modifier.weight(1f)
                    )
                    DiagStatTile(
                        label = "JITTER",
                        value = state.jitterMs?.let { "${it} ms" } ?: "--",
                        accent = AmberWarning,
                        modifier = Modifier.weight(1f)
                    )
                    DiagStatTile(
                        label = "DNS",
                        value = state.dnsMs?.let { if (it == 0L) "Cached" else "${it} ms" } ?: "--",
                        accent = CyanPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (state.downloadHistoryBps.any { it > 0L } || state.uploadHistoryBps.any { it > 0L }) {
                Spacer(Modifier.height(10.dp))
                when {
                    state.phase == SpeedTestPhase.UPLOAD -> {
                        SpeedSparkline(
                            samples = state.uploadHistoryBps,
                            lineColor = VioletSecondary,
                            height = 56.dp
                        )
                    }
                    state.phase == SpeedTestPhase.COMPLETE && state.uploadHistoryBps.any { it > 0L } -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("DL CURVE", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                SpeedSparkline(
                                    samples = state.downloadHistoryBps,
                                    lineColor = CyanPrimary,
                                    height = 46.dp
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("UL CURVE", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                SpeedSparkline(
                                    samples = state.uploadHistoryBps,
                                    lineColor = VioletSecondary,
                                    height = 46.dp
                                )
                            }
                        }
                    }
                    else -> {
                        SpeedSparkline(
                            samples = state.downloadHistoryBps,
                            lineColor = CyanPrimary,
                            height = 56.dp
                        )
                    }
                }
            }

            if (state.phase == SpeedTestPhase.ERROR && state.errorMessage.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = CoralError
                )
            }

            Spacer(Modifier.height(12.dp))

            if (state.isRunning) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CoralError.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cancel_speed_test_button")
                ) {
                    Icon(Icons.Rounded.Close, null, tint = CoralError, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop Test", color = CoralError)
                }
            } else {
                Button(
                    onClick = onStart,
                    enabled = isConnected,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary,
                        contentColor = TextOnAccent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("start_speed_test_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.phase == SpeedTestPhase.COMPLETE) {
                            "Re-run Speed Test"
                        } else {
                            "Run Download & Upload Test"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

