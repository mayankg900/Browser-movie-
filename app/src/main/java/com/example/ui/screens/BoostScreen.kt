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
import com.example.data.model.AppSettings
import com.example.data.model.BoostProfile
import com.example.data.model.NetworkStatus
import com.example.data.model.PingResult
import com.example.data.model.SearchEngine
import com.example.engine.NetworkClientProvider
import com.example.ui.components.GlassCard
import com.example.ui.components.SectionHeader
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

@Composable
fun BoostScreen(
    settings: AppSettings,
    networkStatus: NetworkStatus,
    pingResults: List<PingResult>,
    isPinging: Boolean,
    historyCount: Int,
    onRunLatencyTest: () -> Unit,
    onPreWarmPool: () -> Unit,
    onSelectProfile: (BoostProfile) -> Unit,
    onChangeThreads: (Int) -> Unit,
    onChangeMaxConcurrent: (Int) -> Unit,
    onChangeSpeedLimitKb: (Int) -> Unit,
    onToggleAdShield: (Boolean) -> Unit,
    onToggleAutoSniff: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleDesktopDefault: (Boolean) -> Unit,
    onToggleAutoExport: (Boolean) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onClearCompleted: () -> Unit,
    onClearHistory: () -> Unit,
    contentPadding: PaddingValues
) {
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
                    color = TextPrimary
                )
                Text(
                    text = "Multi-thread HTTP/2 pipeline & live network telemetry",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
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
                            label = "LINK DOWN",
                            value = if (networkStatus.downstreamKbps > 0) {
                                "${networkStatus.downstreamKbps / 1000} Mbps"
                            } else "--",
                            accent = CyanPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        DiagStatTile(
                            label = "LINK UP",
                            value = if (networkStatus.upstreamKbps > 0) {
                                "${networkStatus.upstreamKbps / 1000} Mbps"
                            } else "--",
                            accent = VioletSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        DiagStatTile(
                            label = "HTTP POOL",
                            value = "${NetworkClientProvider.totalConnections()} sock",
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
                        subtitle = "Block known ad trackers and popup windows",
                        checked = settings.adShieldEnabled,
                        onCheckedChange = onToggleAdShield
                    )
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
