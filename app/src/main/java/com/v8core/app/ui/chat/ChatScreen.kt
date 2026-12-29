package com.v8core.app.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v8core.app.data.ChatMessage
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.ObsidianNav
import com.v8core.app.ui.theme.StatusGreen
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    activeLlmName: String?,
    isLoadingModel: Boolean,
    thinkingEnabled: Boolean,
    onToggleThinking: () -> Unit,
    onOpenModelsTab: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val isLoaded = activeLlmName != null

    LaunchedEffect(state.activeSession.messages.size, state.activeSession.messages.lastOrNull()?.content?.length) {
        if (state.activeSession.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.activeSession.messages.lastIndex)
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
                thinkingEnabled = thinkingEnabled,
                onToggleThinking = onToggleThinking,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onPickModel = onOpenModelsTab,
                onOpenSettings = onOpenSettings
            )

            val statusText = when {
                isLoadingModel -> "Loading weights..."
                state.isGenerating && state.liveTokPerSec > 0f ->
                    String.format(Locale.US, "%.1f tok/s", state.liveTokPerSec)
                state.isGenerating -> "Prefilling..."
                else -> null
            }
            if (statusText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianNav)
                        .padding(horizontal = 12.dp, vertical = 3.dp),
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
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentBlue,
                        maxLines = 1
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

            if (state.activeSession.messages.isEmpty()) {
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
                            color = AccentBlueDim,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Text("v8core", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (isLoaded) "Ready on $activeLlmName" else "Load an MNN model to start chatting.",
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
                        items = state.activeSession.messages,
                        key = { it.id },
                        contentType = { it.role }
                    ) { message ->
                        val isActiveStreamingThinking = state.isGenerating &&
                            state.isThinkingActive &&
                            message.id == state.activeSession.messages.lastOrNull()?.id
                        ChatMessageItem(
                            message = message,
                            isStreamingThinking = isActiveStreamingThinking,
                            onCopy = { text -> clipboard.setText(AnnotatedString(text)) }
                        )
                    }
                }
            }

            CompactChatComposer(
                text = state.inputText,
                onTextChange = viewModel::updateInput,
                isLoaded = isLoaded,
                isGenerating = state.isGenerating,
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
    thinkingEnabled: Boolean,
    onToggleThinking: () -> Unit,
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
                IconButton(onClick = onOpenDrawer, modifier = Modifier.size(38.dp)) {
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
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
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
    isGenerating: Boolean,
    onResetKv: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                                text = if (isLoaded) "Message..." else "Load a model first",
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

@Composable
private fun ChatMessageItem(
    message: ChatMessage,
    isStreamingThinking: Boolean,
    onCopy: (String) -> Unit
) {
    val isUser = message.role == "user"
    var thinkingExpanded by remember(message.id) { mutableStateOf(false) }

    LaunchedEffect(isStreamingThinking) {
        if (isStreamingThinking) thinkingExpanded = true
    }

    if (isUser) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
                color = AccentBlueDim,
                modifier = Modifier.widthIn(max = 290.dp)
            ) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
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
                if (message.thinking.isNotEmpty()) {
                    ThinkingBlock(
                        text = message.thinking,
                        expanded = thinkingExpanded,
                        isStreaming = isStreamingThinking,
                        onToggle = { thinkingExpanded = !thinkingExpanded }
                    )
                }

                if (message.content.isNotEmpty()) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else if (message.thinking.isEmpty()) {
                    Text(
                        text = "...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (message.stats != null || message.content.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val footer = message.stats?.let { st ->
                            val cancelTag = if (st.cancelled) " · stopped" else ""
                            String.format(
                                Locale.US,
                                "%d ms · %.1f tok/s · %d tok%s",
                                st.prefillMs,
                                st.decodeTokPerSec,
                                st.genTokens,
                                cancelTag
                            )
                        } ?: ""
                        Text(
                            text = footer,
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
                }
            }
        }
    }
}

@Composable
private fun ThinkingBlock(
    text: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val pulseAlpha = if (isStreaming) {
        val transition = rememberInfiniteTransition(label = "think_pulse")
        transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "think_alpha"
        ).value
    } else {
        1f
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ObsidianCardHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .padding(horizontal = 8.dp)
                    .alpha(pulseAlpha)
            ) {
                Icon(
                    Icons.Rounded.Psychology,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AccentBlue
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (isStreaming) "Reasoning..." else "Reasoning",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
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
