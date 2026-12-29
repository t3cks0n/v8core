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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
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
    val pulseAlpha = if (isGenerating) {
        val transition = rememberInfiniteTransition(label = "sdPulse")
        val anim by transition.animateFloat(
            initialValue = 0.08f,
            targetValue = 0.22f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "glow",
        )
        anim
    } else {
        0.07f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(184.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E121A), Color(0xFF0A0D13)),
                ),
            )
            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
    ) {
        // Soft centered studio ambient glow + ultra-clean emblem (zero corner brackets, zero dot clutter)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height * 0.44f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(AccentBlue.copy(alpha = pulseAlpha), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.72f,
                ),
            )
            drawCircle(
                color = AccentBlue.copy(alpha = 0.16f),
                radius = 28.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = AccentBlue.copy(alpha = 0.34f),
                radius = 15.dp.toPx(),
                center = center,
                style = Stroke(width = 1.2.dp.toPx()),
            )
            drawCircle(
                color = AccentBlue.copy(alpha = if (isGenerating) 0.85f else 0.45f),
                radius = 3.dp.toPx(),
                center = center,
            )
        }

        // Clean centered status pill at bottom (mathematically spaced, zero overlap)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isGenerating) {
                LinearProgressIndicator(
                    progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = AccentBlue,
                    trackColor = ObsidianCardHigh,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianCard.copy(alpha = 0.88f),
                    border = androidx.compose.foundation.BorderStroke(0.5.dp, ObsidianBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (hasModel) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant),
                        )
                        Text(
                            text = "$resolutionLabel · $samplerLabel · ${steps}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
