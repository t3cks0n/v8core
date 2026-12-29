package com.v8core.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

private enum class V8Tab(val label: String) {
    CHAT("Chat"),
    DIFFUSION("Diffusion"),
    MODELS("Models")
}

@Composable
fun V8CoreApp(app: V8CoreApplication) {
    val scope = rememberCoroutineScope()
    val engineMode by app.engine.mode.collectAsState()
    val activeModel by app.activeModel.collectAsState()
    val isBusy by app.isBusy.collectAsState()
    val isLoadingModel by app.isLoadingModel.collectAsState()
    val runtimeConfig by app.settingsRepository.configFlow.collectAsState(initial = RuntimeConfig())

    var selectedTab by rememberSaveable { mutableStateOf(V8Tab.CHAT) }
    var showSettings by remember { mutableStateOf(false) }

    val chatViewModel = remember(app) {
        ChatViewModel(
            engine = app.engine,
            chatStore = app.chatRepository,
            scope = app.appScope,
            configProvider = { runtimeConfig },
            onBusyChanged = { busy -> app.setBusy(busy) }
        )
    }

    val diffusionViewModel = remember(app) {
        DiffusionViewModel(
            engine = app.engine,
            modelRepository = app.modelRepository,
            scope = app.appScope,
            onBusyChanged = { busy -> app.setBusy(busy) }
        )
    }

    val modelsViewModel = remember(app) {
        ModelsViewModel(app = app, scope = app.appScope)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == V8Tab.CHAT,
                    onClick = { selectedTab = V8Tab.CHAT },
                    icon = { Icon(Icons.Rounded.ChatBubble, contentDescription = null) },
                    label = { Text(V8Tab.CHAT.label) }
                )
                NavigationBarItem(
                    selected = selectedTab == V8Tab.DIFFUSION,
                    onClick = { selectedTab = V8Tab.DIFFUSION },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Text(V8Tab.DIFFUSION.label) }
                )
                NavigationBarItem(
                    selected = selectedTab == V8Tab.MODELS,
                    onClick = { selectedTab = V8Tab.MODELS },
                    icon = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    label = { Text(V8Tab.MODELS.label) }
                )
            }
        }
    ) { outerPadding ->
        Box(modifier = Modifier.padding(outerPadding)) {
            when (selectedTab) {
                V8Tab.CHAT -> ChatScreen(
                    viewModel = chatViewModel,
                    activeLlmName = activeModel?.takeIf { it.kind == ModelKind.LLM }?.name,
                    isLoadingModel = isLoadingModel,
                    onOpenModelsTab = { selectedTab = V8Tab.MODELS },
                    onOpenSettings = { showSettings = true }
                )
                V8Tab.DIFFUSION -> DiffusionScreen(
                    viewModel = diffusionViewModel,
                    engineMode = engineMode,
                    activeDiffusionName = activeModel?.takeIf { it.kind == ModelKind.DIFFUSION }?.name,
                    onOpenModelsTab = { selectedTab = V8Tab.MODELS }
                )
                V8Tab.MODELS -> ModelsScreen(
                    viewModel = modelsViewModel,
                    engineMode = engineMode,
                    activeModel = activeModel,
                    isBusy = isBusy,
                    onModelLoaded = { kind ->
                        selectedTab = if (kind == ModelKind.LLM) V8Tab.CHAT else V8Tab.DIFFUSION
                    }
                )
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            currentConfig = runtimeConfig,
            isLlmLoaded = engineMode == EngineMode.LLM && activeModel?.kind == ModelKind.LLM,
            isBusy = isBusy,
            onDismiss = { showSettings = false },
            onSave = { updated, reload ->
                scope.launch {
                    app.settingsRepository.save(updated)
                    val current = activeModel
                    if (reload && current != null && current.kind == ModelKind.LLM) {
                        app.loadModel(current, overrideConfig = updated)
                    }
                }
            }
        )
    }
}
