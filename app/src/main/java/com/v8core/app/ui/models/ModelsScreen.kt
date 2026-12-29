package com.v8core.app.ui.models

import android.Manifest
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.EngineMode
import com.v8core.app.hf.HfBrowseCategory
import com.v8core.app.hf.HfDownloadState
import com.v8core.app.hf.HfDownloadStatus
import com.v8core.app.hf.HfRepoSummary
import com.v8core.app.hf.HfRepoTree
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
    var showHfSettingsDialog by remember { mutableStateOf(false) }
    var manualPathText by remember { mutableStateOf("/storage/emulated/0/") }
    var pendingImportKind by remember { mutableStateOf(ModelKind.LLM) }
    var pendingHfTree by remember { mutableStateOf<HfRepoTree?>(null) }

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

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        pendingHfTree?.let { tree ->
            pendingHfTree = null
            viewModel.startHfDownload(tree)
        }
    }

    fun triggerHfDownload(tree: HfRepoTree) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingHfTree = tree
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startHfDownload(tree)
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

    if (showHfSettingsDialog) {
        var tokenDraft by remember(state.hfToken) { mutableStateOf(state.hfToken) }
        var endpointDraft by remember(state.hfEndpoint) { mutableStateOf(state.hfEndpoint) }
        AlertDialog(
            onDismissRequest = { showHfSettingsDialog = false },
            title = { Text("Hugging Face Hub") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("Token (optional hf_...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = endpointDraft,
                        onValueChange = { endpointDraft = it },
                        label = { Text("Mirror Endpoint") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.saveHfSettings(tokenDraft, endpointDraft)
                    showHfSettingsDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showHfSettingsDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // Slim 48dp header with Local | Hub toggle
        Surface(color = ObsidianBg) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(15.dp),
                        color = ObsidianCard,
                        border = BorderStroke(0.5.dp, ObsidianBorder),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Row(modifier = Modifier.padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            ModelsPane.entries.forEach { pane ->
                                val selected = state.pane == pane
                                Surface(
                                    onClick = { viewModel.setPane(pane) },
                                    shape = RoundedCornerShape(13.dp),
                                    color = if (selected) AccentBlueDim else Color.Transparent,
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = pane.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (state.pane == ModelsPane.LOCAL) {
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
                        IconButton(onClick = viewModel::rescan, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Rescan", modifier = Modifier.size(19.dp))
                        }
                    } else {
                        Box(modifier = Modifier.size(34.dp)) {
                            IconButton(
                                onClick = { showHfSettingsDialog = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = "HF Token", modifier = Modifier.size(18.dp))
                            }
                            if (state.hfToken.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 6.dp, end = 6.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(StatusGreen)
                                )
                            }
                        }
                        IconButton(onClick = viewModel::searchHub, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Hub", modifier = Modifier.size(19.dp))
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder.copy(alpha = 0.7f))
            }
        }

        if (state.pane == ModelsPane.LOCAL) {
            LocalModelsPane(
                state = state,
                engineMode = engineMode,
                activeModel = activeModel,
                isBusy = isBusy,
                showPathsPanel = showPathsPanel,
                onTogglePaths = { showPathsPanel = !showPathsPanel },
                onEnableAllFiles = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }
                },
                onOpenManualPath = { showManualPathDialog = true },
                onOpenCopySaf = { showKindPicker = true },
                onCopyAdb = { clipboard.setText(AnnotatedString(state.adbPath)) },
                onRemoveRoot = viewModel::removeCustomRoot,
                defaultSharedRoot = viewModel.defaultSharedRoot(),
                onFilter = viewModel::setFilter,
                onUnload = viewModel::unload,
                onLoad = { m -> viewModel.loadModel(m, onModelLoaded) },
                onDelete = viewModel::deleteModel,
                onClearStatus = viewModel::clearStatus
            )
        } else {
            HubModelsPane(
                state = state,
                isBusy = isBusy,
                destRootLabel = viewModel.destinationRootForDownload().absolutePath,
                onQueryChange = viewModel::updateHfQuery,
                onSearch = viewModel::searchHub,
                onSelectCategory = viewModel::setHfCategory,
                onToggleInspect = viewModel::toggleInspectRepo,
                onDownload = ::triggerHfDownload,
                onPause = viewModel::pauseHfDownload,
                onResume = viewModel::resumeHfDownload,
                onCancel = viewModel::cancelHfDownload,
                findInstalled = viewModel::findInstalledForRepo,
                onLoadInstalled = { m -> viewModel.loadModel(m, onModelLoaded) }
            )
        }
    }
}

@Composable
private fun LocalModelsPane(
    state: ModelsUiState,
    engineMode: EngineMode,
    activeModel: InstalledModel?,
    isBusy: Boolean,
    showPathsPanel: Boolean,
    onTogglePaths: () -> Unit,
    onEnableAllFiles: () -> Unit,
    onOpenManualPath: () -> Unit,
    onOpenCopySaf: () -> Unit,
    onCopyAdb: () -> Unit,
    onRemoveRoot: (String) -> Unit,
    defaultSharedRoot: String,
    onFilter: (ModelFilter) -> Unit,
    onUnload: () -> Unit,
    onLoad: (InstalledModel) -> Unit,
    onDelete: (InstalledModel) -> Unit,
    onClearStatus: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
                            onClick = { if (!isBusy) onUnload() },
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

        item(key = "filters", contentType = "filters") {
            Row(
                modifier = Modifier.fillMaxWidth().height(32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(ModelFilter.ALL to "All", ModelFilter.LLM to "LLM", ModelFilter.DIFFUSION to "SD").forEach { (f, label) ->
                    val selected = state.filter == f
                    Surface(
                        onClick = { onFilter(f) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) AccentBlueDim else ObsidianCard,
                        modifier = Modifier.height(30.dp)
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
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
                    onClick = onTogglePaths,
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
                                onClick = onEnableAllFiles,
                                shape = RoundedCornerShape(10.dp),
                                color = AccentBlueDim,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "Enable All Files Access (in-place)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentBlue,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                        if (state.hasAllFilesAccess) {
                            Text(
                                text = "$defaultSharedRoot (default)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            state.customRoots.sorted().forEach { root ->
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = root,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onRemoveRoot(root) }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Unlink", modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                onClick = onOpenManualPath,
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianCardHigh,
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("+ Path", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                            Surface(
                                onClick = { if (!state.isImporting && !isBusy) onOpenCopySaf() },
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
                            IconButton(onClick = onCopyAdb, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy path", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        if (state.isImporting) {
            item(key = "importing", contentType = "import_progress") {
                Surface(shape = RoundedCornerShape(12.dp), color = ObsidianCard, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Copying ${state.importFileName}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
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
                    modifier = Modifier.clickable(onClick = onClearStatus).padding(horizontal = 4.dp)
                )
            }
        }

        if (state.filteredModels.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No local models. Link a folder or switch to Hub.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(items = state.filteredModels, key = { it.id }, contentType = { it.kind.name }) { model ->
                CompactModelCard(
                    model = model,
                    isActive = activeModel?.id == model.id,
                    isBusy = isBusy,
                    onLoad = { onLoad(model) },
                    onUnload = onUnload,
                    onDelete = { onDelete(model) }
                )
            }
        }
    }
}

@Composable
private fun HubModelsPane(
    state: ModelsUiState,
    isBusy: Boolean,
    destRootLabel: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectCategory: (HfBrowseCategory) -> Unit,
    onToggleInspect: (String) -> Unit,
    onDownload: (HfRepoTree) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    findInstalled: (String) -> InstalledModel?,
    onLoadInstalled: (InstalledModel) -> Unit
) {
    val activeDownloads = state.hfDownloads.values.filter {
        it.status == HfDownloadStatus.QUEUED ||
            it.status == HfDownloadStatus.DOWNLOADING ||
            it.status == HfDownloadStatus.PAUSED ||
            it.status == HfDownloadStatus.FAILED
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Search bar
        item(key = "hf_search", contentType = "hf_search") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .background(ObsidianCardHigh, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                BasicTextField(
                    value = state.hfQuery,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(AccentBlue),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.hfQuery.isEmpty()) {
                            Text(
                                "Search MNN or paste owner/repo...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                )
                if (state.hfQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange(""); onSearch() }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // Category pills
        item(key = "hf_cats", contentType = "hf_cats") {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HfBrowseCategory.entries.forEach { cat ->
                    val selected = state.hfCategory == cat
                    Surface(
                        onClick = { onSelectCategory(cat) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) AccentBlueDim else ObsidianCard,
                        modifier = Modifier.height(30.dp)
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Text(
                                cat.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Active / paused downloads banner
        items(items = activeDownloads, key = { "dl:${it.repoId}" }, contentType = { "hf_dl" }) { dl ->
            HfDownloadBanner(
                state = dl,
                onPause = { onPause(dl.repoId) },
                onResume = { onResume(dl.repoId) },
                onCancel = { onCancel(dl.repoId) }
            )
        }

        state.hfError?.let { err ->
            item(key = "hf_err", contentType = "hf_err") {
                Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFF2B1619), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        err,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFF87171),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        if (state.hfLoading) {
            item(key = "hf_loading", contentType = "hf_loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = AccentBlue)
                }
            }
        } else if (state.hfResults.isEmpty() && state.hfError == null) {
            item(key = "hf_empty", contentType = "hf_empty") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text("No repos found.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            items(items = state.hfResults, key = { it.repoId }, contentType = { "hf_repo" }) { repo ->
                HfRepoCard(
                    repo = repo,
                    expanded = state.hfExpandedRepoId == repo.repoId,
                    loadingTree = state.hfLoadingTreeRepoId == repo.repoId,
                    tree = state.hfTrees[repo.repoId],
                    downloadState = state.hfDownloads[repo.repoId],
                    installedModel = findInstalled(repo.repoId),
                    destRootLabel = destRootLabel,
                    isBusy = isBusy,
                    onToggleInspect = { onToggleInspect(repo.repoId) },
                    onDownload = onDownload,
                    onPause = { onPause(repo.repoId) },
                    onResume = { onResume(repo.repoId) },
                    onLoadInstalled = onLoadInstalled
                )
            }
        }
    }
}

@Composable
private fun HfDownloadBanner(
    state: HfDownloadState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    val pct = if (state.totalBytes > 0L) (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val mbDone = state.downloadedBytes / (1024.0 * 1024.0)
    val mbTotal = state.totalBytes / (1024.0 * 1024.0)
    val speedMb = state.bytesPerSec / (1024.0 * 1024.0)
    val etaStr = if (state.etaSeconds > 0) "${state.etaSeconds}s" else "--"

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, AccentBlue.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    state.repoId.substringAfterLast("/"),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${state.fileIndex}/${state.totalFiles} · ${state.status.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue
                )
            }
            LinearProgressIndicator(
                progress = { pct },
                color = AccentBlue,
                trackColor = ObsidianCardHigh,
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = state.error ?: String.format(Locale.US, "%.1f/%.1f MB · %.1f MB/s · ETA %s", mbDone, mbTotal, speedMb, etaStr),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.error != null) Color(0xFFF87171) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val running = state.status == HfDownloadStatus.DOWNLOADING || state.status == HfDownloadStatus.QUEUED
                IconButton(onClick = if (running) onPause else onResume, modifier = Modifier.size(28.dp)) {
                    Icon(if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

@Composable
private fun HfRepoCard(
    repo: HfRepoSummary,
    expanded: Boolean,
    loadingTree: Boolean,
    tree: HfRepoTree?,
    downloadState: HfDownloadState?,
    installedModel: InstalledModel?,
    destRootLabel: String,
    isBusy: Boolean,
    onToggleInspect: () -> Unit,
    onDownload: (HfRepoTree) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onLoadInstalled: (InstalledModel) -> Unit
) {
    val lowerName = repo.name.lowercase()
    val gpuOnly = lowerName.endsWith("-opencl") || lowerName.endsWith("-gpu")

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    repo.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                    Text(
                        if (repo.isDiffusionHint) "SD" else "LLM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                if (repo.isGated) {
                    Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF3A2A12)) {
                        Text("Gated", style = MaterialTheme.typography.labelSmall, color = StatusAmber, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                    }
                }
                Surface(
                    onClick = onToggleInspect,
                    shape = RoundedCornerShape(10.dp),
                    color = if (expanded) AccentBlueDim else ObsidianCardHigh,
                    modifier = Modifier.height(28.dp)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (expanded) "Hide" else "Get",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (expanded) AccentBlue else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                "${repo.author} · ${repo.downloads} dl · ★ ${repo.likes} · ${repo.lastModified}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                    if (loadingTree) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentBlue)
                            Text("Inspecting files...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (tree != null) {
                        val sizeMb = tree.totalBytes / (1024.0 * 1024.0)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                String.format(Locale.US, "%.1f MB · %d files", sizeMb, tree.files.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (sizeMb > 1900.0) {
                                Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF3A2A12)) {
                                    Text("32-bit heavy", style = MaterialTheme.typography.labelSmall, color = StatusAmber, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                }
                            }
                            if (gpuOnly) {
                                Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF2B1619)) {
                                    Text("GPU/OpenCL only", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF87171), modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                }
                            }
                        }
                        tree.files.take(6).forEach { f ->
                            Text(
                                "• ${f.path} (${String.format(Locale.US, "%.1f", f.sizeBytes / (1024.0 * 1024.0))} MB)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (tree.files.size > 6) {
                            Text("  +${tree.files.size - 6} more files", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            "→ $destRootLabel/${repo.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val activeDl = downloadState?.status == HfDownloadStatus.DOWNLOADING || downloadState?.status == HfDownloadStatus.QUEUED
                        val pausedDl = downloadState?.status == HfDownloadStatus.PAUSED
                        Surface(
                            onClick = {
                                when {
                                    installedModel != null && !isBusy -> onLoadInstalled(installedModel)
                                    activeDl -> onPause()
                                    pausedDl -> onResume()
                                    else -> onDownload(tree)
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (installedModel != null) StatusGreen.copy(alpha = 0.2f) else AccentBlue,
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = when {
                                        installedModel != null -> "Installed · Load"
                                        activeDl -> "Pause"
                                        pausedDl -> "Resume"
                                        tree.isGgufOnly -> "Download GGUF"
                                        else -> "Download"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (installedModel != null) StatusGreen else Color(0xFF081426),
                                    maxLines = 1
                                )
                            }
                        }
                    }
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
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                Surface(shape = RoundedCornerShape(6.dp), color = if (isGguf) Color(0xFF3A2A12) else ObsidianCardHigh) {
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
                    Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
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
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "Unload", tint = Color(0xFFF87171), modifier = Modifier.size(16.dp))
                        }
                    }
                }
                IconButton(onClick = { if (!isBusy) onDelete() }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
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
