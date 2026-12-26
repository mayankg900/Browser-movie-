package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadSegmentEntity
import com.example.data.model.SegmentStatus
import com.example.ui.theme.CyanBright
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GlassHighlight
import com.example.ui.theme.VioletSecondary
import kotlin.math.max

@Composable
fun SpeedSparkline(
    samples: List<Long>,
    modifier: Modifier = Modifier,
    lineColor: Color = CyanPrimary,
    height: Dp = 68.dp
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Subtle horizontal baseline grid
        val gridColor = Color.White.copy(alpha = 0.06f)
        drawLine(gridColor, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, h * 0.55f), Offset(w, h * 0.55f), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, h * 0.85f), Offset(w, h * 0.85f), strokeWidth = 1f)

        val safeSamples = if (samples.size >= 2) samples else listOf(0L, 0L)
        val maxVal = max(1024L * 100L, safeSamples.maxOrNull() ?: 1L).toFloat()
        val stepX = w / (safeSamples.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        val topPad = h * 0.14f
        val usableH = h * 0.78f

        safeSamples.forEachIndexed { index, value ->
            val x = index * stepX
            val normalized = (value.toFloat() / maxVal).coerceIn(0f, 1f)
            val y = (topPad + usableH) - (normalized * usableH)

            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                val prevNorm = (safeSamples[index - 1].toFloat() / maxVal).coerceIn(0f, 1f)
                val prevY = (topPad + usableH) - (prevNorm * usableH)
                val prevX = (index - 1) * stepX
                val ctrlX = (prevX + x) / 2f
                linePath.cubicTo(ctrlX, prevY, ctrlX, y, x, y)
                fillPath.cubicTo(ctrlX, prevY, ctrlX, y, x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.32f), Color.Transparent),
                startY = 0f,
                endY = h
            )
        )

        drawPath(
            path = linePath,
            brush = Brush.horizontalGradient(listOf(VioletSecondary, lineColor, CyanBright)),
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Glowing endpoint dot
        val lastNorm = (safeSamples.last().toFloat() / maxVal).coerceIn(0f, 1f)
        val lastY = (topPad + usableH) - (lastNorm * usableH)
        drawCircle(
            color = lineColor.copy(alpha = 0.28f),
            radius = 7.dp.toPx(),
            center = Offset(w - 2.dp.toPx(), lastY)
        )
        drawCircle(
            color = CyanBright,
            radius = 3.2.dp.toPx(),
            center = Offset(w - 2.dp.toPx(), lastY)
        )
    }
}

@Composable
fun SegmentMapBar(
    segments: List<DownloadSegmentEntity>,
    overallProgress: Float,
    isCompleted: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val w = size.width
        val h = size.height
        val radius = CornerRadius(h / 2f, h / 2f)

        // Track background
        drawRoundRect(
            color = GlassHighlight,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = radius
        )

        if (isCompleted) {
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(CyanPrimary, EmeraldSuccess)),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = radius
            )
            return@Canvas
        }

        if (segments.size <= 1) {
            val fillW = w * overallProgress.coerceIn(0f, 1f)
            if (fillW > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(VioletSecondary, CyanPrimary)),
                    topLeft = Offset.Zero,
                    size = Size(fillW, h),
                    cornerRadius = radius
                )
            }
            return@Canvas
        }

        val sorted = segments.sortedBy { it.segmentIndex }
        val gap = 2.dp.toPx()
        val totalGaps = gap * (sorted.size - 1)
        val cellWidth = ((w - totalGaps) / sorted.size).coerceAtLeast(1f)
        val smallRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

        sorted.forEachIndexed { idx, seg ->
            val left = idx * (cellWidth + gap)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.09f),
                topLeft = Offset(left, 0f),
                size = Size(cellWidth, h),
                cornerRadius = smallRadius
            )
            val fillW = cellWidth * seg.progressFraction.coerceIn(0f, 1f)
            if (fillW > 0f) {
                val color = when (seg.segmentStatus) {
                    SegmentStatus.DONE -> EmeraldSuccess
                    SegmentStatus.ACTIVE -> CyanPrimary
                    SegmentStatus.ERROR -> Color(0xFFF87171)
                    SegmentStatus.PENDING -> VioletSecondary.copy(alpha = 0.7f)
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, 0f),
                    size = Size(fillW, h),
                    cornerRadius = smallRadius
                )
            }
        }
    }
}
