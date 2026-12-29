package com.v8core.app.ui.diffusion

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v8core.app.data.InstalledModel
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.DiffusionSampler
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.MemoryMode
import com.v8core.app.ui.components.PrecisionSlider
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.AccentBlueDim
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCard
import com.v8core.app.ui.theme.ObsidianCardHigh
import com.v8core.app.ui.theme.ObsidianNav
import com.v8core.app.ui.theme.StatusAmber
import com.v8core.app.ui.theme.StatusGreen
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private val STEP_PRESETS = listOf(1, 2, 4, 6, 8)
private val BATCH_OPTIONS = listOf(1, 2, 3, 4)
private val MEMORY_MODES = listOf(
    MemoryMode.LOW_RAM to "Low RAM",
    MemoryMode.BALANCED to "Balanced",
    MemoryMode.FAST to "Fast"
)
private val SANA_RESOLUTIONS = listOf(
    Triple(256, 256, "256"),
    Triple(384, 384, "384"),
    Triple(512, 512, "512"),
    Triple(512, 768, "512×768"),
    Triple(768, 512, "768×512")
)
private val PowerBg = Color(0xFF2B1619)
private val PowerFg = Color(0xFFF87171)

@Composable
fun DiffusionScreen(
    viewModel: DiffusionViewModel,
    engineMode: EngineMode,
    activeDiffusionModel: InstalledModel?,
    onUnload: () -> Unit,
    onOpenModelsTab: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showAdvanced by remember { mutableStateOf(false) }

    LaunchedEffect(activeDiffusionModel?.id) {
        viewModel.syncWithActiveModel(activeDiffusionModel)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachInputImage(uri)
        }
    }

    val isSana = state.modelType == DiffusionModelTypes.SANA
    val previewBitmap = state.previewBitmap
    val isLoaded = activeDiffusionModel != null
    val resLabel = if (isSana) "${state.width}×${state.height}" else "512×512"
    val samplerLabel = DiffusionSampler.label(state.samplerId)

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
                        .padding(start = 14.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Diffusion",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = onOpenModelsTab,
                        shape = RoundedCornerShape(15.dp),
                        color = ObsidianCard,
                        border = BorderStroke(0.5.dp, ObsidianBorder),
                        modifier = Modifier.height(30.dp).widthIn(max = 170.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isLoaded) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = activeDiffusionModel?.name ?: "Select SD",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (isLoaded) {
                        Spacer(Modifier.width(5.dp))
                        Surface(
                            onClick = onUnload,
                            shape = CircleShape,
                            color = PowerBg,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.PowerSettingsNew,
                                    contentDescription = "Unload SD model",
                                    tint = PowerFg,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder.copy(alpha = 0.7f))
            }
        }

        // Scrollable studio content
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (engineMode == EngineMode.LLM) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusAmber.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "32-bit RAM: loading Diffusion auto-unloads active LLM.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Studio Viewfinder / Generated Preview
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (previewBitmap == null || (state.isGenerating && state.progress < 100)) {
                    DiffusionCanvasPlaceholder(
                        resolutionLabel = resLabel,
                        samplerLabel = samplerLabel,
                        steps = state.steps,
                        hasModel = isLoaded,
                        isGenerating = state.isGenerating,
                        progressPercent = state.progress,
                        statusLine = state.progressLabel.ifBlank { "Step ${state.currentStep}/${state.steps}" }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(206.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianCard)
                            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Generated preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            onClick = { viewModel.saveLatestToGallery(context) },
                            shape = CircleShape,
                            color = ObsidianBg.copy(alpha = 0.8f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = "Save to gallery",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        if (state.isGenerating) {
                            LinearProgressIndicator(
                                progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }

                if (state.historyImages.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        items(
                            items = state.historyImages,
                            key = { it },
                            contentType = { "render_thumb" }
                        ) { imgPath ->
                            val thumb = state.thumbnails[imgPath]
                            val selected = imgPath == state.latestImagePath
                            LaunchedEffect(imgPath) {
                                if (thumb == null) viewModel.ensureThumbnail(imgPath)
                            }
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            width = if (selected) 1.5.dp else 0.dp,
                                            color = if (selected) AccentBlue else Color.Transparent,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable { viewModel.selectHistoryImage(imgPath) }
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ObsidianCardHigh)
                                        .clickable { viewModel.selectHistoryImage(imgPath) }
                                )
                            }
                        }
                    }
                }
            }

            // Compact borderless prompt field
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianCardHigh, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicTextField(
                    value = state.prompt,
                    onValueChange = viewModel::updatePrompt,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(AccentBlue),
                    minLines = 3,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (state.prompt.isEmpty()) {
                            Text(
                                "Describe the image to generate...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        inner()
                    }
                )
            }

            // Sampler + Steps + Seed + Batch Card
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
                    // Sampler row
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Sampler",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            DiffusionSampler.all.forEach { (id, label) ->
                                val selected = state.samplerId == id
                                Surface(
                                    onClick = { viewModel.updateSampler(id) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Steps row (1 / 2 / 4 / 6 / 8, slider 1..20)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("Steps", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                            Text(
                                "${state.steps}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentBlue,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        STEP_PRESETS.forEach { preset ->
                            val selected = state.steps == preset
                            Surface(
                                onClick = { viewModel.updateSteps(preset) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                modifier = Modifier.height(26.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$preset",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    PrecisionSlider(
                        value = state.steps.toFloat(),
                        onValueChange = { viewModel.updateSteps(it.roundToInt().coerceIn(1, 20)) },
                        valueRange = 1f..20f
                    )

                    // Seed row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .background(ObsidianCardHigh, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            BasicTextField(
                                value = state.seedText,
                                onValueChange = viewModel::updateSeedText,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.labelSmall.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(AccentBlue),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Surface(
                            onClick = { if (!state.lockSeed) viewModel.randomizeSeed() },
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianCardHigh,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Casino, contentDescription = "Random seed", modifier = Modifier.size(16.dp))
                            }
                        }
                        Surface(
                            onClick = viewModel::toggleLockSeed,
                            shape = RoundedCornerShape(10.dp),
                            color = if (state.lockSeed) AccentBlueDim else ObsidianCardHigh,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (state.lockSeed) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                    contentDescription = "Lock seed",
                                    tint = if (state.lockSeed) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Batch & format row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("Batch", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BATCH_OPTIONS.forEach { count ->
                            val selected = state.batchCount == count
                            Surface(
                                onClick = { viewModel.updateBatchCount(count) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                modifier = Modifier.height(26.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$count",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        listOf("PNG", "JPG").forEach { fmt ->
                            val selected = state.outputFormat == fmt
                            Surface(
                                onClick = { viewModel.updateOutputFormat(fmt) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                modifier = Modifier.height(26.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        fmt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Memory Mode 3-segment toggle
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Memory Mode", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MEMORY_MODES.forEach { (code, label) ->
                            val selected = state.memoryMode == code
                            Surface(
                                onClick = { viewModel.updateMemoryMode(code) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                modifier = Modifier.weight(1f).height(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (state.memoryMode == MemoryMode.FAST) {
                        Text(
                            text = "Fast keeps all modules in RAM (may hit 32-bit OOM).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Pipeline / Capabilities Card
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
                    if (isSana) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("text2img" to "Text2Img", "img2img" to "Img2Img").forEach { (code, label) ->
                                val enabled = code == "text2img" || state.supportsImg2Img
                                val selected = state.mode == code
                                Surface(
                                    onClick = { if (enabled) viewModel.updateMode(code) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.weight(1f).height(30.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = when {
                                                selected -> AccentBlue
                                                enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        if (state.mode == "img2img") {
                            Surface(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianCardHigh,
                                modifier = Modifier.fillMaxWidth().height(34.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (state.inputImagePath.isNotBlank()) File(state.inputImagePath).name else "Pick Reference Image",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SANA_RESOLUTIONS.forEach { (w, h, label) ->
                                val selected = state.width == w && state.height == h
                                Surface(
                                    onClick = { viewModel.updateResolution(w, h) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("CFG (2x batch)", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = state.useCfg, onCheckedChange = viewModel::updateUseCfg)
                        }
                        if (state.useCfg) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("CFG Scale", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        String.format(Locale.US, "%.1f", state.cfgScale),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentBlue
                                    )
                                }
                                PrecisionSlider(
                                    value = state.cfgScale,
                                    onValueChange = viewModel::updateCfgScale,
                                    valueRange = 1.0f..12.0f
                                )
                            }
                        }
                    } else {
                        val label = DiffusionModelTypes.label(state.modelType)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ObsidianCardHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "512×512 · Native $label · $samplerLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Model Override",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(visible = showAdvanced) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                DiffusionModelTypes.SD_1_5 to "SD 1.5",
                                DiffusionModelTypes.TAIYI to "Taiyi",
                                DiffusionModelTypes.SANA to "SANA"
                            ).forEach { (code, name) ->
                                val selected = state.modelType == code
                                Surface(
                                    onClick = { viewModel.updateModelType(code) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            state.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }
        }

        // Pinned compact bottom Generate bar
        Surface(
            color = ObsidianNav,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.isGenerating) {
                        Text(
                            text = state.progressLabel.ifBlank { "${state.progress}%" },
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = viewModel::generate,
                        enabled = !state.isGenerating,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBlue,
                            contentColor = Color(0xFF081426)
                        ),
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                state.isGenerating -> "Generating..."
                                state.batchCount > 1 -> "Generate ${state.batchCount}"
                                else -> "Generate"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
