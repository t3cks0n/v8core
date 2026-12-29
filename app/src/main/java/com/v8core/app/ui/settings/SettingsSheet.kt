package com.v8core.app.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.v8core.app.engine.MmapMode
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.ui.components.PrecisionSlider
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.ObsidianNav
import java.util.Locale
import kotlin.math.roundToInt

private val THREAD_OPTIONS = listOf(2, 4, 6, 8)
private val POWER_OPTIONS = listOf("high" to "High", "normal" to "Normal")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    currentConfig: RuntimeConfig,
    isLlmLoaded: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (RuntimeConfig, Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var threads by remember(currentConfig) { mutableIntStateOf(currentConfig.threads) }
    var powerMode by remember(currentConfig) { mutableStateOf(currentConfig.powerMode) }
    var mmapMode by remember(currentConfig) { mutableStateOf(currentConfig.mmapMode) }
    var maxNewTokens by remember(currentConfig) { mutableIntStateOf(currentConfig.maxNewTokens) }
    var temperature by remember(currentConfig) { mutableFloatStateOf(currentConfig.temperature) }
    var topP by remember(currentConfig) { mutableFloatStateOf(currentConfig.topP) }
    var systemPrompt by remember(currentConfig) { mutableStateOf(currentConfig.systemPrompt) }
    var verboseTelemetry by remember(currentConfig) { mutableStateOf(currentConfig.verboseTelemetry) }
    var immersiveFullscreen by remember(currentConfig) { mutableStateOf(currentConfig.immersiveFullscreen) }

    fun buildConfig(): RuntimeConfig = currentConfig.copy(
        threads = threads,
        powerMode = powerMode,
        mmapMode = mmapMode,
        maxNewTokens = maxNewTokens,
        temperature = temperature,
        topP = topP,
        systemPrompt = systemPrompt.trim(),
        verboseTelemetry = verboseTelemetry,
        immersiveFullscreen = immersiveFullscreen
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianNav
    ) {
        val view = LocalView.current
        (view.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
            LaunchedEffect(dialogWindow) {
                dialogWindow.navigationBarColor = android.graphics.Color.TRANSPARENT
                dialogWindow.statusBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    dialogWindow.isNavigationBarContrastEnforced = false
                    dialogWindow.isStatusBarContrastEnforced = false
                }
            }
            SideEffect {
                val controller = WindowCompat.getInsetsController(dialogWindow, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Flat 1-line header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Runtime",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = {
                        threads = 4
                        powerMode = "high"
                        mmapMode = MmapMode.AUTO
                        verboseTelemetry = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = AccentBlueDim,
                    modifier = Modifier.height(28.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(13.dp))
                        Text("G36 Auto", style = MaterialTheme.typography.labelMedium, color = AccentBlue, maxLines = 1)
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                // SECTION 1: ENGINE
                SectionBlock(title = "ENGINE") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("CPU Threads", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            THREAD_OPTIONS.forEach { count ->
                                SegmentedPill(
                                    label = "$count",
                                    selected = threads == count,
                                    onClick = { threads = count }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Power Mode", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            POWER_OPTIONS.forEach { (code, label) ->
                                SegmentedPill(
                                    label = label,
                                    selected = powerMode == code,
                                    onClick = { powerMode = code }
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Weight mmap", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MmapMode.entries.forEach { mode ->
                                    SegmentedPill(
                                        label = mode.label,
                                        selected = mmapMode == mode,
                                        onClick = { mmapMode = mode }
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Auto: RAM < 1.4 GB, mmap >= 1.4 GB (prevents 4B crashes)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

                // SECTION 2: SAMPLING
                SectionBlock(title = "SAMPLING") {
                    PrecisionSliderRow(
                        label = "Max Tokens",
                        valueText = "$maxNewTokens",
                        value = maxNewTokens.toFloat(),
                        range = 64f..2048f,
                        onValueChange = { maxNewTokens = ((it / 64f).roundToInt() * 64).coerceIn(64, 2048) }
                    )
                    PrecisionSliderRow(
                        label = "Temperature",
                        valueText = String.format(Locale.US, "%.2f", temperature),
                        value = temperature,
                        range = 0f..1.5f,
                        onValueChange = { temperature = ((it * 20f).roundToInt() / 20f).coerceIn(0f, 1.5f) }
                    )
                    PrecisionSliderRow(
                        label = "Top-P",
                        valueText = String.format(Locale.US, "%.2f", topP),
                        value = topP,
                        range = 0.1f..1.0f,
                        onValueChange = { topP = ((it * 20f).roundToInt() / 20f).coerceIn(0.1f, 1.0f) }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "System Prompt",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianCard, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            BasicTextField(
                                value = systemPrompt,
                                onValueChange = { systemPrompt = it },
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(AccentBlue),
                                minLines = 2,
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

                // SECTION 3: INTERFACE
                SectionBlock(title = "INTERFACE") {
                    ToggleRow(
                        title = "Verbose Telemetry",
                        caption = "Show PP/TG tok/s, TTFT, ETA & RSS",
                        checked = verboseTelemetry,
                        onCheckedChange = { verboseTelemetry = it }
                    )
                    ToggleRow(
                        title = "Immersive Fullscreen",
                        caption = "Hide status & nav bars",
                        checked = immersiveFullscreen,
                        onCheckedChange = { immersiveFullscreen = it }
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

            // Sticky compact action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = {
                        if (!isBusy) {
                            onSave(buildConfig(), false)
                            onDismiss()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianCardHigh,
                    modifier = Modifier.weight(1f).height(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Save", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
                if (isLlmLoaded) {
                    Button(
                        onClick = {
                            onSave(buildConfig(), true)
                            onDismiss()
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBlue,
                            contentColor = Color(0xFF081426)
                        ),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("Apply & Reload", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionBlock(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = AccentBlue
        )
        content()
    }
}

@Composable
private fun SegmentedPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) AccentBlueDim else ObsidianCard,
        modifier = Modifier.height(30.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PrecisionSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCard) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        PrecisionSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    caption: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodySmall)
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
