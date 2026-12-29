package com.v8core.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianCardHigh

/**
 * Sleek 4dp-track precision slider (replaces chunky M3 expressive slider with end-dots).
 */
@Composable
fun PrecisionSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeColor: Color = AccentBlue,
    trackColor: Color = ObsidianCardHigh,
) {
    val currentRange by rememberUpdatedState(valueRange)
    val currentCallback by rememberUpdatedState(onValueChange)
    var isDragging by remember { mutableStateOf(false) }

    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
        .coerceIn(0f, 1f)

    fun updateFromX(x: Float, width: Float) {
        if (!enabled || width <= 0f) return
        val pad = 10f
        val usable = (width - pad * 2f).coerceAtLeast(1f)
        val f = ((x - pad) / usable).coerceIn(0f, 1f)
        val v = currentRange.start + f * (currentRange.endInclusive - currentRange.start)
        currentCallback(v)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    updateFromX(offset.x, size.width.toFloat())
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        updateFromX(offset.x, size.width.toFloat())
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        updateFromX(change.position.x, size.width.toFloat())
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(28.dp)) {
            val trackHeight = 4.dp.toPx()
            val thumbRadius = (if (isDragging) 8.dp else 6.5.dp).toPx()
            val pad = 9.dp.toPx()
            val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
            val cy = size.height / 2f
            val thumbX = pad + usableW * fraction

            val active = if (enabled) activeColor else activeColor.copy(alpha = 0.35f)

            // Inactive track
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(pad, cy - trackHeight / 2f),
                size = Size(usableW, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )
            // Active fill
            drawRoundRect(
                color = active,
                topLeft = Offset(pad, cy - trackHeight / 2f),
                size = Size((thumbX - pad).coerceAtLeast(0f), trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )
            // Subtle drag halo
            if (isDragging) {
                drawCircle(
                    color = active.copy(alpha = 0.22f),
                    radius = 14.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
            }
            // Crisp circular thumb with dark ring
            drawCircle(
                color = ObsidianBg,
                radius = thumbRadius + 1.5.dp.toPx(),
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = active,
                radius = thumbRadius,
                center = Offset(thumbX, cy),
            )
        }
    }
}
