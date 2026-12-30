package com.v8core.app.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.v8core.app.engine.KvCacheQuant
import com.v8core.app.engine.MmapMode
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.ui.components.PrecisionSlider
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianNav
import java.util.Locale
import kotlin.math.roundToInt

private val THREAD_OPTIONS = listOf(2, 4, 6, 8)
private val DYO_OPTIONS = listOf(0, 8)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    currentConfig: RuntimeConfig,
    isLlmLoaded: Boolean,
    onDismiss: () -> Unit,
    onSaveAndApply: (RuntimeConfig, Boolean) -> Unit,
    onSavedFeedback: (String) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialConfig = remember { currentConfig }
    var draft by remember { mutableStateOf(currentConfig) }
    var committed by remember { mutableStateOf(false) }
    val hasChanges = draft != initialConfig
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.78f).dp

    fun commitAndDismiss() {
        if (committed) return
        committed = true
        if (hasChanges) {
            val cleaned = draft.copy(systemPrompt = draft.systemPrompt.trim())
            onSaveAndApply(cleaned, false)
            onSavedFeedback(if (isLlmLoaded) "Settings saved · Reload model to apply" else "Settings saved")
        }
        onDismiss()
    }

    LaunchedEffect(currentConfig) {
        if (!hasChanges && !committed) {
            draft = currentConfig
        }
    }

    ModalBottomSheet(
        onDismissRequest = { commitAndDismiss() },
        sheetState = sheetState,
        containerColor = ObsidianNav,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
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
                .heightIn(max = maxSheetHeight)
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
                        draft = draft.copy(
                            threads = 4,
                            dynamicOption = 8,
                            pinBigCores = true,
                            verboseTelemetry = true
                        )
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
                Spacer(Modifier.width(6.dp))
                Surface(
                    onClick = { commitAndDismiss() },
                    shape = RoundedCornerShape(14.dp),
                    color = if (hasChanges) AccentBlue else ObsidianCard,
                    modifier = Modifier.height(32.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (hasChanges) "Save" else "Done",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (hasChanges) Color(0xFF081426) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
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
                                    selected = draft.threads == count,
                                    onClick = { draft = draft.copy(threads = count) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("Dynamic Quant (dyo)", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "8 = faster ARM int8 dequant · 0 = off",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            DYO_OPTIONS.forEach { dyo ->
                                SegmentedPill(
                                    label = "$dyo",
                                    selected = draft.dynamicOption == dyo,
                                    onClick = { draft = draft.copy(dynamicOption = dyo) }
                                )
                            }
                        }
                    }
                    ToggleRow(
                        title = "Pin Big Cores (A53 2.2GHz)",
                        caption = "Lock mnn-server threads to fast cluster",
                        checked = draft.pinBigCores,
                        onCheckedChange = { draft = draft.copy(pinBigCores = it) }
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

                SectionBlock(title = "KV CACHE & CONTEXT") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("KV Cache", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "Q8_0 halves KV RAM & speeds long ctx (llama.cpp)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            KvCacheQuant.entries.forEach { q ->
                                SegmentedPill(
                                    label = q.label,
                                    selected = draft.kvCacheQuant == q,
                                    onClick = {
                                        draft = draft.copy(
                                            kvCacheQuant = q,
                                            flashAttention = if (q != KvCacheQuant.F16) true else draft.flashAttention
                                        )
                                    }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Context", style = MaterialTheme.typography.bodySmall)
                            if (draft.contextSize >= 4096 && draft.kvCacheQuant == KvCacheQuant.F16) {
                                Text(
                                    text = "Use Q8_0/Q4_0 KV for 4K+ on 32-bit",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = com.v8core.app.ui.theme.StatusAmber,
                                    maxLines = 1
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(2048 to "2K", 4096 to "4K", 8192 to "8K").forEach { (sz, lbl) ->
                                SegmentedPill(
                                    label = lbl,
                                    selected = draft.contextSize == sz,
                                    onClick = { draft = draft.copy(contextSize = sz) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Prefill Threads (-tb)", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "6–8 speeds prompt prefill; 4 keeps A53 pin",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(4, 6, 8).forEach { tb ->
                                SegmentedPill(
                                    label = "$tb",
                                    selected = draft.prefillThreads == tb,
                                    onClick = { draft = draft.copy(prefillThreads = tb) }
                                )
                            }
                        }
                    }
                    ToggleRow(
                        title = "Flash Attention",
                        caption = "Required for quantized V-cache (llama.cpp)",
                        checked = draft.flashAttention || draft.kvCacheQuant != KvCacheQuant.F16,
                        onCheckedChange = { enabled ->
                            draft = draft.copy(
                                flashAttention = enabled,
                                kvCacheQuant = if (!enabled) KvCacheQuant.F16 else draft.kvCacheQuant
                            )
                        }
                    )
                    ToggleRow(
                        title = "Multi-Turn KV Reuse",
                        caption = "Skips re-prefilling chat history on follow-up turns",
                        checked = draft.kvPrefixReuse,
                        onCheckedChange = { draft = draft.copy(kvPrefixReuse = it) }
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

                SectionBlock(title = "SAMPLING") {
                    PrecisionSliderRow(
                        label = "Max Tokens",
                        valueText = "${draft.maxNewTokens}",
                        value = draft.maxNewTokens.toFloat(),
                        range = 64f..2048f,
                        onValueChange = { v ->
                            draft = draft.copy(maxNewTokens = ((v / 64f).roundToInt() * 64).coerceIn(64, 2048))
                        }
                    )
                    PrecisionSliderRow(
                        label = "Temperature",
                        valueText = String.format(Locale.US, "%.2f", draft.temperature),
                        value = draft.temperature,
                        range = 0f..1.5f,
                        onValueChange = { v ->
                            draft = draft.copy(temperature = ((v * 20f).roundToInt() / 20f).coerceIn(0f, 1.5f))
                        }
                    )
                    PrecisionSliderRow(
                        label = "Top-P",
                        valueText = String.format(Locale.US, "%.2f", draft.topP),
                        value = draft.topP,
                        range = 0.1f..1.0f,
                        onValueChange = { v ->
                            draft = draft.copy(topP = ((v * 20f).roundToInt() / 20f).coerceIn(0.1f, 1.0f))
                        }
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
                                value = draft.systemPrompt,
                                onValueChange = { draft = draft.copy(systemPrompt = it) },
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

                SectionBlock(title = "INTERFACE") {
                    ToggleRow(
                        title = "Verbose Telemetry",
                        caption = "Show PP/TG tok/s, TTFT, ETA & RSS",
                        checked = draft.verboseTelemetry,
                        onCheckedChange = { draft = draft.copy(verboseTelemetry = it) }
                    )
                    ToggleRow(
                        title = "Immersive Fullscreen",
                        caption = "Hide status & nav bars",
                        checked = draft.immersiveFullscreen,
                        onCheckedChange = { draft = draft.copy(immersiveFullscreen = it) }
                    )
                    ToggleRow(
                        title = "Local Debug Bridge (127.0.0.1:19446)",
                        caption = "Loopback HTTP control for adb forward",
                        checked = draft.debugServerEnabled,
                        onCheckedChange = { draft = draft.copy(debugServerEnabled = it) }
                    )
                    ToggleRow(
                        title = "Block Screenshots in Incognito",
                        caption = "Applies FLAG_SECURE (hides recents & blanks scrcpy)",
                        checked = draft.incognitoBlockScreenshots,
                        onCheckedChange = { draft = draft.copy(incognitoBlockScreenshots = it) }
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
            Surface(
                color = ObsidianNav,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (hasChanges) {
                            "Unsaved changes · Swipe down or tap Save"
                        } else {
                            "Changes auto-save when you swipe down"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasChanges) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
