package com.v8core.app.ui.settings

import android.os.Build
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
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
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.ObsidianNav
import java.util.Locale
import kotlin.math.roundToInt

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
    var useMmap by remember(currentConfig) { mutableStateOf(currentConfig.useMmap) }
    var maxNewTokens by remember(currentConfig) { mutableIntStateOf(currentConfig.maxNewTokens) }
    var temperature by remember(currentConfig) { mutableFloatStateOf(currentConfig.temperature) }
    var topP by remember(currentConfig) { mutableFloatStateOf(currentConfig.topP) }
    var systemPrompt by remember(currentConfig) { mutableStateOf(currentConfig.systemPrompt) }
    var enableThinking by remember(currentConfig) { mutableStateOf(currentConfig.enableThinking) }
    var immersiveFullscreen by remember(currentConfig) { mutableStateOf(currentConfig.immersiveFullscreen) }
    var diffMemoryMode by remember(currentConfig) { mutableIntStateOf(currentConfig.diffusionMemoryMode) }
    var diffSteps by remember(currentConfig) { mutableIntStateOf(currentConfig.diffusionSteps) }

    fun buildConfig(): RuntimeConfig = currentConfig.copy(
        threads = threads,
        powerMode = powerMode,
        useMmap = useMmap,
        maxNewTokens = maxNewTokens,
        temperature = temperature,
        topP = topP,
        systemPrompt = systemPrompt.trim(),
        enableThinking = enableThinking,
        immersiveFullscreen = immersiveFullscreen,
        diffusionMemoryMode = diffMemoryMode,
        diffusionSteps = diffSteps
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
            // Compact 1-line header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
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
                        val opt = RuntimeConfig.helioG36Optimal(
                            systemPrompt = systemPrompt.trim().ifBlank { RuntimeConfig.DEFAULT_SYSTEM_PROMPT },
                            immersiveFullscreen = immersiveFullscreen
                        )
                        threads = opt.threads
                        powerMode = opt.powerMode
                        useMmap = opt.useMmap
                        maxNewTokens = opt.maxNewTokens
                        temperature = opt.temperature
                        topP = opt.topP
                        enableThinking = opt.enableThinking
                        diffMemoryMode = opt.diffusionMemoryMode
                        diffSteps = opt.diffusionSteps
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = AccentBlueDim,
                    modifier = Modifier.height(30.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(14.dp))
                        Text("G36 Fast", style = MaterialTheme.typography.labelMedium, color = AccentBlue, maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Card 1: Performance
                SettingsCard(title = "Performance") {
                    CompactSliderRow(
                        label = "CPU Threads",
                        valueText = "$threads",
                        value = threads.toFloat(),
                        range = 1f..8f,
                        steps = 6,
                        onValueChange = { threads = it.roundToInt().coerceIn(1, 8) }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Power Mode", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("high" to "High", "normal" to "Normal").forEach { (code, label) ->
                                val selected = powerMode == code
                                Surface(
                                    onClick = { powerMode = code },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 12.dp),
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
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Memory-map weights (use_mmap)", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "OFF = faster on 8 GB RAM; ON = low-RAM devices",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = useMmap, onCheckedChange = { useMmap = it })
                    }
                }

                // Card 2: Sampling
                SettingsCard(title = "Sampling") {
                    CompactSliderRow(
                        label = "Max Tokens",
                        valueText = "$maxNewTokens",
                        value = maxNewTokens.toFloat(),
                        range = 64f..2048f,
                        steps = 0,
                        onValueChange = { maxNewTokens = ((it / 64f).roundToInt() * 64).coerceIn(64, 2048) }
                    )
                    CompactSliderRow(
                        label = "Temperature",
                        valueText = String.format(Locale.US, "%.2f", temperature),
                        value = temperature,
                        range = 0f..1.5f,
                        steps = 0,
                        onValueChange = { temperature = ((it * 20f).roundToInt() / 20f).coerceIn(0f, 1.5f) }
                    )
                    CompactSliderRow(
                        label = "Top-P",
                        valueText = String.format(Locale.US, "%.2f", topP),
                        value = topP,
                        range = 0.1f..1.0f,
                        steps = 0,
                        onValueChange = { topP = ((it * 20f).roundToInt() / 20f).coerceIn(0.1f, 1.0f) }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("System Prompt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianCardHigh, RoundedCornerShape(10.dp))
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

                // Card 3: Display
                SettingsCard(title = "Display") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Immersive Fullscreen", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Hide status & nav bars (swipe edge to reveal)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = immersiveFullscreen, onCheckedChange = { immersiveFullscreen = it })
                    }
                }

                Spacer(Modifier.height(4.dp))
            }

            // Sticky compact bottom action row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = AccentBlue,
                maxLines = 1
            )
            content()
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = ObsidianCardHigh
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier.height(32.dp)
        )
    }
}
