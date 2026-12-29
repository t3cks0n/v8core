package com.v8core.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.v8core.app.V8CoreApplication
import com.v8core.app.data.ModelKind
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.ui.chat.ChatScreen
import com.v8core.app.ui.chat.ChatViewModel
import com.v8core.app.ui.diffusion.DiffusionScreen
import com.v8core.app.ui.diffusion.DiffusionViewModel
import com.v8core.app.ui.models.ModelsScreen
import com.v8core.app.ui.models.ModelsViewModel
import com.v8core.app.ui.settings.SettingsSheet
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private enum class V8Tab(val label: String) {
    CHAT("Chat"),
    DIFFUSION("Diffusion"),
    MODELS("Models")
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

    var showSettings by remember { mutableStateOf(false) }

    val chatViewModel = remember(app) {
        ChatViewModel(
            engine = app.engine,
            chatStore = app.chatRepository,
            scope = app.appScope,
            configProvider = { app.latestConfig },
            onBusyChanged = { busy -> app.setBusy(busy) }
        )
    }

    val diffusionViewModel = remember(app) {
        DiffusionViewModel(
            engine = app.engine,
            modelRepository = app.modelRepository,
            scope = app.appScope,
            onBusyChanged = { busy -> app.setBusy(busy) },
            onMemoryModeChanged = { mode ->
                app.appScope.launch {
                    app.settingsRepository.save(app.latestConfig.copy(diffusionMemoryMode = mode))
                }
            }
        )
    }

    val modelsViewModel = remember(app) {
        ModelsViewModel(app = app, scope = app.appScope)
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                V8Tab.entries.forEach { tab ->
                    val selected = pagerState.targetPage == tab.ordinal
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "nav_tint_${tab.name}"
                    )
                    NavigationBarItem(
                        selected = selected,
                        onClick = { navigateToTab(tab) },
                        icon = {
                            val icon = when (tab) {
                                V8Tab.CHAT -> Icons.Rounded.ChatBubble
                                V8Tab.DIFFUSION -> Icons.Rounded.AutoAwesome
                                V8Tab.MODELS -> Icons.Rounded.Folder
                            }
                            Icon(icon, contentDescription = null, tint = iconTint)
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { outerPadding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 2,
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
                        onOpenModelsTab = { navigateToTab(V8Tab.MODELS) },
                        onOpenSettings = { showSettings = true }
                    )
                    V8Tab.DIFFUSION -> DiffusionScreen(
                        viewModel = diffusionViewModel,
                        engineMode = engineMode,
                        activeDiffusionModel = activeModel?.takeIf { it.kind == ModelKind.DIFFUSION },
                        onOpenModelsTab = { navigateToTab(V8Tab.MODELS) }
                    )
                    V8Tab.MODELS -> ModelsScreen(
                        viewModel = modelsViewModel,
                        engineMode = engineMode,
                        activeModel = activeModel,
                        isBusy = isBusy,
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
            isLlmLoaded = engineMode == EngineMode.LLM && activeModel?.kind == ModelKind.LLM,
            isBusy = isBusy,
            onDismiss = { showSettings = false }
        )
    }
}

@Composable
private fun SettingsSheetHost(
    app: V8CoreApplication,
    isLlmLoaded: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val config by app.settingsRepository.configFlow.collectAsState(initial = app.latestConfig)

    SettingsSheet(
        currentConfig = config,
        isLlmLoaded = isLlmLoaded,
        isBusy = isBusy,
        onDismiss = onDismiss,
        onSave = { updated: RuntimeConfig, reload: Boolean ->
            scope.launch {
                app.settingsRepository.save(updated)
                val current = app.activeModel.value
                if (reload && current != null && current.kind == ModelKind.LLM) {
                    app.loadModel(current, overrideConfig = updated)
                }
            }
        }
    )
}
