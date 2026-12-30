package com.v8core.app.ui

import android.util.Log
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.v8core.app.V8CoreApplication
import com.v8core.app.data.ModelKind
import com.v8core.app.engine.EngineLoadState
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.util.ChatImageEncoder
import java.io.File
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.v8core.app.ui.bench.BenchScreen
import com.v8core.app.ui.bench.BenchViewModel
import com.v8core.app.ui.chat.ChatScreen
import com.v8core.app.ui.chat.ChatViewModel
import com.v8core.app.ui.diffusion.DiffusionScreen
import com.v8core.app.ui.diffusion.DiffusionViewModel
import com.v8core.app.ui.models.ModelsScreen
import com.v8core.app.ui.models.ModelsViewModel
import com.v8core.app.ui.settings.SettingsSheet
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianNav
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private enum class V8Tab {
    CHAT,
    DIFFUSION,
    BENCH,
    MODELS
}

private val TabSwitchSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

@Composable
fun V8CoreApp(app: V8CoreApplication) {
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { V8Tab.entries.size })
    val engineMode by app.engine.mode.collectAsState()
    val activeModel by app.activeModel.collectAsState()
    val isBusy by app.isBusy.collectAsState()
    val isLoadingModel by app.isLoadingModel.collectAsState()
    val loadState by app.engine.loadState.collectAsState()
    val supportsVision by app.engine.supportsVision.collectAsState()
    val config by app.settingsRepository.configFlow.collectAsState(initial = app.latestConfig)
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0

    var showSettings by remember { mutableStateOf(false) }
    var settingsToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settingsToast) {
        if (settingsToast != null) {
            kotlinx.coroutines.delay(2500L)
            settingsToast = null
        }
    }

    val chatViewModel = remember(app) {
        ChatViewModel(
            engine = app.engine,
            chatStore = app.chatRepository,
            scope = app.appScope,
            configProvider = { app.latestConfig },
            activeModelProvider = {
                val m = app.activeModel.value?.takeIf { it.kind == ModelKind.LLM }
                m?.name to m?.backendTag
            },
            workerPidProvider = { app.engine.workerPid() },
            onSetThinking = { enable ->
                val updated = app.latestConfig.copy(enableThinking = enable)
                app.appScope.launch {
                    app.settingsRepository.save(updated)
                    app.latestConfig = updated
                }
            },
            onUnloadModel = {
                app.appScope.launch { app.unloadActiveModel() }
            },
            onCopyToClipboard = { md ->
                runCatching {
                    val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("v8core chat", md))
                }
            },
            onBusyChanged = { busy -> app.setBusy(busy) },
            onIncognitoChanged = { enabled -> app.chatIncognito.value = enabled },
            encodeImageUri = { uri -> ChatImageEncoder.encodeFromUri(app, uri) },
            encodeImageUriInMemory = { uri -> ChatImageEncoder.encodeUriInMemory(app, uri) },
            decodeImageThumb = { path -> ChatImageEncoder.decodeThumbnail(path) }
        )
    }

    val diffusionViewModel = remember(app) {
        DiffusionViewModel(
            engine = app.engine,
            modelRepository = app.modelRepository,
            scope = app.appScope,
            sdUpdateFlow = app.engine.sdUpdate,
            sdPreviewFlow = app.engine.sdPreview,
            previewCacheDir = File(app.cacheDir, "sd_out"),
            ephemeralCacheDir = app.ephemeralSdDir(),
            galleryRepository = app.galleryRepository,
            lastEphemeralBitmapProvider = { app.engine.lastSdEphemeralBitmap() },
            clearEphemeralBitmap = { app.engine.clearSdEphemeralBitmap() },
            initialPreviewMode = app.latestConfig.sdPreviewMode,
            taesdManager = app.taesdManager,
            taesdPathProvider = { app.resolveTaesdPath() },
            onUseTaesdChanged = { enabled ->
                app.appScope.launch {
                    app.settingsRepository.save(app.latestConfig.copy(sdUseTaesd = enabled))
                }
            },
            onPreviewModeChanged = { mode ->
                app.appScope.launch {
                    app.settingsRepository.save(app.latestConfig.copy(sdPreviewMode = mode))
                }
            },
            onIncognitoChanged = { enabled -> app.diffusionIncognito.value = enabled },
            onBusyChanged = { busy -> app.setBusy(busy) },
            onMemoryModeChanged = { mode ->
                app.appScope.launch {
                    app.settingsRepository.save(app.latestConfig.copy(diffusionMemoryMode = mode))
                }
            },
            onSamplerChanged = { samplerId ->
                app.appScope.launch {
                    app.settingsRepository.save(app.latestConfig.copy(diffusionSampler = samplerId))
                }
            },
            onStepsChanged = { steps ->
                app.appScope.launch {
                    app.settingsRepository.save(app.latestConfig.copy(diffusionSteps = steps))
                }
            }
        )
    }

    val benchViewModel = remember(app) {
        BenchViewModel(app = app, scope = app.appScope)
    }

    val modelsViewModel = remember(app) {
        ModelsViewModel(app = app, scope = app.appScope)
    }

    val unloadEngine: () -> Unit = remember(app) {
        {
            app.appScope.launch {
                app.unloadActiveModel()
            }
        }
    }

    LaunchedEffect(app, chatViewModel) {
        app.slashCommandHandler = { cmd -> chatViewModel.executeSlashCommand(cmd) }
    }

    LaunchedEffect(app) {
        app.navRequests.collect { targetIdx ->
            val clamped = targetIdx.coerceIn(0, V8Tab.entries.lastIndex)
            pagerState.animateScrollToPage(
                page = clamped,
                animationSpec = TabSwitchSpring
            )
        }
    }

    LaunchedEffect(app) {
        app.chatIncognito.collect { enabled ->
            chatViewModel.setIncognito(enabled)
        }
    }

    LaunchedEffect(app) {
        app.diffusionIncognito.collect { enabled ->
            diffusionViewModel.setIncognito(enabled)
        }
    }

    LaunchedEffect(app) {
        app.burnChatSignal.collect {
            chatViewModel.burnIncognito()
        }
    }

    LaunchedEffect(app) {
        app.burnDiffusionSignal.collect {
            diffusionViewModel.burnIncognitoImage(exitIncognito = false)
        }
    }

    LaunchedEffect(pagerState.targetPage) {
        app.currentTabIndex = pagerState.targetPage
    }

    val navigateToTab: (V8Tab) -> Unit = remember(pagerState, scope) {
        { tab ->
            if (pagerState.targetPage != tab.ordinal) {
                scope.launch {
                    pagerState.animateScrollToPage(
                        page = tab.ordinal,
                        animationSpec = TabSwitchSpring
                    )
                }
            }
        }
    }

    val toggleThinking: () -> Unit = remember(app, modelsViewModel) {
        {
            val updated = app.latestConfig.copy(enableThinking = !app.latestConfig.enableThinking)
            app.appScope.launch {
                app.settingsRepository.save(updated)
                app.latestConfig = updated
                val active = app.activeModel.value
                if (app.engine.mode.value == EngineMode.LLM && active != null && active.kind == ModelKind.LLM) {
                    modelsViewModel.reloadActiveLlm(updated)
                }
            }
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (!imeVisible) {
                CompactBottomBar(
                    selectedIndex = pagerState.targetPage,
                    onSelect = { idx -> navigateToTab(V8Tab.entries[idx]) }
                )
            }
        }
    ) { outerPadding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 3,
            userScrollEnabled = false,
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                            .absoluteValue
                            .coerceIn(0f, 1f)
                        val scale = 1f - (0.015f * pageOffset)
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - (0.15f * pageOffset)
                    }
            ) {
                when (V8Tab.entries[page]) {
                    V8Tab.CHAT -> ChatScreen(
                        viewModel = chatViewModel,
                        activeLlmName = activeModel?.takeIf { it.kind == ModelKind.LLM }?.name,
                        isLoadingModel = isLoadingModel,
                        loadState = loadState,
                        supportsVision = supportsVision,
                        thinkingEnabled = config.enableThinking,
                        verboseTelemetry = config.verboseTelemetry,
                        onToggleThinking = toggleThinking,
                        onCancelLoad = { app.cancelActiveLoad() },
                        onUnload = unloadEngine,
                        onOpenModelsTab = { navigateToTab(V8Tab.MODELS) },
                        onOpenSettings = { showSettings = true },
                        onShareImagePath = { path ->
                            val f = File(path)
                            if (f.exists()) {
                                val item = com.v8core.app.data.GalleryImageItem(
                                    id = "chat:${f.name}",
                                    uriString = "",
                                    filePath = f.absolutePath,
                                    displayName = f.name,
                                    sizeBytes = f.length(),
                                    timestampMs = f.lastModified()
                                )
                                app.galleryRepository.buildShareIntent(item)?.let { shareIntent ->
                                    runCatching {
                                        app.startActivity(
                                            Intent.createChooser(shareIntent, "Share image").apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                    V8Tab.DIFFUSION -> DiffusionScreen(
                        viewModel = diffusionViewModel,
                        engineMode = engineMode,
                        activeDiffusionModel = activeModel?.takeIf { it.kind == ModelKind.DIFFUSION },
                        imeVisible = imeVisible,
                        onShareGalleryItem = { item ->
                            app.galleryRepository.buildShareIntent(item)?.let { shareIntent ->
                                runCatching {
                                    app.startActivity(
                                        Intent.createChooser(shareIntent, "Share image").apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        },
                        onUnload = unloadEngine,
                        onOpenModelsTab = { navigateToTab(V8Tab.MODELS) }
                    )
                    V8Tab.BENCH -> BenchScreen(
                        viewModel = benchViewModel
                    )
                    V8Tab.MODELS -> ModelsScreen(
                        viewModel = modelsViewModel,
                        engineMode = engineMode,
                        activeModel = activeModel,
                        loadState = loadState,
                        isBusy = isBusy,
                        onCancelLoad = { app.cancelActiveLoad() },
                        onModelLoaded = { kind ->
                            navigateToTab(if (kind == ModelKind.LLM) V8Tab.CHAT else V8Tab.DIFFUSION)
                        }
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheetHost(
            app = app,
            config = config,
            isLlmLoaded = engineMode == EngineMode.LLM && activeModel?.kind == ModelKind.LLM,
            modelsViewModel = modelsViewModel,
            onDismiss = { showSettings = false },
            onSavedFeedback = { msg -> settingsToast = msg }
        )
    }

    if (settingsToast != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (imeVisible) 12.dp else 64.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                onClick = { settingsToast = null },
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF1E2633),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = settingsToast.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = AccentBlue,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactBottomBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val items = listOf(
        Triple("Chat", Icons.Rounded.ChatBubbleOutline, Icons.Rounded.ChatBubble),
        Triple("Diffusion", Icons.Rounded.AutoAwesome, Icons.Rounded.AutoAwesome),
        Triple("Bench", Icons.Rounded.Speed, Icons.Rounded.Speed),
        Triple("Models", Icons.Rounded.FolderOpen, Icons.Rounded.Folder),
    )
    Surface(
        color = ObsidianNav,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { idx, (label, idleIcon, activeIcon) ->
                    val selected = idx == selectedIndex
                    val tint by animateColorAsState(
                        if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "navTint",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(idx) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) AccentBlueDim else Color.Transparent)
                                .padding(horizontal = 14.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = if (selected) activeIcon else idleIcon,
                                contentDescription = label,
                                tint = tint,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSheetHost(
    app: V8CoreApplication,
    config: RuntimeConfig,
    isLlmLoaded: Boolean,
    modelsViewModel: ModelsViewModel,
    onDismiss: () -> Unit,
    onSavedFeedback: (String) -> Unit
) {
    SettingsSheet(
        currentConfig = config,
        isLlmLoaded = isLlmLoaded,
        onDismiss = onDismiss,
        onSavedFeedback = onSavedFeedback,
        onSaveAndApply = { newConfig: RuntimeConfig, shouldReload: Boolean ->
            // Always run on app.appScope so dismissing the sheet never cancels save or reload.
            app.appScope.launch {
                Log.i(
                    "v8core_ui",
                    "saveAndApply threads=${newConfig.threads} dyo=${newConfig.dynamicOption} pin=${newConfig.pinBigCores} think=${newConfig.enableThinking} reload=$shouldReload"
                )
                app.settingsRepository.save(newConfig)
                app.latestConfig = newConfig
                app.setDebugServerEnabled(newConfig.debugServerEnabled)
                val active = app.activeModel.value
                if (shouldReload && active != null && active.kind == ModelKind.LLM) {
                    modelsViewModel.reloadActiveLlm(newConfig)
                } else if (app.engine.mode.value == EngineMode.LLM) {
                    app.engine.updateLlmConfig(newConfig.toThinkingOverrideJson())
                }
            }
            onDismiss()
        }
    )
}
