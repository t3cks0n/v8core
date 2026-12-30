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
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v8core.app.data.ChatMessage
import com.v8core.app.engine.EngineLoadState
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
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val isLoaded = activeLlmName != null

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
                modifier = Modifier.width(260.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(start = 14.dp, end = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Chats", style = MaterialTheme.typography.titleMedium)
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
                    HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(
                            items = state.sessions,
                            key = { it.id },
                            contentType = { "drawer_session" }
                        ) { session ->
                            val selected = session.id == state.activeSession.id
                            Surface(
                                onClick = {
                                    viewModel.selectSession(session.id)
                                    scope.launch { drawerState.close() }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) AccentBlueDim else Color.Transparent,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(38.dp)
                                        .padding(start = 10.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = session.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.deleteSession(session.id) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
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
                            onCopy = { text -> clipboard.setText(AnnotatedString(text)) }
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
                onClearPendingImage = viewModel::clearPendingImage,
                onResetKv = viewModel::resetKvCache,
                onSend = { viewModel.sendMessage() },
                onStop = viewModel::stopGeneration
            )
        }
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
    onClearPendingImage: () -> Unit,
    onResetKv: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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
                    val bmp = remember(pendingImage.thumbnailPath) {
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
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianCardHigh),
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
                        enabled = isLoaded && !isGenerating,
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
                                        !isLoaded -> "Load a model first"
                                        isIncognito -> "Ask privately (not saved)..."
                                        else -> "Message..."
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
                    val canSend = isLoaded && text.isNotBlank()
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
    onCopy: (String) -> Unit
) {
    val isUser = message.role == "user"
    var thinkingExpanded by remember(message.id) { mutableStateOf(false) }
    var telemetryExpanded by remember(message.id, verboseDefault) { mutableStateOf(verboseDefault) }

    LaunchedEffect(isStreamingThinking) {
        if (isStreamingThinking) thinkingExpanded = true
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
