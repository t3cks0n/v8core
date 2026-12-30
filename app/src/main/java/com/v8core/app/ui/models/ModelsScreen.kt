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
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.EngineLoadState
import com.v8core.app.engine.EngineMode
import com.v8core.app.ui.components.ModelLoadingTelemetryCard
import com.v8core.app.hf.HfBrowseCategory
import com.v8core.app.hf.HfDownloadState
import com.v8core.app.hf.HfDownloadStatus
import com.v8core.app.hf.HfFileEntry
import com.v8core.app.hf.HfHubClient
import com.v8core.app.hf.HfParamFilter
import com.v8core.app.hf.HfRepoDetail
import com.v8core.app.hf.HfRepoKind
import com.v8core.app.hf.HfRepoSummary
import com.v8core.app.hf.HfRepoTree
import com.v8core.app.hf.HfSortOrder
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

private val AccentPurple = Color(0xFFC084FC)
private val AccentPurpleDim = Color(0xFF281A38)

@Composable
fun ModelsScreen(
    viewModel: ModelsViewModel,
    engineMode: EngineMode,
    activeModel: InstalledModel?,
    loadState: EngineLoadState? = null,
    isBusy: Boolean,
    onCancelLoad: () -> Unit = {},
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
    var pendingDownloadAction by remember { mutableStateOf<(() -> Unit)?>(null) }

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
        pendingDownloadAction?.invoke()
        pendingDownloadAction = null
    }

    fun runWithNotifPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingDownloadAction = action
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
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
                loadState = loadState,
                isBusy = isBusy,
                onCancelLoad = onCancelLoad,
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
                onQueryChange = viewModel::updateHfQuery,
                onSearch = viewModel::searchHub,
                onSelectCategory = viewModel::setHfCategory,
                onSelectParamFilter = viewModel::setHfParamFilter,
                onSelectSortOrder = viewModel::setHfSortOrder,
                onOpenRepoDetail = viewModel::openRepoDetail,
                onPause = viewModel::pauseHfDownload,
                onResume = viewModel::resumeHfDownload,
                onCancel = viewModel::cancelHfDownload
            )
        }
    }

    state.hfDetailRepo?.let { repo ->
        HfRepoDetailSheet(
            repo = repo,
            detail = state.hfDetails[repo.repoId],
            loading = state.hfLoadingDetailRepoId == repo.repoId,
            error = state.hfError,
            downloadState = state.hfDownloads[repo.repoId],
            installedModel = viewModel.findInstalledForRepo(repo.repoId),
            destRootProvider = { kind -> viewModel.destinationDirForRepo(kind).absolutePath },
            isBusy = isBusy,
            onDismiss = viewModel::closeRepoDetail,
            onDownloadFull = { tree ->
                runWithNotifPermission { viewModel.startHfDownload(tree) }
            },
            onDownloadSelected = { repoId, kind, files, singleFileMode ->
                runWithNotifPermission {
                    viewModel.startHfSelectedDownload(repoId, kind, files, singleFileMode)
                }
            },
            onPause = { viewModel.pauseHfDownload(repo.repoId) },
            onResume = { viewModel.resumeHfDownload(repo.repoId) },
            onCancel = { viewModel.cancelHfDownload(repo.repoId) },
            onLoadInstalled = { m ->
                viewModel.closeRepoDetail()
                viewModel.loadModel(m, onModelLoaded)
            }
        )
    }
}

@Composable
private fun LocalModelsPane(
    state: ModelsUiState,
    engineMode: EngineMode,
    activeModel: InstalledModel?,
    loadState: EngineLoadState?,
    isBusy: Boolean,
    onCancelLoad: () -> Unit,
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
            if (loadState != null) {
                ModelLoadingTelemetryCard(
                    loadState = loadState,
                    onCancel = onCancelLoad,
                    compact = true
                )
            } else {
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
                            EngineMode.DIFFUSION -> "SD: ${activeModel?.name ?: "selected"}"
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
        }

        item(key = "filters", contentType = "filters") {
            Row(
                modifier = Modifier.fillMaxWidth().height(32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ModelFilter.entries.forEach { f ->
                    val selected = state.filter == f
                    Surface(
                        onClick = { onFilter(f) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) AccentBlueDim else ObsidianCard,
                        modifier = Modifier.height(30.dp)
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = f.label,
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
        } else if (state.filter == ModelFilter.ALL) {
            val mnnList = state.models.filter { it.kind == ModelKind.LLM && it.backendTag.equals("MNN", ignoreCase = true) }
            val ggufList = state.models.filter { it.kind == ModelKind.LLM && it.backendTag.equals("GGUF", ignoreCase = true) }
            val sdList = state.models.filter { it.kind == ModelKind.DIFFUSION }

            if (mnnList.isNotEmpty()) {
                item(key = "hdr_mnn", contentType = "sec_hdr") {
                    Text("MNN · ${mnnList.size}", style = MaterialTheme.typography.labelSmall, color = AccentBlue, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
                }
                items(items = mnnList, key = { it.id }, contentType = { "mnn_llm" }) { model ->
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
            if (ggufList.isNotEmpty()) {
                item(key = "hdr_gguf", contentType = "sec_hdr") {
                    Text("LLAMA.CPP GGUF · ${ggufList.size}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF59E0B), modifier = Modifier.padding(top = 6.dp, start = 2.dp))
                }
                items(items = ggufList, key = { it.id }, contentType = { "gguf_llm" }) { model ->
                    GgufLlmModelCard(
                        model = model,
                        isActive = activeModel?.id == model.id,
                        isBusy = isBusy,
                        onLoad = { onLoad(model) },
                        onUnload = onUnload,
                        onDelete = { onDelete(model) }
                    )
                }
            }
            if (sdList.isNotEmpty()) {
                item(key = "hdr_sd", contentType = "sec_hdr") {
                    Text("STABLE DIFFUSION · ${sdList.size}", style = MaterialTheme.typography.labelSmall, color = AccentPurple, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
                }
                items(items = sdList, key = { it.id }, contentType = { "sd_model" }) { model ->
                    SdModelCard(
                        model = model,
                        isActive = activeModel?.id == model.id,
                        isBusy = isBusy,
                        onSelect = { onLoad(model) },
                        onUnload = onUnload,
                        onDelete = { onDelete(model) }
                    )
                }
            }
        } else {
            items(items = state.filteredModels, key = { it.id }, contentType = { it.backendTag }) { model ->
                when {
                    model.kind == ModelKind.DIFFUSION -> SdModelCard(
                        model = model,
                        isActive = activeModel?.id == model.id,
                        isBusy = isBusy,
                        onSelect = { onLoad(model) },
                        onUnload = onUnload,
                        onDelete = { onDelete(model) }
                    )
                    model.backendTag.equals("GGUF", ignoreCase = true) -> GgufLlmModelCard(
                        model = model,
                        isActive = activeModel?.id == model.id,
                        isBusy = isBusy,
                        onLoad = { onLoad(model) },
                        onUnload = onUnload,
                        onDelete = { onDelete(model) }
                    )
                    else -> CompactModelCard(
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
}

@Composable
private fun HubModelsPane(
    state: ModelsUiState,
    isBusy: Boolean,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectCategory: (HfBrowseCategory) -> Unit,
    onSelectParamFilter: (HfParamFilter) -> Unit,
    onSelectSortOrder: (HfSortOrder) -> Unit,
    onOpenRepoDetail: (HfRepoSummary) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit
) {
    var showParamMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    val searchPlaceholder = when (state.hfCategory) {
        HfBrowseCategory.MNN -> "Search MNN or paste owner/repo..."
        HfBrowseCategory.GGUF_LLM -> "Search GGUF LLMs or paste owner/repo..."
        HfBrowseCategory.SD_IMAGE -> "Search SD / LCM / checkpoints..."
        HfBrowseCategory.ALL -> "Search Hugging Face or paste owner/repo..."
    }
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
                                searchPlaceholder,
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

        // Parameter size & Sort dropdown bar
        item(key = "hf_filter_bar", contentType = "hf_filter_bar") {
            Row(
                modifier = Modifier.fillMaxWidth().height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (state.hfCategory != HfBrowseCategory.SD_IMAGE) {
                    Box {
                        val isActive = state.hfParamFilter != HfParamFilter.ANY
                        Surface(
                            onClick = { showParamMenu = true },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) AccentBlueDim else ObsidianCardHigh,
                            border = BorderStroke(0.5.dp, if (isActive) AccentBlue.copy(alpha = 0.6f) else ObsidianBorder),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Params: ${state.hfParamFilter.shortLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) AccentBlue else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Icon(
                                    Icons.Rounded.ArrowDropDown,
                                    contentDescription = null,
                                    tint = if (isActive) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showParamMenu,
                            onDismissRequest = { showParamMenu = false },
                            containerColor = ObsidianCardHigh
                        ) {
                            HfParamFilter.entries.forEach { pf ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            pf.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (state.hfParamFilter == pf) AccentBlue else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    trailingIcon = if (state.hfParamFilter == pf) {
                                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp)) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showParamMenu = false
                                        onSelectParamFilter(pf)
                                    }
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Box {
                    Surface(
                        onClick = { showSortMenu = true },
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianCardHigh,
                        border = BorderStroke(0.5.dp, ObsidianBorder),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sort: ${state.hfSortOrder.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Rounded.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                        containerColor = ObsidianCardHigh
                    ) {
                        HfSortOrder.entries.forEach { so ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        so.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (state.hfSortOrder == so) AccentBlue else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                trailingIcon = if (state.hfSortOrder == so) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp)) }
                                } else {
                                    null
                                },
                                onClick = {
                                    showSortMenu = false
                                    onSelectSortOrder(so)
                                }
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
                    onClick = { onOpenRepoDetail(repo) }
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
    onClick: () -> Unit
) {
    val (badgeBg, badgeFg) = when (repo.formatHint) {
        "MNN" -> AccentBlueDim to AccentBlue
        "MNN SD", "SD" -> AccentPurpleDim to AccentPurple
        "GGUF" -> Color(0xFF3A2A12) to StatusAmber
        else -> ObsidianCardHigh to MaterialTheme.colorScheme.secondary
    }
    val metaParts = buildList {
        add("↓ ${HfHubClient.formatCompactCount(repo.downloads)}")
        add("★ ${HfHubClient.formatCompactCount(repo.likes.toLong())}")
        if (repo.lastModified.isNotBlank()) add(repo.lastModified)
    }.joinToString(" · ")

    Surface(
        onClick = onClick,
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
                Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                    Text(
                        text = repo.formatHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                repo.paramLabel?.let { pl ->
                    Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                        Text(
                            text = pl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                if (repo.isGated) {
                    Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF2B1619)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(10.dp))
                            Text("Gated", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF87171))
                        }
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (repo.author.isNotBlank()) {
                    Surface(shape = RoundedCornerShape(5.dp), color = ObsidianCardHigh) {
                        Text(
                            text = repo.author,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = metaParts,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HfRepoDetailSheet(
    repo: HfRepoSummary,
    detail: HfRepoDetail?,
    loading: Boolean,
    error: String?,
    downloadState: HfDownloadState?,
    installedModel: InstalledModel?,
    destRootProvider: (HfRepoKind) -> String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onDownloadFull: (HfRepoTree) -> Unit,
    onDownloadSelected: (String, HfRepoKind, List<HfFileEntry>, Boolean) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onLoadInstalled: (InstalledModel) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val maxSheetH = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    var expandAbout by remember(repo.repoId) { mutableStateOf(false) }
    val selectedPaths = remember(repo.repoId) { mutableStateListOf<String>() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
        ) {
            // Header
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = repo.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                    }
                }
                val statsLine = buildList {
                    if (repo.author.isNotBlank()) add(repo.author)
                    add("↓ ${HfHubClient.formatCompactCount(detail?.downloads ?: repo.downloads)}")
                    add("★ ${HfHubClient.formatCompactCount((detail?.likes ?: repo.likes).toLong())}")
                    if (!detail?.license.isNullOrBlank()) add(detail!!.license)
                }.joinToString(" · ")
                Text(
                    text = statsLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = AccentBlue)
                        Text("Loading README & files...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (detail == null) {
                Text(
                    text = error ?: "Unable to fetch repository metadata.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF87171),
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                val tree = detail.tree
                val weightFiles = remember(tree) {
                    tree.files.filter { it.isSelectableWeight }.sortedBy { it.sizeBytes }
                }
                val usePicker = !tree.isMnnLlm && !tree.isMnnDiffusion && weightFiles.isNotEmpty()
                val chosenFiles = weightFiles.filter { it.path in selectedPaths }
                val destLabel = destRootProvider(tree.repoKind)

                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Chips row
                    item(key = "chips") {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(shape = RoundedCornerShape(6.dp), color = AccentBlueDim) {
                                Text(tree.repoKind.label, style = MaterialTheme.typography.labelSmall, color = AccentBlue, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                            }
                            if (detail.pipelineTag.isNotBlank()) {
                                Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                                    Text(detail.pipelineTag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                }
                            }
                            detail.tags.take(4).forEach { tag ->
                                Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                                    Text(tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                }
                            }
                        }
                    }

                    // About / Description card
                    item(key = "about") {
                        Surface(
                            onClick = { expandAbout = !expandAbout },
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianCard,
                            border = BorderStroke(0.5.dp, ObsidianBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("ABOUT", style = MaterialTheme.typography.labelSmall, color = AccentBlue, modifier = Modifier.weight(1f))
                                    Text(if (expandAbout) "Less" else "More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    text = detail.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = if (expandAbout) 30 else 5,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Destination hint
                    item(key = "dest") {
                        Text(
                            text = "→ $destLabel${if (usePicker) "/" else "/${repo.name}"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (usePicker) {
                        item(key = "picker_hdr") {
                            Text("SELECT QUANT / CHECKPOINT (${weightFiles.size})", style = MaterialTheme.typography.labelSmall, color = AccentBlue)
                        }
                        items(items = weightFiles, key = { it.path }) { f ->
                            val isSelected = f.path in selectedPaths
                            val gb = f.sizeBytes / (1024.0 * 1024.0 * 1024.0)
                            val (ramLabel, ramColor) = when {
                                gb < 1.6 -> "Safe" to StatusGreen
                                gb <= 2.5 -> "Tight" to StatusAmber
                                else -> "Heavy" to Color(0xFFF87171)
                            }
                            Surface(
                                onClick = {
                                    if (isSelected) selectedPaths.remove(f.path) else selectedPaths.add(f.path)
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) AccentBlueDim else ObsidianCard,
                                border = BorderStroke(
                                    width = if (isSelected) 1.dp else 0.5.dp,
                                    color = if (isSelected) AccentBlue else ObsidianBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                        contentDescription = null,
                                        tint = if (isSelected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            f.quantTag?.let { q ->
                                                Surface(shape = RoundedCornerShape(5.dp), color = ObsidianCardHigh) {
                                                    Text(q, style = MaterialTheme.typography.labelSmall, color = StatusAmber, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                                }
                                            }
                                            if (f.formatTag == "MMPROJ") {
                                                Surface(shape = RoundedCornerShape(5.dp), color = AccentPurpleDim) {
                                                    Text("MMPROJ", style = MaterialTheme.typography.labelSmall, color = AccentPurple, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                                }
                                            }
                                            Text(
                                                text = f.fileName,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Text(
                                            text = "${HfHubClient.formatFileSize(f.sizeBytes)} · $ramLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ramColor
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "mnn_files") {
                            val sizeMb = tree.totalBytes / (1024.0 * 1024.0)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${HfHubClient.formatFileSize(tree.totalBytes)} · ${tree.files.size} files",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (sizeMb > 1900.0) {
                                        Surface(shape = RoundedCornerShape(5.dp), color = Color(0xFF3A2A12)) {
                                            Text("32-bit heavy", style = MaterialTheme.typography.labelSmall, color = StatusAmber, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                        }
                                    }
                                }
                                tree.files.take(10).forEach { f ->
                                    Text(
                                        "• ${f.path} (${HfHubClient.formatFileSize(f.sizeBytes)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (tree.files.size > 10) {
                                    Text("  +${tree.files.size - 10} more files", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                // Active download progress strip inside detail sheet
                downloadState?.let { dl ->
                    if (dl.status == HfDownloadStatus.DOWNLOADING || dl.status == HfDownloadStatus.QUEUED || dl.status == HfDownloadStatus.PAUSED) {
                        val pct = if (dl.totalBytes > 0L) (dl.downloadedBytes.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { pct },
                                color = AccentBlue,
                                trackColor = ObsidianCardHigh,
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${HfHubClient.formatFileSize(dl.downloadedBytes)} / ${HfHubClient.formatFileSize(dl.totalBytes)} · ${dl.status.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentBlue,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onCancel) { Text("Cancel", color = Color(0xFFF87171)) }
                            }
                        }
                    }
                }

                // Sticky bottom download button
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                Surface(color = ObsidianNav, modifier = Modifier.fillMaxWidth()) {
                    val activeDl = downloadState?.status == HfDownloadStatus.DOWNLOADING || downloadState?.status == HfDownloadStatus.QUEUED
                    val pausedDl = downloadState?.status == HfDownloadStatus.PAUSED
                    val btnEnabled = when {
                        installedModel != null && !isBusy -> true
                        activeDl || pausedDl -> true
                        usePicker -> chosenFiles.isNotEmpty()
                        else -> true
                    }
                    val btnLabel = when {
                        installedModel != null -> "Installed · Load"
                        activeDl -> "Pause Download"
                        pausedDl -> "Resume Download"
                        usePicker -> {
                            if (chosenFiles.isEmpty()) "Select File(s) Above"
                            else "Download Selected (${HfHubClient.formatFileSize(chosenFiles.sumOf { it.sizeBytes })})"
                        }
                        else -> "Download Model (${HfHubClient.formatFileSize(tree.totalBytes)})"
                    }
                    Button(
                        onClick = {
                            when {
                                installedModel != null && !isBusy -> onLoadInstalled(installedModel)
                                activeDl -> onPause()
                                pausedDl -> onResume()
                                usePicker && chosenFiles.isNotEmpty() -> onDownloadSelected(repo.repoId, tree.repoKind, chosenFiles, true)
                                else -> onDownloadFull(tree)
                            }
                        },
                        enabled = btnEnabled,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (installedModel != null) StatusGreen else AccentBlue,
                            contentColor = Color(0xFF081426)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .height(42.dp)
                    ) {
                        Text(btnLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun GgufLlmModelCard(
    model: InstalledModel,
    isActive: Boolean,
    isBusy: Boolean,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    val amber = Color(0xFFF59E0B)
    val amberDim = Color(0xFF3A2A12)
    val borderColor = if (isActive) StatusGreen.copy(alpha = 0.65f) else amber.copy(alpha = 0.35f)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(64.dp)
                    .background(if (isActive) StatusGreen else amber)
            )
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = model.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(shape = RoundedCornerShape(6.dp), color = amberDim) {
                        Text("llama.cpp", style = MaterialTheme.typography.labelSmall, color = amber, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                    }
                    model.quantTag?.let { q ->
                        Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                            Text(q, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                        }
                    }
                    Surface(
                        onClick = { if (!isBusy && !isActive) onLoad() },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isActive) StatusGreen.copy(alpha = 0.18f) else amber,
                        modifier = Modifier.height(28.dp)
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (isActive) "Loaded" else "Load",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) StatusGreen else Color(0xFF1A1204),
                                maxLines = 1
                            )
                        }
                    }
                    if (isActive) {
                        Surface(
                            onClick = { if (!isBusy) onUnload() },
                            shape = CircleShape,
                            color = Color(0xFF2B1619),
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "Unload", tint = Color(0xFFF87171), modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    IconButton(onClick = { if (!isBusy) onDelete() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f MB · GGUF · ctx 2048 · in-place", model.validation.sizeMb),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (model.pairedMmprojPath != null) {
                        Surface(shape = RoundedCornerShape(5.dp), color = AccentPurpleDim) {
                            Text("mmproj", style = MaterialTheme.typography.labelSmall, color = AccentPurple, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SdModelCard(
    model: InstalledModel,
    isActive: Boolean,
    isBusy: Boolean,
    onSelect: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, if (isActive) StatusGreen.copy(alpha = 0.6f) else AccentPurple.copy(alpha = 0.35f)),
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
                Surface(shape = RoundedCornerShape(6.dp), color = AccentPurpleDim) {
                    Text(
                        text = "SD · ${model.backendTag}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentPurple,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                Surface(
                    onClick = { if (!isBusy && !isActive) onSelect() },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActive) StatusGreen.copy(alpha = 0.18f) else AccentPurple,
                    modifier = Modifier.height(28.dp)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isActive) "Active" else "Select",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isActive) StatusGreen else Color(0xFF1A0B2E),
                            maxLines = 1
                        )
                    }
                }
                if (isActive) {
                    Surface(
                        onClick = { if (!isBusy) onUnload() },
                        shape = CircleShape,
                        color = Color(0xFF2B1619),
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "Unload", tint = Color(0xFFF87171), modifier = Modifier.size(15.dp))
                        }
                    }
                }
                IconButton(onClick = { if (!isBusy) onDelete() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                }
            }
            Text(
                text = String.format(Locale.US, "%.1f MB · sd-cli · 0 MB idle", model.validation.sizeMb),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
    val isPendingExt = isGguf || model.backendTag == "SAFETENSORS" || model.backendTag == "CKPT"
    val typeBadge = if (isPendingExt) {
        model.backendTag
    } else if (model.kind == ModelKind.DIFFUSION) {
        model.autoDiffusionType?.let { DiffusionModelTypes.label(it) } ?: "SD"
    } else {
        "LLM"
    }
    val modeLabel = model.storageMode.label.lowercase(Locale.US)
    val metaLine = buildString {
        append(String.format(Locale.US, "%.1f MB", model.validation.sizeMb))
        if (isPendingExt) {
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
                val badgeBg = when {
                    model.backendTag == "SAFETENSORS" || model.backendTag == "CKPT" -> AccentPurpleDim
                    isGguf -> Color(0xFF3A2A12)
                    else -> ObsidianCardHigh
                }
                val badgeFg = when {
                    model.backendTag == "SAFETENSORS" || model.backendTag == "CKPT" -> AccentPurple
                    isGguf -> StatusAmber
                    else -> MaterialTheme.colorScheme.secondary
                }
                Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                    Text(
                        text = typeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                val canLoad = !isPendingExt && model.validation.isValid && !isBusy && !isActive
                Surface(
                    onClick = { if (canLoad || isPendingExt) onLoad() },
                    shape = RoundedCornerShape(12.dp),
                    color = when {
                        isActive -> StatusGreen.copy(alpha = 0.18f)
                        isPendingExt -> ObsidianCardHigh
                        canLoad -> AccentBlue
                        else -> ObsidianCardHigh
                    },
                    modifier = Modifier.height(30.dp)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = when {
                                isActive -> "Active"
                                isPendingExt -> "Pending"
                                else -> "Load"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                isActive -> StatusGreen
                                isPendingExt -> badgeFg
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
