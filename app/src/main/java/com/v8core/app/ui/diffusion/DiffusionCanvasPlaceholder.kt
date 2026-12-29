package com.v8core.app.ui.diffusion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.StatusGreen

@Composable
fun DiffusionCanvasPlaceholder(
    resolutionLabel: String,
    samplerLabel: String,
    steps: Int,
    hasModel: Boolean,
    isGenerating: Boolean,
    progressPercent: Int,
    statusLine: String,
    modifier: Modifier = Modifier,
) {
    val scanProgress = if (isGenerating) {
        val transition = rememberInfiniteTransition(label = "sdScan")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "scanY",
        )
        anim
    } else {
        -1f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(206.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0C0F15))
            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f - 6.dp.toPx()

            // Subtle studio radial glow
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AccentBlue.copy(alpha = if (isGenerating) 0.14f else 0.07f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = minOf(w, h) * 0.65f,
                ),
            )

            // Precision dot-matrix grid
            val step = 18.dp.toPx()
            val dotColor = Color(0xFF283244)
            var x = step
            while (x < w) {
                var y = step
                while (y < h) {
                    drawCircle(color = dotColor, radius = 1.dp.toPx(), center = Offset(x, y))
                    y += step
                }
                x += step
            }

            // Corner viewfinder registration brackets
            val m = 14.dp.toPx()
            val arm = 12.dp.toPx()
            val bracketColor = AccentBlue.copy(alpha = 0.45f)
            val stroke = 1.25.dp.toPx()
            // Top-left
            drawLine(bracketColor, Offset(m, m), Offset(m + arm, m), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(m, m), Offset(m, m + arm), stroke, StrokeCap.Round)
            // Top-right
            drawLine(bracketColor, Offset(w - m, m), Offset(w - m - arm, m), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - m, m), Offset(w - m, m + arm), stroke, StrokeCap.Round)
            // Bottom-left
            drawLine(bracketColor, Offset(m, h - m), Offset(m + arm, h - m), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(m, h - m), Offset(m, h - m - arm), stroke, StrokeCap.Round)
            // Bottom-right
            drawLine(bracketColor, Offset(w - m, h - m), Offset(w - m - arm, h - m), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - m, h - m), Offset(w - m, h - m - arm), stroke, StrokeCap.Round)

            // Geometric studio aperture emblem
            val rOuter = 24.dp.toPx()
            val rInner = 11.dp.toPx()
            drawCircle(
                color = AccentBlue.copy(alpha = 0.28f),
                radius = rOuter,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = AccentBlue.copy(alpha = 0.55f),
                radius = rInner,
                center = Offset(cx, cy),
                style = Stroke(width = 1.2.dp.toPx()),
            )
            // Fine crosshair ticks
            val tick = 6.dp.toPx()
            val gap = rOuter + 4.dp.toPx()
            val tickColor = AccentBlue.copy(alpha = 0.32f)
            drawLine(tickColor, Offset(cx - gap - tick, cy), Offset(cx - gap, cy), 1.dp.toPx())
            drawLine(tickColor, Offset(cx + gap, cy), Offset(cx + gap + tick, cy), 1.dp.toPx())
            drawLine(tickColor, Offset(cx, cy - gap - tick), Offset(cx, cy - gap), 1.dp.toPx())
            drawLine(tickColor, Offset(cx, cy + gap), Offset(cx, cy + gap + tick), 1.dp.toPx())

            // Live denoising scanline while generating
            if (scanProgress >= 0f) {
                val sy = h * scanProgress
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, AccentBlue.copy(alpha = 0.22f), Color.Transparent),
                        startY = sy - 22.dp.toPx(),
                        endY = sy + 22.dp.toPx(),
                    ),
                    topLeft = Offset(0f, (sy - 22.dp.toPx()).coerceAtLeast(0f)),
                    size = androidx.compose.ui.geometry.Size(w, 44.dp.toPx()),
                )
                drawLine(
                    color = AccentBlue.copy(alpha = 0.7f),
                    start = Offset(0f, sy),
                    end = Offset(w, sy),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }

        // Top technical status badges
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "V8 STUDIO · $resolutionLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (isGenerating) "DENOISING $progressPercent%" else if (hasModel) "READY" else "NO MODEL",
                style = MaterialTheme.typography.labelSmall,
                color = if (isGenerating) AccentBlue else if (hasModel) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Bottom metadata & progress overlay
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isGenerating) {
                LinearProgressIndicator(
                    progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = AccentBlue,
                    trackColor = ObsidianCard,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = "$samplerLabel · $steps STEPS · NEON CPU",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
