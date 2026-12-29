package com.v8core.app.ui.models

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.EngineMode
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.StatusAmber
import com.v8core.app.ui.theme.StatusGreen
import java.util.Locale

@Composable
fun ModelsScreen(
    viewModel: ModelsViewModel,
    engineMode: EngineMode,
    activeModel: InstalledModel?,
    isBusy: Boolean,
    onModelLoaded: (ModelKind) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showKindPicker by remember { mutableStateOf(false) }
    var showManualPathDialog by remember { mutableStateOf(false) }
    var showPathsPanel by remember { mutableStateOf(false) }
    var manualPathText by remember { mutableStateOf("/storage/emulated/0/") }
    var pendingImportKind by remember { mutableStateOf(ModelKind.LLM) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.rescan()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val linkFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null && !viewModel.linkFolderFromUri(uri)) {
            showManualPathDialog = true
        }
    }

    val copyImportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.importFolder(uri, pendingImportKind)
        }
    }

    if (showKindPicker) {
        AlertDialog(
            onDismissRequest = { showKindPicker = false },
            title = { Text("Copy via SAF") },
            text = { Text("Choose target type for app-private copy (for non-shared URIs).") },
            confirmButton = {
                TextButton(onClick = {
                    pendingImportKind = ModelKind.LLM
                    showKindPicker = false
                    copyImportPicker.launch(null)
                }) { Text("LLM") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingImportKind = ModelKind.DIFFUSION
                    showKindPicker = false
                    copyImportPicker.launch(null)
                }) { Text("Diffusion") }
            }
        )
    }

    if (showManualPathDialog) {
        AlertDialog(
            onDismissRequest = { showManualPathDialog = false },
            title = { Text("Link Shared Folder") },
            text = {
                OutlinedTextField(
                    value = manualPathText,
                    onValueChange = { manualPathText = it },
                    label = { Text("Absolute folder path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.addCustomRootPath(manualPathText)
                    showManualPathDialog = false
                }) { Text("Link") }
            },
            dismissButton = {
                TextButton(onClick = { showManualPathDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // Slim 48dp header
        Surface(color = ObsidianBg) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Models",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = {
                            if (state.hasAllFilesAccess) {
                                linkFolderPicker.launch(null)
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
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
                            Icon(Icons.Rounded.AddLink, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(14.dp))
                            Text("Link", style = MaterialTheme.typography.labelMedium, color = AccentBlue, maxLines = 1)
                        }
                    }
                    IconButton(onClick = viewModel::rescan, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Rescan", modifier = Modifier.size(19.dp))
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder.copy(alpha = 0.7f))
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact 42dp active engine strip
            item(key = "active_engine", contentType = "status_strip") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianCard,
                    border = BorderStroke(0.5.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isLoaded = engineMode != EngineMode.IDLE
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isLoaded) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                        Spacer(Modifier.width(8.dp))
                        val statusLabel = when (engineMode) {
                            EngineMode.IDLE -> "Engine Idle · NEON"
                            EngineMode.LLM -> "LLM: ${activeModel?.name ?: "loaded"}"
                            EngineMode.DIFFUSION -> "SD: ${activeModel?.name ?: "loaded"}"
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isLoaded) {
                            Surface(
                                onClick = { if (!isBusy) viewModel.unload() },
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianCardHigh,
                                modifier = Modifier.height(28.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Unload", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Filter + collapsed Paths toggle row
            item(key = "filters", contentType = "filters") {
                Row(
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val chips = listOf(
                        ModelFilter.ALL to "All",
                        ModelFilter.LLM to "LLM",
                        ModelFilter.DIFFUSION to "SD"
                    )
                    chips.forEach { (f, label) ->
                        val selected = state.filter == f
                        Surface(
                            onClick = { viewModel.setFilter(f) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) AccentBlueDim else ObsidianCard,
                            modifier = Modifier.height(30.dp)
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
                    Spacer(Modifier.weight(1f))
                    Surface(
                        onClick = { showPathsPanel = !showPathsPanel },
                        shape = RoundedCornerShape(12.dp),
                        color = if (showPathsPanel) AccentBlueDim else ObsidianCard,
                        border = BorderStroke(0.5.dp, ObsidianBorder),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = if (showPathsPanel) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                "Paths",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (showPathsPanel) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Expandable Paths panel (collapsed by default)
            item(key = "paths_panel", contentType = "paths_panel") {
                AnimatedVisibility(visible = showPathsPanel) {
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
                            if (!state.hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Surface(
                                    onClick = {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = AccentBlueDim,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            "Enable All Files Access (in-place)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AccentBlue,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            if (state.hasAllFilesAccess) {
                                Text(
                                    text = "${viewModel.defaultSharedRoot()} (default)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                state.customRoots.sorted().forEach { root ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = root,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { viewModel.removeCustomRoot(root) },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Unlink", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(
                                    onClick = { showManualPathDialog = true },
                                    shape = RoundedCornerShape(10.dp),
                                    color = ObsidianCardHigh,
                                    modifier = Modifier.weight(1f).height(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("+ Path", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                }
                                Surface(
                                    onClick = { if (!state.isImporting && !isBusy) showKindPicker = true },
                                    shape = RoundedCornerShape(10.dp),
                                    color = ObsidianCardHigh,
                                    modifier = Modifier.weight(1f).height(32.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Copy via SAF", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ObsidianCardHigh, RoundedCornerShape(8.dp))
                                    .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = state.adbPath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(state.adbPath)) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy path", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (state.isImporting) {
                item(key = "importing", contentType = "import_progress") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Copying ${state.importFileName}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            LinearProgressIndicator(progress = { state.importProgress }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            state.statusMessage?.let { msg ->
                item(key = "status_msg", contentType = "status_msg") {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { viewModel.clearStatus() }.padding(horizontal = 4.dp)
                    )
                }
            }

            if (state.filteredModels.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No models found. Tap Link or Paths.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(
                    items = state.filteredModels,
                    key = { it.id },
                    contentType = { it.kind.name }
                ) { model ->
                    CompactModelCard(
                        model = model,
                        isActive = activeModel?.id == model.id,
                        isBusy = isBusy,
                        onLoad = { viewModel.loadModel(model, onModelLoaded) },
                        onUnload = viewModel::unload,
                        onDelete = { viewModel.deleteModel(model) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactModelCard(
    model: InstalledModel,
    isActive: Boolean,
    isBusy: Boolean,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    val isGguf = model.backendTag == "GGUF"
    val typeBadge = if (isGguf) {
        "GGUF"
    } else if (model.kind == ModelKind.DIFFUSION) {
        model.autoDiffusionType?.let { DiffusionModelTypes.label(it) } ?: "SD"
    } else {
        "LLM"
    }
    val modeLabel = model.storageMode.label.lowercase(Locale.US)
    val metaLine = buildString {
        append(String.format(Locale.US, "%.1f MB", model.validation.sizeMb))
        if (isGguf) {
            append(" · ")
            append(if (model.kind == ModelKind.DIFFUSION) "SD" else "LLM")
            append(" · ")
            append(model.metadataSummary.ifBlank { "sd.cpp / llama.cpp pending" })
        } else {
            if (model.metadataSummary.isNotBlank()) {
                append(" · ")
                append(model.metadataSummary)
            } else if (!model.validation.isValid) {
                append(" · ")
                append(model.validation.summary)
            }
            append(" · ")
            append(modeLabel)
            if (model.relativeGroup.isNotBlank()) {
                append(" · ")
                append(model.relativeGroup)
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, if (isActive) AccentBlue.copy(alpha = 0.6f) else ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isGguf) Color(0xFF3A2A12) else ObsidianCardHigh
                ) {
                    Text(
                        text = typeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isGguf) StatusAmber else MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                val canLoad = !isGguf && model.validation.isValid && !isBusy && !isActive
                Surface(
                    onClick = { if (canLoad || isGguf) onLoad() },
                    shape = RoundedCornerShape(12.dp),
                    color = when {
                        isActive -> StatusGreen.copy(alpha = 0.18f)
                        isGguf -> ObsidianCardHigh
                        canLoad -> AccentBlue
                        else -> ObsidianCardHigh
                    },
                    modifier = Modifier.height(30.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                isActive -> "Active"
                                isGguf -> "Pending"
                                else -> "Load"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                isActive -> StatusGreen
                                isGguf -> StatusAmber
                                canLoad -> Color(0xFF081426)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1
                        )
                    }
                }
                if (isActive) {
                    Surface(
                        onClick = { if (!isBusy) onUnload() },
                        shape = CircleShape,
                        color = Color(0xFF2B1619),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Unload",
                                tint = Color(0xFFF87171),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { if (!isBusy) onDelete() },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    isGguf -> StatusAmber.copy(alpha = 0.85f)
                    model.validation.isValid -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.error
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
