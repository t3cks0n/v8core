package com.v8core.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.v8core.app.engine.RuntimeConfig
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
    var useMmap by remember(currentConfig) { mutableStateOf(currentConfig.useMmap) }
    var maxNewTokens by remember(currentConfig) { mutableIntStateOf(currentConfig.maxNewTokens) }
    var temperature by remember(currentConfig) { mutableFloatStateOf(currentConfig.temperature) }
    var topP by remember(currentConfig) { mutableFloatStateOf(currentConfig.topP) }
    var systemPrompt by remember(currentConfig) { mutableStateOf(currentConfig.systemPrompt) }
    var diffMemoryMode by remember(currentConfig) { mutableIntStateOf(currentConfig.diffusionMemoryMode) }
    var diffSteps by remember(currentConfig) { mutableIntStateOf(currentConfig.diffusionSteps) }

    fun buildConfig(): RuntimeConfig = currentConfig.copy(
        threads = threads,
        useMmap = useMmap,
        maxNewTokens = maxNewTokens,
        temperature = temperature,
        topP = topP,
        systemPrompt = systemPrompt.trim(),
        diffusionMemoryMode = diffMemoryMode,
        diffusionSteps = diffSteps
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Runtime Settings",
                    style = MaterialTheme.typography.titleLarge
                )
                AssistChip(
                    onClick = {
                        val opt = RuntimeConfig.helioG36Optimal(systemPrompt.trim().ifBlank { RuntimeConfig.DEFAULT_SYSTEM_PROMPT })
                        threads = opt.threads
                        useMmap = opt.useMmap
                        maxNewTokens = opt.maxNewTokens
                        temperature = opt.temperature
                        topP = opt.topP
                        diffMemoryMode = opt.diffusionMemoryMode
                        diffSteps = opt.diffusionSteps
                    },
                    label = { Text("Helio G36 Optimal") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Bolt, contentDescription = null)
                    }
                )
            }

            SettingSliderRow(
                label = "CPU Threads",
                valueText = "$threads",
                value = threads.toFloat(),
                range = 1f..8f,
                steps = 6,
                onValueChange = { threads = it.roundToInt() }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Memory-map weights (use_mmap)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Reduces peak 32-bit RAM footprint",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = useMmap, onCheckedChange = { useMmap = it })
            }

            SettingSliderRow(
                label = "Max New Tokens",
                valueText = "$maxNewTokens",
                value = maxNewTokens.toFloat(),
                range = 64f..2048f,
                steps = 30,
                onValueChange = { maxNewTokens = ((it / 64f).roundToInt() * 64).coerceIn(64, 2048) }
            )

            SettingSliderRow(
                label = "Temperature",
                valueText = String.format(Locale.US, "%.2f", temperature),
                value = temperature,
                range = 0f..1.5f,
                steps = 29,
                onValueChange = { temperature = ((it * 20f).roundToInt() / 20f).coerceIn(0f, 1.5f) }
            )

            SettingSliderRow(
                label = "Top-P",
                valueText = String.format(Locale.US, "%.2f", topP),
                value = topP,
                range = 0.1f..1.0f,
                steps = 17,
                onValueChange = { topP = ((it * 20f).roundToInt() / 20f).coerceIn(0.1f, 1.0f) }
            )

            OutlinedTextField(
                value = systemPrompt,
                onValueChange = { systemPrompt = it },
                label = { Text("System Prompt") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onSave(buildConfig(), false)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !isBusy
                ) {
                    Text("Save")
                }
                if (isLlmLoaded) {
                    Button(
                        onClick = {
                            onSave(buildConfig(), true)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !isBusy
                    ) {
                        Text("Apply & Reload")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSliderRow(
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
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps
        )
    }
}
