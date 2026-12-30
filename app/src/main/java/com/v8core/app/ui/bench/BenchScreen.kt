package com.v8core.app.ui.bench

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.rounded.ExpandMore
import com.v8core.app.bench.BenchmarkModelGroup
import com.v8core.app.engine.KvCacheQuant
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.v8core.app.bench.BenchmarkPhase
import com.v8core.app.bench.BenchmarkPreset
import com.v8core.app.bench.BenchmarkProgress
import com.v8core.app.bench.BenchmarkRecord
import com.v8core.app.bench.BenchmarkSort
import com.v8core.app.data.InstalledModel
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.ObsidianNav
import com.v8core.app.ui.theme.StatusAmber
import com.v8core.app.ui.theme.StatusGreen
import java.util.Locale

private val BENCH_THREADS = listOf(2, 4, 6, 8)
private val BENCH_REPEATS = listOf(1, 2, 3)
private val BENCH_DYO = listOf(0, 8)
private val DangerRed = Color(0xFFEF4444)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BenchScreen(
    viewModel: BenchViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var showModelPicker by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var groupToDelete by remember { mutableStateOf<BenchmarkModelGroup?>(null) }
    var pendingDeleteRun by remember { mutableStateOf<Pair<BenchmarkRecord, Boolean>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    Box(modifier = modifier.fillMaxSize().background(ObsidianBg)) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // 48dp compact header with statusBarsPadding() ONCE
        Surface(color = ObsidianNav, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Benchmark",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ObsidianCard,
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text(
                            text = "A53 · NEON",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentBlue,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            if (state.records.isNotEmpty()) {
                                clipboard.setText(AnnotatedString(viewModel.exportMarkdown()))
                                viewModel.showToast("Copied Markdown table")
                            } else {
                                viewModel.showToast("No results to copy")
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy Markdown",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = { if (state.records.isNotEmpty()) showClearConfirm = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Clear History",
                            tint = if (state.records.isNotEmpty()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
            }
        }

        // Scrollable content
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "config_card", contentType = "config") {
                BenchConfigCard(
                    state = state,
                    onOpenModelPicker = {
                        viewModel.refreshModels()
                        showModelPicker = true
                    },
                    onSelectPreset = viewModel::selectPreset,
                    onSelectRepeats = viewModel::setRepeats,
                    onSelectThreads = viewModel::setThreads,
                    onSelectDyo = viewModel::setDynamicOption,
                    onSelectKv = viewModel::setKvCacheQuant,
                    onToggleFa = viewModel::toggleFlashAttention,
                    onTogglePin = viewModel::togglePinBigCores
                )
            }

            item(key = "toast_banner", contentType = "toast") {
                AnimatedVisibility(visible = state.toastMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AccentBlueDim,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.clearToast() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.toastMessage.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentBlue,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = AccentBlue,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            item(key = "telemetry_card", contentType = "telemetry") {
                AnimatedVisibility(visible = state.isRunning || state.lastError != null) {
                    LiveTelemetryCard(
                        progress = state.progress,
                        errorMessage = state.lastError,
                        onDismissError = viewModel::dismissError
                    )
                }
            }

            item(key = "leaderboard_header", contentType = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, start = 2.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Models (${state.groupedModels.size}) · ${state.records.size} runs",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BenchmarkSort.entries.forEach { sortOpt ->
                            CompactPill(
                                label = sortOpt.label,
                                selected = state.sort == sortOpt,
                                onClick = { viewModel.setSort(sortOpt) }
                            )
                        }
                    }
                }
            }

            if (state.groupedModels.isEmpty()) {
                item(key = "empty_results", contentType = "empty") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    ) {
                        Text(
                            text = "No benchmark runs yet. Pick an LLM and tap Run Benchmark.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(
                    items = state.groupedModels.mapIndexed { idx, grp -> (idx + 1) to grp },
                    key = { "grp_${it.second.modelName}" },
                    contentType = { "group" }
                ) { (rank, group) ->
                    GroupedBenchmarkModelCard(
                        rank = rank,
                        group = group,
                        maxTg = state.maxTgTps,
                        maxPp = state.maxPpTps,
                        expanded = group.modelName in state.expandedGroupKeys,
                        expandedRecordId = state.expandedRecordId,
                        onToggleGroup = { viewModel.toggleGroupExpanded(group.modelName) },
                        onToggleRecord = { id -> viewModel.toggleExpanded(id) },
                        onDeleteRecord = { run ->
                            pendingDeleteRun = run to (group.runs.size == 1)
                        },
                        onRequestDeleteGroup = {
                            if (group.runs.size > 1) groupToDelete = group
                            else viewModel.deleteGroup(group)
                        }
                    )
                }
            }
        }

        // Pinned bottom action bar
        HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
        Surface(color = ObsidianNav, modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (state.isRunning) viewModel.stopBenchmark() else viewModel.runSelected()
                },
                enabled = state.isRunning || state.selectedModel != null,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isRunning) DangerRed else AccentBlue,
                    contentColor = if (state.isRunning) Color.White else Color(0xFF081426)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .height(42.dp)
            ) {
                Icon(
                    imageVector = if (state.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (state.isRunning) "Stop Benchmark" else "Run Benchmark",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = 66.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = ObsidianCardHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                actionColor = AccentBlue,
                shape = RoundedCornerShape(10.dp)
            )
        }
    }

    pendingDeleteRun?.let { (record, isLastRun) ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRun = null },
            containerColor = ObsidianCardHigh,
            title = {
                Text(
                    if (isLastRun) "Delete last run?" else "Delete benchmark run?",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s · %s (TG %.2f · PP %.2f)",
                            record.modelName,
                            record.configTag,
                            record.avgTgTps,
                            record.avgPpTps
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isLastRun) {
                        Text(
                            text = "This will remove ${record.modelName} from the leaderboard.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DangerRed
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteRun = null
                        viewModel.deleteRecord(record.id)
                        uiScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val res = snackbarHostState.showSnackbar(
                                message = "Deleted ${record.configTag}",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                viewModel.restoreDeletedRecord(record)
                            }
                        }
                    }
                ) { Text("Delete", color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRun = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showModelPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val maxSheetH = (LocalConfiguration.current.screenHeightDp * 0.72f).dp
        ModalBottomSheet(
            onDismissRequest = { showModelPicker = false },
            sheetState = sheetState,
            containerColor = ObsidianNav,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
        ) {
            val view = LocalView.current
            (view.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                LaunchedEffect(dialogWindow) {
                    @Suppress("DEPRECATION")
                    dialogWindow.navigationBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    dialogWindow.statusBarColor = android.graphics.Color.TRANSPARENT
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        dialogWindow.isNavigationBarContrastEnforced = false
                        @Suppress("DEPRECATION")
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
                    .heightIn(max = maxSheetH)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Select Model", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Surface(
                        onClick = {
                            showModelPicker = false
                            viewModel.runAllSmall()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = AccentBlueDim
                    ) {
                        Text(
                            text = "Run All <= 1.5 GB",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentBlue,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                if (state.availableModels.isEmpty()) {
                    Text(
                        text = "No valid MNN LLM models found. Check the Models tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = state.availableModels, key = { it.id }) { model ->
                            val isGguf = model.backendTag.equals("GGUF", ignoreCase = true)
                            val selected = model.path == state.selectedModel?.path
                            val sizeMb = model.validation.sizeMb
                            val vaColor = when {
                                sizeMb < 1536f -> StatusGreen
                                sizeMb <= 2560f -> StatusAmber
                                else -> DangerRed
                            }
                            val sizeLabel = if (sizeMb >= 1024f) {
                                String.format(Locale.US, "%.2f GB", sizeMb / 1024f)
                            } else {
                                String.format(Locale.US, "%.0f MB", sizeMb)
                            }
                            val vaLabel = when {
                                sizeMb < 1536f -> "32-bit Safe"
                                sizeMb <= 2560f -> "Tight VA"
                                else -> "Heavy VA"
                            }
                            Surface(
                                onClick = {
                                    if (model.validation.isValid) {
                                        viewModel.selectModel(model)
                                        showModelPicker = false
                                    }
                                },
                                enabled = model.validation.isValid,
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) AccentBlueDim else ObsidianCard,
                                border = BorderStroke(
                                    width = if (selected) 1.dp else 0.5.dp,
                                    color = if (selected) AccentBlue else if (isGguf) StatusAmber.copy(alpha = 0.35f) else ObsidianBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = AccentBlue,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .background(vaColor.copy(alpha = 0.25f), CircleShape)
                                                    .border(1.dp, vaColor, CircleShape)
                                            )
                                        }
                                        Text(
                                            text = model.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isGguf) Color(0xFF3A2A12) else ObsidianCardHigh
                                        ) {
                                            Text(
                                                text = if (isGguf) "llama.cpp" else "MNN",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isGguf) StatusAmber else AccentBlue,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "$sizeLabel · $vaLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = vaColor
                                        )
                                        if (model.relativeGroup.isNotBlank()) {
                                            Text(
                                                text = "· ${model.relativeGroup}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    groupToDelete?.let { grp ->
        AlertDialog(
            onDismissRequest = { groupToDelete = null },
            containerColor = ObsidianCardHigh,
            title = { Text("Delete ${grp.runs.size} runs?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "Removes all saved benchmark runs for ${grp.modelName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteGroup(grp)
                        groupToDelete = null
                    }
                ) { Text("Delete", color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { groupToDelete = null }) { Text("Cancel") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = ObsidianCardHigh,
            title = { Text("Clear benchmark history?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "Removes all ${state.records.size} saved result(s) from this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllRecords()
                        showClearConfirm = false
                    }
                ) {
                    Text("Clear", color = DangerRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun BenchConfigCard(
    state: BenchUiState,
    onOpenModelPicker: () -> Unit,
    onSelectPreset: (BenchmarkPreset) -> Unit,
    onSelectRepeats: (Int) -> Unit,
    onSelectThreads: (Int) -> Unit,
    onSelectDyo: (Int) -> Unit,
    onSelectKv: (KvCacheQuant) -> Unit,
    onToggleFa: () -> Unit,
    onTogglePin: () -> Unit
) {
    val cfg = state.config
    val isGgufSelected = state.selectedModel?.backendTag.equals("GGUF", ignoreCase = true)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Target Model row
            Surface(
                onClick = onOpenModelPicker,
                enabled = !state.isRunning,
                shape = RoundedCornerShape(10.dp),
                color = ObsidianCardHigh,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isGgufSelected) Color(0xFF3A2A12) else AccentBlueDim
                    ) {
                        Text(
                            text = if (isGgufSelected) "GGUF" else "MNN",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isGgufSelected) StatusAmber else AccentBlue,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.selectedModel?.name ?: "Select MNN LLM",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        state.selectedModel?.let { m ->
                            val dotColor = when {
                                m.validation.sizeMb < 1536f -> StatusGreen
                                m.validation.sizeMb <= 2560f -> StatusAmber
                                else -> DangerRed
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(modifier = Modifier.size(6.dp).background(dotColor, CircleShape))
                                Text(
                                    text = String.format(Locale.US, "%.0f MB", m.validation.sizeMb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Workload presets (stacked 2-line pills — zero horizontal clipping on 360dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BenchmarkPreset.entries.forEach { preset ->
                    val selected = cfg.preset == preset
                    val caption = "${preset.ppTarget}/${preset.tgTarget}"
                    val title = when (preset) {
                        BenchmarkPreset.QUICK -> "Quick"
                        BenchmarkPreset.STANDARD -> "Std"
                        BenchmarkPreset.HEAVY -> "Heavy"
                    }
                    Surface(
                        onClick = { onSelectPreset(preset) },
                        enabled = !state.isRunning,
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) AccentBlueDim else ObsidianCardHigh,
                        border = BorderStroke(
                            width = if (selected) 1.dp else 0.5.dp,
                            color = if (selected) AccentBlue else ObsidianBorder
                        ),
                        modifier = Modifier.weight(1f).height(42.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = caption,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) AccentBlue.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Repeats row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Repeats", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BENCH_REPEATS.forEach { rep ->
                        CompactPill(
                            label = "${rep}x",
                            selected = cfg.repeats == rep,
                            enabled = !state.isRunning,
                            onClick = { onSelectRepeats(rep) }
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

            // Runtime row: Threads, dyo, Pin A53
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Threads", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BENCH_THREADS.forEach { t ->
                        CompactPill(
                            label = "$t",
                            selected = cfg.threads == t,
                            enabled = !state.isRunning,
                            onClick = { onSelectThreads(t) }
                        )
                    }
                }
            }

            if (isGgufSelected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("KV", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        KvCacheQuant.entries.forEach { q ->
                            CompactPill(
                                label = q.label,
                                selected = cfg.kvCacheQuant.equals(q.cliArg, ignoreCase = true),
                                enabled = !state.isRunning,
                                onClick = { onSelectKv(q) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        CompactPill(
                            label = "FA",
                            selected = cfg.flashAttention || !cfg.kvCacheQuant.equals("f16", ignoreCase = true),
                            enabled = !state.isRunning,
                            onClick = onToggleFa
                        )
                        CompactPill(
                            label = if (cfg.pinBigCores) "A53" else "any",
                            selected = cfg.pinBigCores,
                            enabled = !state.isRunning,
                            onClick = onTogglePin
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("dyo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BENCH_DYO.forEach { dyo ->
                            CompactPill(
                                label = "$dyo",
                                selected = cfg.dynamicOption == dyo,
                                enabled = !state.isRunning,
                                onClick = { onSelectDyo(dyo) }
                            )
                        }
                    }
                    CompactPill(
                        label = if (cfg.pinBigCores) "Pin A53: ON" else "Pin A53: OFF",
                        selected = cfg.pinBigCores,
                        enabled = !state.isRunning,
                        onClick = onTogglePin
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTelemetryCard(
    progress: BenchmarkProgress,
    errorMessage: String?,
    onDismissError: () -> Unit
) {
    val pulse = if (progress.isActive) {
        val transition = rememberInfiniteTransition(label = "benchPulse")
        val alpha by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dotAlpha"
        )
        alpha
    } else {
        1f
    }

    val dotColor = when {
        errorMessage != null || progress.phase == BenchmarkPhase.ERROR -> DangerRed
        progress.phase == BenchmarkPhase.DONE -> StatusGreen
        progress.phase == BenchmarkPhase.LOADING || progress.phase == BenchmarkPhase.UNLOADING -> StatusAmber
        else -> AccentBlue
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, dotColor.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(pulse)
                        .background(dotColor, CircleShape)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (errorMessage != null) errorMessage else progress.statusLine.ifBlank { progress.phase.label },
                    style = MaterialTheme.typography.labelSmall,
                    color = dotColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (errorMessage != null) {
                    IconButton(onClick = onDismissError, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = dotColor, modifier = Modifier.size(14.dp))
                    }
                }
            }

            if (progress.isActive) {
                val frac = if (progress.phase == BenchmarkPhase.RUNNING_DECODE && progress.targetTgTokens > 0) {
                    (progress.genTokensSoFar.toFloat() / progress.targetTgTokens).coerceIn(0f, 1f)
                } else {
                    null
                }
                if (frac != null) {
                    LinearProgressIndicator(
                        progress = { frac },
                        color = AccentBlue,
                        trackColor = ObsidianCardHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = dotColor,
                        trackColor = ObsidianCardHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatTile("PP t/s", String.format(Locale.US, "%.2f", progress.livePpTps), StatusGreen, Modifier.weight(1f))
                StatTile("TG t/s", String.format(Locale.US, "%.2f", progress.liveTgTps), AccentBlue, Modifier.weight(1f))
                StatTile("RSS MB", "${progress.liveRssMb}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                StatTile("VSZ MB", "${progress.liveVszMb}", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(ObsidianBg, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(text = value, style = MaterialTheme.typography.titleSmall, color = valueColor, maxLines = 1)
    }
}

@Composable
private fun GroupedBenchmarkModelCard(
    rank: Int,
    group: BenchmarkModelGroup,
    maxTg: Float,
    maxPp: Float,
    expanded: Boolean,
    expandedRecordId: String?,
    onToggleGroup: () -> Unit,
    onToggleRecord: (String) -> Unit,
    onDeleteRecord: (BenchmarkRecord) -> Unit,
    onRequestDeleteGroup: () -> Unit
) {
    val tgRatio = (group.bestTgRun.avgTgTps / maxTg).coerceIn(0.05f, 1f)
    val ppRatio = (group.bestPpRun.avgPpTps / maxPp).coerceIn(0.05f, 1f)
    val accent = if (group.isGguf) StatusAmber else AccentBlue
    val badgeBg = if (group.isGguf) Color(0xFF3A2A12) else AccentBlueDim
    val chevronAngle by animateFloatAsState(if (expanded) 180f else 0f, label = "grpChevron")

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, if (group.isGguf) StatusAmber.copy(alpha = 0.28f) else ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleGroup)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                    Text(
                        text = "#$rank",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = group.modelName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                    Text(
                        text = if (group.isGguf) "GGUF" else "MNN",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
                Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                    Text(
                        text = "${group.runs.size} run${if (group.runs.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp).rotate(chevronAngle)
                )
                IconButton(
                    onClick = onRequestDeleteGroup,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete group",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HeroMetricColumn(
                    label = "TG",
                    value = String.format(Locale.US, "%.2f", group.bestTgRun.avgTgTps),
                    caption = "best @ ${group.bestTgRun.shortConfigTag}",
                    ratio = tgRatio,
                    color = AccentBlue,
                    modifier = Modifier.weight(1f)
                )
                HeroMetricColumn(
                    label = "PP",
                    value = String.format(Locale.US, "%.2f", group.bestPpRun.avgPpTps),
                    caption = "best @ ${group.bestPpRun.shortConfigTag}",
                    ratio = ppRatio,
                    color = StatusGreen,
                    modifier = Modifier.weight(1f)
                )
            }

            val baseFooter = String.format(
                Locale.US,
                "Best Load %.1fs · RSS %d MB · %.0f MB",
                group.bestLoadMs / 1000f,
                group.minRssMb,
                group.modelSizeMb
            )
            val footerText = if (!expanded && group.runs.size > 1) {
                "$baseFooter · Tap to expand"
            } else {
                baseFooter
            }
            Text(
                text = footerText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                    group.runs.forEach { run ->
                        val isWinner = run.id == group.bestTgRun.id
                        val runExpanded = expandedRecordId == run.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(ObsidianBg)
                                .border(
                                    0.5.dp,
                                    if (isWinner) AccentBlue.copy(alpha = 0.45f) else ObsidianBorder,
                                    RoundedCornerShape(9.dp)
                                )
                                .clickable { onToggleRecord(run.id) }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isWinner) {
                                    Box(modifier = Modifier.size(6.dp).background(AccentBlue, CircleShape))
                                }
                                Text(
                                    text = run.configTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isWinner) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = String.format(Locale.US, "TG %.2f", run.avgTgTps),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AccentBlue,
                                    maxLines = 1
                                )
                                Text(
                                    text = String.format(Locale.US, "PP %.2f", run.avgPpTps),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StatusGreen,
                                    maxLines = 1
                                )
                                IconButton(onClick = { onDeleteRecord(run) }, modifier = Modifier.size(20.dp)) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Delete run",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Load %.1fs · RSS %d MB · VSZ %d MB",
                                    run.loadMs / 1000f,
                                    run.peakRssMb,
                                    run.peakVszMb
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            AnimatedVisibility(visible = runExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    run.samples.forEach { s ->
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "Sample %d: PP %.2f | TG %.2f | TTFT %dms | %d/%d tok",
                                                s.runIndex, s.ppTps, s.tgTps, s.ttftMs, s.promptTokens, s.genTokens
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetricColumn(
    label: String,
    value: String,
    caption: String,
    ratio: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(ObsidianBg, RoundedCornerShape(9.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$value t/s",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = color,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(ObsidianCardHigh)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CompactPill(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) AccentBlueDim else ObsidianCardHigh,
        modifier = modifier.height(28.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    selected -> AccentBlue
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
