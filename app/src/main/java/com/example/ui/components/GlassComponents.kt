package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AeroTheme
import com.example.ui.theme.AeroThemeId

@Composable
fun ObsidianAuroraBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = AeroTheme.palette
    val isAmoled = palette.id == AeroThemeId.AMOLED_STEALTH

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(palette.deep, palette.base, palette.base)
                )
            )
            .drawBehind {
                val glowFactor = if (isAmoled) 0.48f else 1.0f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.primaryGlow.copy(alpha = 0.28f * glowFactor), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.08f),
                        radius = size.width * 0.88f
                    ),
                    radius = size.width * 0.88f,
                    center = Offset(size.width * 0.85f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.secondaryGlow.copy(alpha = 0.24f * glowFactor), Color.Transparent),
                        center = Offset(size.width * 0.1f, size.height * 0.42f),
                        radius = size.width * 0.80f
                    ),
                    radius = size.width * 0.80f,
                    center = Offset(size.width * 0.1f, size.height * 0.42f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.primaryGlow.copy(alpha = 0.12f * glowFactor), Color.Transparent),
                        center = Offset(size.width * 0.55f, size.height * 0.96f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.55f, size.height * 0.96f)
                )
            },
        content = content
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color = Color.Unspecified,
    accentBorderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = AeroTheme.palette
    val resolvedFill = if (containerColor == Color.Unspecified) palette.glassFill else containerColor
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.978f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "glass_press_scale"
    )

    val borderBrush = if (accentBorderColor != null) {
        Brush.verticalGradient(
            listOf(
                accentBorderColor.copy(alpha = 0.68f),
                palette.glassBorderTop.copy(alpha = 0.24f),
                accentBorderColor.copy(alpha = 0.14f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                palette.glassBorderTop,
                palette.glassBorderBottom
            )
        )
    }

    val clickableMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    } else {
        Modifier
    }

    val ambientColor = (accentBorderColor ?: palette.primary).copy(alpha = if (accentBorderColor != null) 0.12f else 0.06f)

    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        resolvedFill.copy(alpha = (resolvedFill.alpha + 0.09f).coerceAtMost(0.97f)),
                        resolvedFill.copy(alpha = (resolvedFill.alpha - 0.10f).coerceAtLeast(0.58f))
                    )
                )
            )
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ambientColor, Color.Transparent),
                        center = Offset(size.width * 0.22f, 0f),
                        radius = size.width * 0.72f
                    ),
                    center = Offset(size.width * 0.22f, 0f),
                    radius = size.width * 0.72f
                )
            }
            .border(BorderStroke(1.dp, borderBrush), shape)
            .then(clickableMod),
        content = content
    )
}

@Composable
fun StatusPill(
    label: String,
    accentColor: Color = Color.Unspecified,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    val resolvedAccent = if (accentColor == Color.Unspecified) AeroTheme.palette.primary else accentColor
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = resolvedAccent.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, resolvedAccent.copy(alpha = 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedAccent,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(5.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(resolvedAccent)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = resolvedAccent,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 10.dp
) {
    Row(
        modifier = modifier.padding(bottom = bottomPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = AeroTheme.palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}
