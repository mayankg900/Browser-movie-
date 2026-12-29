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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.engine.AdShield
import com.example.engine.FilterEngineStats
import com.example.engine.FormatUtils
import com.example.engine.RedirectGuardMode
import com.example.engine.ShieldEvent
import com.example.engine.ShieldEventType
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GlassBorderTop
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShieldInspectorSheet(
    settings: AppSettings,
    activeHost: String,
    isSiteShieldPaused: Boolean,
    filterStats: FilterEngineStats,
    totalBlockedCount: Int,
    events: List<ShieldEvent>,
    onDismiss: () -> Unit,
    onToggleSiteShieldPause: () -> Unit,
    onToggleAdShield: (Boolean) -> Unit,
    onTogglePopupBlock: (Boolean) -> Unit,
    onToggleRedirectBlock: (Boolean) -> Unit,
    onToggleAntiOverlay: (Boolean) -> Unit,
    onSelectRedirectMode: (RedirectGuardMode) -> Unit,
    onUpdateFilters: () -> Unit,
    onRemoveTrustedHost: (String) -> Unit,
    onAllowBlockedUrl: (String) -> Unit,
    onClearEvents: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val overlayCount = events.count { it.type == ShieldEventType.OVERLAY_TRAP }
    val redirectCount = events.count { it.type == ShieldEventType.SPAM_REDIRECT || it.type == ShieldEventType.POPUP_BLOCKED }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = GlassFillStrong,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = when {
                        isSiteShieldPaused -> AmberWarning
                        settings.adShieldEnabled -> EmeraldSuccess
                        else -> TextMuted
                    },
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AdBlock & Redirect Shield",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = if (isSiteShieldPaused && activeHost.isNotBlank()) {
                            "Paused on $activeHost (global shield still ON)"
                        } else {
                            "Real-time blocker, overlay killer & redirect guard"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isSiteShieldPaused) AmberWarning else TextSecondary
                    )
                }
                if (events.isNotEmpty()) {
                    IconButton(onClick = onClearEvents) {
                        Icon(
                            Icons.Outlined.DeleteSweep,
                            contentDescription = "Clear log",
                            tint = TextSecondary
                        )
                    }
                }
            }

            if (activeHost.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSiteShieldPaused) AmberWarning.copy(alpha = 0.14f)
                            else EmeraldSuccess.copy(alpha = 0.10f)
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isSiteShieldPaused) "Shield Paused on $activeHost" else "Shield Active on $activeHost",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isSiteShieldPaused) AmberWarning else EmeraldSuccess,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Toggle OFF only for this site & auto-reload",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = !isSiteShieldPaused,
                        onCheckedChange = { onToggleSiteShieldPause() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextOnAccent,
                            checkedTrackColor = EmeraldSuccess,
                            uncheckedThumbColor = TextOnAccent,
                            uncheckedTrackColor = AmberWarning
                        ),
                        modifier = Modifier.testTag("site_shield_toggle")
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShieldStatBox("BLOCKED", "$totalBlockedCount", EmeraldSuccess, Modifier.weight(1f))
                ShieldStatBox("OVERLAYS", "$overlayCount", VioletSecondary, Modifier.weight(1f))
                ShieldStatBox("REDIRECTS", "$redirectCount", CoralError, Modifier.weight(1f))
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianElevated.copy(alpha = 0.8f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val ruleTotal = AdShield.builtInRuleCount + filterStats.totalRules
                    Text(
                        text = "$ruleTotal Active Filter Rules",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = CyanPrimary
                    )
                    Text(
                        text = if (filterStats.totalRules > 0) {
                            "EasyList + EasyPrivacy + Peter Lowe + uBlock Badware"
                        } else {
                            "Built-in core active • Tap Update to fetch EasyList & uBlock lists"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                androidx.compose.material3.TextButton(
                    onClick = onUpdateFilters,
                    enabled = !filterStats.isUpdating
                ) {
                    Text(
                        text = if (filterStats.isUpdating) "Updating..." else "Update",
                        color = CyanPrimary,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ad & Tracker Blocker", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("150+ ad, popunder & redirect networks", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Switch(
                    checked = settings.adShieldEnabled,
                    onCheckedChange = onToggleAdShield,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextOnAccent,
                        checkedTrackColor = EmeraldSuccess,
                        uncheckedTrackColor = ObsidianElevated
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Popup Blocker", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("Stops window.open() popups & hidden synthetic clicks", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Switch(
                    checked = settings.popupBlockEnabled,
                    onCheckedChange = onTogglePopupBlock,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextOnAccent,
                        checkedTrackColor = AmberWarning,
                        uncheckedTrackColor = ObsidianElevated
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Redirect Blocker", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("Ask or block cross-site redirects & spam jumps", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Switch(
                    checked = settings.redirectBlockEnabled,
                    onCheckedChange = onToggleRedirectBlock,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextOnAccent,
                        checkedTrackColor = VioletSecondary,
                        uncheckedTrackColor = ObsidianElevated
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Anti-Overlay Trap Killer", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("Kills invisible clickjacking layers automatically", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Switch(
                    checked = settings.antiOverlayEnabled,
                    onCheckedChange = onToggleAntiOverlay,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextOnAccent,
                        checkedTrackColor = CyanPrimary,
                        uncheckedTrackColor = ObsidianElevated
                    )
                )
            }

            if (settings.redirectBlockEnabled) {
                Spacer(Modifier.height(8.dp))
                Text("Redirect Protection Mode", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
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
                            label = {
                                Text(
                                    text = mode.label,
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
                Text(
                    text = settings.redirectGuardMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            if (settings.trustedHosts.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Trusted Sites", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    settings.trustedHosts.sorted().take(6).forEach { host ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianElevated.copy(alpha = 0.7f))
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = host,
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldSuccess,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onRemoveTrustedHost(host) }) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Remove trusted host",
                                    tint = TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (events.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("Recent Shield Activity", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    events.take(20).forEach { event ->
                        val color = when (event.type) {
                            ShieldEventType.OVERLAY_TRAP -> VioletSecondary
                            ShieldEventType.SPAM_REDIRECT -> CoralError
                            ShieldEventType.POPUP_BLOCKED -> AmberWarning
                            ShieldEventType.CROSS_SITE_PROMPT -> CyanPrimary
                            ShieldEventType.AD_TRACKER -> EmeraldSuccess
                        }
                        val icon = when (event.type) {
                            ShieldEventType.OVERLAY_TRAP -> Icons.Rounded.LayersClear
                            else -> Icons.Rounded.Block
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianElevated.copy(alpha = 0.72f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = event.host.ifBlank { "Page trap" },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = event.reason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (FormatUtils.isSafeHttpUrl(event.url) && event.type == ShieldEventType.SPAM_REDIRECT) {
                                IconButton(onClick = { onAllowBlockedUrl(event.url) }) {
                                    Icon(
                                        Icons.Rounded.OpenInNew,
                                        contentDescription = "Open URL anyway",
                                        tint = CyanPrimary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShieldStatBox(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianElevated.copy(alpha = 0.8f))
            .padding(10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = color
        )
    }
}
