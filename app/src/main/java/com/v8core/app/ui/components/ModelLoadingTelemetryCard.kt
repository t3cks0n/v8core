package com.v8core.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v8core.app.engine.EngineLoadState
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import java.util.Locale

private val LlamaAmber = Color(0xFFF59E0B)
private val LlamaAmberDim = Color(0xFF3A2A12)
private val CancelRed = Color(0xFFF87171)

@Composable
fun ModelLoadingTelemetryCard(
    loadState: EngineLoadState,
    onCancel: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isLlama = loadState.backend.equals("llama.cpp", ignoreCase = true)
    val accent = if (isLlama) LlamaAmber else AccentBlue
    val accentDim = if (isLlama) LlamaAmberDim else AccentBlueDim

    val transition = rememberInfiniteTransition(label = "loadPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(650), repeatMode = RepeatMode.Reverse),
        label = "dotPulse"
    )

    val elapsedSec = loadState.elapsedMs / 1000f
    val hasProgress = loadState.liveRssMb > 0 && loadState.expectedSizeMb > 0f
    val progressFrac = if (hasProgress) {
        (loadState.liveRssMb / loadState.expectedSizeMb).coerceIn(0.08f, 0.96f)
    } else {
        null
    }

    val memLine = buildString {
        if (loadState.expectedSizeMb > 0f) {
            append(String.format(Locale.US, "RSS %d / %.0f MB", loadState.liveRssMb, loadState.expectedSizeMb))
        } else {
            append("RSS ${loadState.liveRssMb} MB")
        }
        if (loadState.liveVszMb > 0) append(" · VSZ ${loadState.liveVszMb} MB")
        if (loadState.configSummary.isNotBlank()) append(" · ${loadState.configSummary}")
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 7.dp)
        ) {
            // Row 1: Dot + Model name + Backend pill + Cancel pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(pulse)
                        .background(accent, CircleShape)
                )
                Text(
                    text = loadState.modelName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(shape = RoundedCornerShape(6.dp), color = accentDim) {
                    Text(
                        text = loadState.backend,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF2B1619),
                    modifier = Modifier
                        .height(26.dp)
                        .clickable(onClick = onCancel)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelSmall,
                            color = CancelRed,
                            maxLines = 1
                        )
                    }
                }
            }

            // Row 2: 4dp progress bar (RSS vs expected size, or indeterminate)
            if (progressFrac != null) {
                LinearProgressIndicator(
                    progress = { progressFrac },
                    color = accent,
                    trackColor = ObsidianCardHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            } else {
                LinearProgressIndicator(
                    color = accent,
                    trackColor = ObsidianCardHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }

            // Row 3: Phase & elapsed
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = loadState.phase,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = String.format(Locale.US, "%.1fs", elapsedSec),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            // Row 4: RSS / VSZ / config
            Text(
                text = memLine,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Row 5: Terminal log line
            if (loadState.latestLogLine.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianBg, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "> ${loadState.latestLogLine}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
