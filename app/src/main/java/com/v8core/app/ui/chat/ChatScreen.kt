package com.v8core.app.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v8core.app.data.ChatMessage
import com.v8core.app.data.ChatRepository
import com.v8core.app.data.ChatSession
import com.v8core.app.engine.EngineLoadState
import com.v8core.app.ui.components.FullscreenImageLightbox
import com.v8core.app.ui.components.LightboxRequest
import com.v8core.app.ui.components.ModelLoadingTelemetryCard
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.ObsidianNav
import com.v8core.app.ui.theme.StatusGreen
import com.v8core.app.util.ChatImageEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val PowerBg = Color(0xFF2B1619)
private val PowerFg = Color(0xFFF87171)
private val IncognitoViolet = Color(0xFFA78BFA)
private val IncognitoBg = Color(0xFF1F192E)
private val LlamaAmber = Color(0xFFF59E0B)

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    activeLlmName: String?,
    isLoadingModel: Boolean,
    loadState: EngineLoadState? = null,
    supportsVision: Boolean = false,
    thinkingEnabled: Boolean,
    verboseTelemetry: Boolean,
    onToggleThinking: () -> Unit,
    onCancelLoad: () -> Unit = {},
    onUnload: () -> Unit,
    onOpenModelsTab: () -> Unit,
    onOpenSettings: () -> Unit,
    onShareImagePath: (String) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val isLoaded = activeLlmName != null
    var searchQuery by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ChatSession?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var lightbox by remember { mutableStateOf<LightboxRequest?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachImage(uri)
        }
    }

    val displayedMessages = state.displayedMessages
    LaunchedEffect(displayedMessages.size, displayedMessages.lastOrNull()?.content?.length) {
        if (displayedMessages.isNotEmpty()) {
            listState.animateScrollToItem(displayedMessages.lastIndex)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = ObsidianNav,
                modifier = Modifier.width(292.dp)
            ) {
                val nowMs = remember(state.sessions) { System.currentTimeMillis() }
                val filteredSessions = remember(state.sessions, searchQuery) {
                    val q = searchQuery.trim().lowercase(Locale.US)
                    if (q.isEmpty()) state.sessions
                    else state.sessions.filter { s ->
                        s.title.lowercase(Locale.US).contains(q) ||
                            s.lastMessagePreview.lowercase(Locale.US).contains(q) ||
                            (s.lastModelName?.lowercase(Locale.US)?.contains(q) == true)
                    }
                }
                val grouped = remember(filteredSessions, nowMs) {
                    val bucketOrder = listOf("TODAY", "YESTERDAY", "THIS WEEK", "OLDER")
                    val map = filteredSessions.groupBy { ChatRepository.classifyDateBucket(it.updatedAt, nowMs) }
                    bucketOrder.mapNotNull { b -> map[b]?.takeIf { it.isNotEmpty() }?.let { b to it } }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .padding(start = 14.dp, end = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("History", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianCardHigh
                        ) {
                            Text(
                                text = "${state.sessions.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(
                            onClick = {
                                viewModel.newChat()
                                scope.launch { drawerState.close() }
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
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(15.dp))
                                Text("New", style = MaterialTheme.typography.labelMedium, color = AccentBlue, maxLines = 1)
                            }
                        }
                    }

                    // Slim search bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .height(36.dp)
                            .background(ObsidianCard, RoundedCornerShape(10.dp))
                            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(AccentBlue),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search chats or models...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                inner()
                            }
                        )
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(22.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)

                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        for ((bucket, bucketSessions) in grouped) {
                            item(key = "hdr_$bucket", contentType = "date_hdr") {
                                Text(
                                    text = bucket,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                items = bucketSessions,
                                key = { it.id },
                                contentType = { "drawer_session" }
                            ) { session ->
                                HistorySessionCard(
                                    session = session,
                                    selected = session.id == state.activeSession.id,
                                    nowMs = nowMs,
                                    onSelect = {
                                        viewModel.selectSession(session.id)
                                        scope.launch { drawerState.close() }
                                    },
                                    onRename = {
                                        renameTarget = session
                                        renameDraft = session.title
                                    },
                                    onExport = {
                                        val md = viewModel.exportSessionMarkdown(session.id)
                                        clipboard.setText(AnnotatedString(md))
                                        scope.launch { drawerState.close() }
                                        viewModel.appendSystemNotice("/export", "Copied **${session.title}** (${md.length} chars) to clipboard.")
                                    },
                                    onDelete = { viewModel.deleteSession(session.id) }
                                )
                            }
                        }
                        if (grouped.isEmpty()) {
                            item(key = "empty_search") {
                                Text(
                                    text = "No matching chats.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
        ) {
            ChatTopBar(
                modelName = activeLlmName,
                isLoaded = isLoaded,
                isIncognito = state.isIncognito,
                thinkingEnabled = thinkingEnabled,
                onToggleIncognito = viewModel::toggleIncognito,
                onToggleThinking = onToggleThinking,
                onUnload = onUnload,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onPickModel = onOpenModelsTab,
                onOpenSettings = onOpenSettings
            )

            AnimatedVisibility(visible = state.isIncognito) {
                Surface(
                    color = IncognitoBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            tint = IncognitoViolet,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Incognito Chat · RAM only · Not saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = IncognitoViolet,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            onClick = viewModel::burnIncognito,
                            shape = RoundedCornerShape(10.dp),
                            color = PowerBg,
                            modifier = Modifier.height(24.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = PowerFg, modifier = Modifier.size(12.dp))
                                Text("Burn", style = MaterialTheme.typography.labelSmall, color = PowerFg, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Detailed Live Loading Telemetry Card (replaces bare "LOADING WEIGHTS..." strip)
            AnimatedVisibility(visible = loadState != null) {
                loadState?.let { ls ->
                    ModelLoadingTelemetryCard(
                        loadState = ls,
                        onCancel = onCancelLoad,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Live monospace generation telemetry strip
            val liveLine = when {
                loadState != null -> null
                isLoadingModel -> "Preparing engine..."
                state.isGenerating && state.telemetryPhase == "PREFILL" -> {
                    val elapsedSec = state.liveElapsedMs / 1000f
                    String.format(
                        Locale.US,
                        "PREFILL · %.1fs · %dch · RSS %d MB",
                        elapsedSec,
                        state.livePromptChars,
                        state.liveRssMb
                    )
                }
                state.isGenerating -> {
                    val ttftSec = state.liveTtftMs / 1000f
                    val eta = formatEta(state.liveEtaSec)
                    String.format(
                        Locale.US,
                        "TTFT %.1fs · TG %.1f t/s · %d/%d tok · ETA %s · %d MB",
                        ttftSec,
                        state.liveTokPerSec,
                        state.liveGenTokens,
                        state.liveMaxTokens,
                        eta,
                        state.liveRssMb
                    )
                }
                else -> null
            }
            if (liveLine != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianNav)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AccentBlue)
                    )
                    Text(
                        text = liveLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            state.errorMessage?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.dismissError() }
                ) {
                    Text(
                        text = "$err (tap to dismiss)",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (displayedMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (state.isIncognito) IncognitoBg else AccentBlueDim,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (state.isIncognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = if (state.isIncognito) IncognitoViolet else AccentBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Text(if (state.isIncognito) "Incognito" else "v8core", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when {
                                state.isIncognito -> "RAM-only chat · Zero disk trace"
                                isLoaded -> "Ready on $activeLlmName"
                                else -> "Load an MNN model to start chatting."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!isLoaded) {
                            Surface(
                                onClick = onOpenModelsTab,
                                shape = RoundedCornerShape(14.dp),
                                color = AccentBlueDim,
                                modifier = Modifier.height(32.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Open Models",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AccentBlue,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = displayedMessages,
                        key = { it.id },
                        contentType = { it.role }
                    ) { message ->
                        val isActiveStreamingThinking = state.isGenerating &&
                            state.isThinkingActive &&
                            message.id == displayedMessages.lastOrNull()?.id
                        ChatMessageItem(
                            message = message,
                            inMemoryBitmap = state.incognitoThumbnails[message.id],
                            isStreamingThinking = isActiveStreamingThinking,
                            verboseDefault = verboseTelemetry,
                            onCopy = { text -> clipboard.setText(AnnotatedString(text)) },
                            onOpenImage = { bmp, path ->
                                lightbox = LightboxRequest(
                                    bitmap = bmp,
                                    imagePath = path,
                                    title = "Chat Attachment",
                                    subtitle = if (path == null) "RAM only" else null,
                                    canShare = !path.isNullOrBlank() && !state.isIncognito
                                )
                            }
                        )
                    }
                }
            }

            CompactChatComposer(
                text = state.inputText,
                onTextChange = viewModel::updateInput,
                isLoaded = isLoaded,
                isIncognito = state.isIncognito,
                isGenerating = state.isGenerating,
                supportsVision = supportsVision,
                pendingImage = state.pendingImage,
                isEncodingImage = state.isEncodingImage,
                onAttachImage = {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onPreviewPendingImage = { pending ->
                    lightbox = LightboxRequest(
                        bitmap = pending.previewBitmap,
                        imagePath = pending.thumbnailPath.takeIf { it.isNotBlank() },
                        title = "Attached Image",
                        subtitle = "${pending.maxEdgePx}px · Ready",
                        canShare = false
                    )
                },
                onClearPendingImage = viewModel::clearPendingImage,
                onExecuteSlashCommand = { spec ->
                    if (spec.autoExecute) {
                        viewModel.executeSlashCommand(spec.command)
                    } else {
                        viewModel.updateInput("${spec.command} ")
                    }
                },
                onResetKv = viewModel::resetKvCache,
                onSend = { viewModel.sendMessage() },
                onStop = viewModel::stopGeneration
            )
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = ObsidianNav,
            title = { Text("Rename chat", style = MaterialTheme.typography.titleMedium) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianCard, RoundedCornerShape(10.dp))
                        .border(0.5.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(AccentBlue),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameSession(target.id, renameDraft)
                        renameTarget = null
                    }
                ) { Text("Save", color = AccentBlue) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    lightbox?.let { req ->
        val shareAction: (() -> Unit)? = if (req.canShare && !req.imagePath.isNullOrBlank()) {
            { onShareImagePath(req.imagePath) }
        } else {
            null
        }
        FullscreenImageLightbox(
            bitmap = req.bitmap,
            imagePath = req.imagePath,
            title = req.title,
            subtitle = req.subtitle,
            onShare = shareAction,
            onDismiss = { lightbox = null }
        )
    }
}

@Composable
private fun ChatTopBar(
    modelName: String?,
    isLoaded: Boolean,
    isIncognito: Boolean,
    thinkingEnabled: Boolean,
    onToggleIncognito: () -> Unit,
    onToggleThinking: () -> Unit,
    onUnload: () -> Unit,
    onOpenDrawer: () -> Unit,
    onPickModel: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(color = ObsidianBg) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onOpenDrawer, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Chats", modifier = Modifier.size(20.dp))
                }
                Surface(
                    onClick = onPickModel,
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianCard,
                    border = BorderStroke(0.5.dp, ObsidianBorder),
                    modifier = Modifier.weight(1f).height(32.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isLoaded) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = modelName ?: "Select model",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (isLoaded) {
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        onClick = onUnload,
                        shape = CircleShape,
                        color = PowerBg,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Unload model",
                                tint = PowerFg,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                Surface(
                    onClick = onToggleIncognito,
                    shape = CircleShape,
                    color = if (isIncognito) IncognitoBg else ObsidianCard,
                    border = if (isIncognito) BorderStroke(0.5.dp, IncognitoViolet.copy(alpha = 0.6f)) else null,
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.VisibilityOff,
                            contentDescription = "Incognito chat",
                            tint = if (isIncognito) IncognitoViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Surface(
                    onClick = onToggleThinking,
                    shape = RoundedCornerShape(14.dp),
                    color = if (thinkingEnabled) AccentBlueDim else ObsidianCard,
                    modifier = Modifier.height(30.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (thinkingEnabled) "Think" else "Fast",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (thinkingEnabled) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Settings", modifier = Modifier.size(19.dp))
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun HistorySessionCard(
    session: ChatSession,
    selected: Boolean,
    nowMs: Long,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val backendColor = when {
        session.lastModelBackend.equals("llama.cpp", ignoreCase = true) -> LlamaAmber
        session.lastModelBackend.equals("MNN", ignoreCase = true) -> AccentBlue
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) AccentBlueDim.copy(alpha = 0.55f) else ObsidianCard,
        border = BorderStroke(if (selected) 1.dp else 0.5.dp, if (selected) AccentBlue else ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = session.title.ifBlank { "New Chat" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ChatRepository.formatSessionTime(session.updatedAt, nowMs),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(24.dp)) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "Session options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = ObsidianCardHigh
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename", style = MaterialTheme.typography.bodySmall) },
                            onClick = { menuExpanded = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("Export Markdown", style = MaterialTheme.typography.bodySmall) },
                            onClick = { menuExpanded = false; onExport() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", style = MaterialTheme.typography.bodySmall, color = PowerFg) },
                            onClick = { menuExpanded = false; onDelete() }
                        )
                    }
                }
            }
            if (session.lastMessagePreview.isNotBlank()) {
                Text(
                    text = session.lastMessagePreview,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                session.lastModelName?.takeIf { it.isNotBlank() }?.let { rawModel ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ObsidianBg,
                        border = BorderStroke(0.5.dp, ObsidianBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(backendColor))
                            Text(
                                text = ChatRepository.shortenModelName(rawModel),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Text(
                    text = "${session.messageCount} msgs",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                if (session.hasImages) {
                    Icon(
                        Icons.Rounded.Image,
                        contentDescription = "Contains images",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactChatComposer(
    text: String,
    onTextChange: (String) -> Unit,
    isLoaded: Boolean,
    isIncognito: Boolean,
    isGenerating: Boolean,
    supportsVision: Boolean,
    pendingImage: PendingChatImage?,
    isEncodingImage: Boolean,
    onAttachImage: () -> Unit,
    onPreviewPendingImage: (PendingChatImage) -> Unit,
    onClearPendingImage: () -> Unit,
    onExecuteSlashCommand: (SlashCommandSpec) -> Unit,
    onResetKv: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val slashSuggestions = remember(text) {
        if (text.startsWith("/") && !text.contains("\n")) ChatSlashCommands.filterSlashCommands(text)
        else emptyList()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AnimatedVisibility(visible = slashSuggestions.isNotEmpty() && !isGenerating) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth().heightIn(max = 210.dp)
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(slashSuggestions, key = { it.command }) { spec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onExecuteSlashCommand(spec) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = spec.command,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentBlue,
                                maxLines = 1
                            )
                            Text(
                                text = spec.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
        if (pendingImage != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val bmp = remember(pendingImage.thumbnailPath, pendingImage.previewBitmap) {
                        pendingImage.previewBitmap?.asImageBitmap()
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "Attached image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onPreviewPendingImage(pendingImage) }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianCardHigh)
                                .clickable { onPreviewPendingImage(pendingImage) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = "${pendingImage.maxEdgePx}px · Ready",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusGreen,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClearPendingImage, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove image",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isLoaded && !isGenerating) {
                Surface(
                    onClick = onResetKv,
                    shape = CircleShape,
                    color = ObsidianCard,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Reset KV",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianCardHigh,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (supportsVision) 4.dp else 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (supportsVision) {
                        Surface(
                            onClick = { if (isLoaded && !isGenerating && !isEncodingImage) onAttachImage() },
                            shape = CircleShape,
                            color = if (pendingImage != null) AccentBlueDim else Color.Transparent,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Image,
                                    contentDescription = "Attach image",
                                    tint = if (pendingImage != null) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        enabled = !isGenerating,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(AccentBlue),
                        maxLines = 4,
                        modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                        decorationBox = { inner ->
                            if (text.isEmpty()) {
                                Text(
                                    text = when {
                                        !isLoaded -> "Load a model or type /help..."
                                        isIncognito -> "Ask privately (not saved)..."
                                        else -> "Message or /help..."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        },
                    )
                    Spacer(Modifier.width(4.dp))
                    val trimmed = text.trim()
                    val isSlashReady = trimmed.startsWith("/") && trimmed.length > 1
                    val canSend = isSlashReady || (isLoaded && (trimmed.isNotEmpty() || pendingImage != null))
                    Surface(
                        onClick = { if (isGenerating) onStop() else if (canSend) onSend() },
                        shape = CircleShape,
                        color = when {
                            isGenerating -> MaterialTheme.colorScheme.error
                            canSend -> AccentBlue
                            else -> ObsidianCard
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isGenerating) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                                contentDescription = if (isGenerating) "Stop" else "Send",
                                tint = if (isGenerating || canSend) Color(0xFF081426) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageItem(
    message: ChatMessage,
    inMemoryBitmap: android.graphics.Bitmap? = null,
    isStreamingThinking: Boolean,
    verboseDefault: Boolean,
    onCopy: (String) -> Unit,
    onOpenImage: (android.graphics.Bitmap?, String?) -> Unit = { _, _ -> }
) {
    val isUser = message.role == "user"
    var thinkingExpanded by remember(message.id) { mutableStateOf(false) }
    var telemetryExpanded by remember(message.id, verboseDefault) { mutableStateOf(verboseDefault) }

    LaunchedEffect(isStreamingThinking) {
        if (isStreamingThinking) thinkingExpanded = true
    }

    if (message.isSystemNotice) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ObsidianNav,
            border = BorderStroke(0.5.dp, AccentBlue.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = message.modelName ?: "Command",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = ChatRepository.formatClockTime(message.timestampMs),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                MarkdownText(text = message.content, modifier = Modifier.fillMaxWidth())
            }
        }
        return
    }

    if (isUser) {
        val imgThumb by produceState<ImageBitmap?>(initialValue = inMemoryBitmap?.asImageBitmap(), key1 = message.imagePath, key2 = inMemoryBitmap) {
            if (inMemoryBitmap != null) {
                value = inMemoryBitmap.asImageBitmap()
            } else {
                val path = message.imagePath
                if (!path.isNullOrBlank()) {
                    value = withContext(Dispatchers.IO) {
                        ChatImageEncoder.decodeThumbnail(path)?.asImageBitmap()
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
                color = AccentBlueDim,
                modifier = Modifier.widthIn(max = 290.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    imgThumb?.let { bmp ->
                        Image(
                            bitmap = bmp,
                            contentDescription = "User image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .widthIn(max = 240.dp)
                                .heightIn(max = 160.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(0.5.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                .clickable { onOpenImage(inMemoryBitmap, message.imagePath) }
                        )
                    }
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    } else {
        val backendDotColor = when {
            message.modelBackend.equals("llama.cpp", ignoreCase = true) -> LlamaAmber
            message.modelBackend.equals("MNN", ignoreCase = true) -> AccentBlue
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        }
        val backendPill = when {
            message.modelBackend.equals("llama.cpp", ignoreCase = true) -> "GGUF"
            message.modelBackend.equals("MNN", ignoreCase = true) -> "MNN"
            else -> null
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianCard,
            border = BorderStroke(0.5.dp, ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Model attribution + timestamp header
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(backendDotColor)
                    )
                    Text(
                        text = message.modelName?.takeIf { it.isNotBlank() } ?: "Assistant",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (backendPill != null) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = backendDotColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = backendPill,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                color = backendDotColor,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = ChatRepository.formatClockTime(message.timestampMs),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (message.thinking.isNotBlank() || isStreamingThinking) {
                    ChainOfThoughtCard(
                        text = message.thinking,
                        expanded = thinkingExpanded,
                        isStreaming = isStreamingThinking,
                        onToggle = { thinkingExpanded = !thinkingExpanded }
                    )
                }

                if (message.content.isNotEmpty()) {
                    MarkdownText(
                        text = message.content,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (message.thinking.isBlank() && !isStreamingThinking) {
                    Text(
                        text = "...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (message.stats != null || message.content.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = message.stats != null) {
                                    telemetryExpanded = !telemetryExpanded
                                },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val compactFooter = message.stats?.let { st ->
                                String.format(
                                    Locale.US,
                                    "PP %.1f t/s · TG %.1f t/s · %d tok",
                                    st.prefillTokPerSec,
                                    st.decodeTokPerSec,
                                    st.genTokens
                                )
                            } ?: ""
                            Text(
                                text = compactFooter,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (message.content.isNotEmpty()) {
                                IconButton(
                                    onClick = { onCopy(message.content) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy",
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = telemetryExpanded && message.stats != null) {
                            message.stats?.let { st ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ObsidianBg,
                                    border = BorderStroke(0.5.dp, ObsidianBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "PP: %.1f t/s (%d tok / %.2fs) | TG: %.1f t/s (%d tok / %.1fs)",
                                                st.prefillTokPerSec,
                                                st.promptTokens,
                                                st.prefillMs / 1000f,
                                                st.decodeTokPerSec,
                                                st.genTokens,
                                                st.decodeMs / 1000f
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "TTFT: %.2fs | Total: %.1fs | RSS: %d MB | Stop: %s",
                                                st.ttftMs / 1000f,
                                                st.totalMs / 1000f,
                                                st.rssMb,
                                                st.stopReason
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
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
private fun ChainOfThoughtCard(
    text: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val pulseAlpha = if (isStreaming) {
        val transition = rememberInfiniteTransition(label = "think_pulse")
        transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "think_alpha"
        ).value
    } else {
        1f
    }
    val approxTokens = remember(text) {
        if (text.isBlank()) 0 else (text.length / 4).coerceAtLeast(1)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ObsidianBg,
        border = BorderStroke(0.5.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(AccentBlue.copy(alpha = if (isStreaming) pulseAlpha else 0.7f))
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .padding(horizontal = 8.dp)
                ) {
                    if (isStreaming) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .alpha(pulseAlpha)
                                .clip(CircleShape)
                                .background(AccentBlue)
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Psychology,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = AccentBlue
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isStreaming) {
                            "Thinking · $approxTokens tok"
                        } else {
                            "Chain of Thought · $approxTokens tok"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = expanded && text.isNotBlank()) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                    )
                }
            }
        }
    }
}

private fun formatEta(seconds: Int): String {
    if (seconds <= 0) return "--"
    val m = seconds / 60
    val s = seconds % 60
    return if (m > 0) String.format(Locale.US, "%dm%02ds", m, s) else "${s}s"
}
