package com.v8core.app.ui.diffusion

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.v8core.app.data.InstalledModel
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.MemoryMode
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private val STEP_PRESETS = listOf(4, 6, 10, 20)
private val BATCH_OPTIONS = listOf(1, 2, 3, 4)
private val MEMORY_MODES = listOf(
    MemoryMode.LOW_RAM to "Low RAM",
    MemoryMode.BALANCED to "Balanced",
    MemoryMode.FAST to "Fast"
)
private val SANA_RESOLUTIONS = listOf(
    256 to 256,
    384 to 384,
    512 to 512,
    512 to 768,
    768 to 512
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffusionScreen(
    viewModel: DiffusionViewModel,
    engineMode: EngineMode,
    activeDiffusionModel: InstalledModel?,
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

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                title = { Text("Diffusion Studio") },
                actions = {
                    AssistChip(
                        onClick = onOpenModelsTab,
                        leadingIcon = {
                            Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text(activeDiffusionModel?.name ?: "No SD model") },
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isGenerating || state.progress > 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { state.progress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    state.progressLabel.ifBlank { "${state.progress}%" },
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    String.format(Locale.US, "%02d:%02d", state.elapsedSeconds / 60, state.elapsedSeconds % 60),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Button(
                        onClick = viewModel::generate,
                        enabled = !state.isGenerating,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.isGenerating) {
                                "Generating..."
                            } else if (state.batchCount > 1) {
                                "Generate ${state.batchCount} Images"
                            } else {
                                "Generate Image"
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (engineMode == EngineMode.LLM) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "32-bit RAM limit: loading a Diffusion model auto-unloads the active LLM.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.prompt,
                onValueChange = viewModel::updatePrompt,
                label = { Text("Image prompt") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            // Steps + Quick Presets
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Steps", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${state.steps}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        STEP_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = state.steps == preset,
                                onClick = { viewModel.updateSteps(preset) },
                                label = { Text("$preset") }
                            )
                        }
                    }
                    Slider(
                        value = state.steps.toFloat(),
                        onValueChange = { viewModel.updateSteps(it.roundToInt()) },
                        valueRange = 1f..50f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = state.seedText,
                            onValueChange = viewModel::updateSeedText,
                            label = { Text("Seed (-1 random)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = viewModel::randomizeSeed, enabled = !state.lockSeed) {
                            Icon(Icons.Rounded.Casino, contentDescription = "Randomize seed")
                        }
                        FilterChip(
                            selected = state.lockSeed,
                            onClick = viewModel::toggleLockSeed,
                            leadingIcon = {
                                Icon(
                                    if (state.lockSeed) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Lock") }
                        )
                    }
                }
            }

            // Batch & Format + Memory Mode
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Batch", style = MaterialTheme.typography.labelMedium)
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                BATCH_OPTIONS.forEachIndexed { idx, count ->
                                    SegmentedButton(
                                        selected = state.batchCount == count,
                                        onClick = { viewModel.updateBatchCount(count) },
                                        shape = SegmentedButtonDefaults.itemShape(idx, BATCH_OPTIONS.size)
                                    ) { Text("$count") }
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Format", style = MaterialTheme.typography.labelMedium)
                            SingleChoiceSegmentedButtonRow {
                                listOf("PNG", "JPG").forEachIndexed { idx, fmt ->
                                    SegmentedButton(
                                        selected = state.outputFormat == fmt,
                                        onClick = { viewModel.updateOutputFormat(fmt) },
                                        shape = SegmentedButtonDefaults.itemShape(idx, 2)
                                    ) { Text(fmt) }
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Memory Mode (applies on model load)", style = MaterialTheme.typography.labelMedium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            MEMORY_MODES.forEachIndexed { idx, (code, label) ->
                                SegmentedButton(
                                    selected = state.memoryMode == code,
                                    onClick = { viewModel.updateMemoryMode(code) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, MEMORY_MODES.size)
                                ) { Text(label) }
                            }
                        }
                        if (state.memoryMode == MemoryMode.FAST) {
                            Text(
                                text = "Warning: Fast keeps all modules in RAM and may hit 32-bit OOM limits.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Resolution & Guidance Card (gated by real model capability)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Resolution & Guidance", style = MaterialTheme.typography.titleSmall)
                    if (isSana) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = state.mode == "text2img",
                                onClick = { viewModel.updateMode("text2img") },
                                shape = SegmentedButtonDefaults.itemShape(0, 2)
                            ) { Text("Text2Img") }
                            SegmentedButton(
                                selected = state.mode == "img2img",
                                onClick = { viewModel.updateMode("img2img") },
                                enabled = state.supportsImg2Img,
                                shape = SegmentedButtonDefaults.itemShape(1, 2)
                            ) { Text("Img2Img") }
                        }

                        if (state.mode == "img2img") {
                            OutlinedButton(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (state.inputImagePath.isNotBlank()) {
                                        "Ref: ${File(state.inputImagePath).name}"
                                    } else {
                                        "Pick Reference Image"
                                    }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SANA_RESOLUTIONS.forEach { (w, h) ->
                                FilterChip(
                                    selected = state.width == w && state.height == h,
                                    onClick = { viewModel.updateResolution(w, h) },
                                    label = { Text("${w}×${h}") }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Use CFG (2x batch)", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = state.useCfg, onCheckedChange = viewModel::updateUseCfg)
                        }

                        if (state.useCfg) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("CFG Scale", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        String.format(Locale.US, "%.1f", state.cfgScale),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = state.cfgScale,
                                    onValueChange = viewModel::updateCfgScale,
                                    valueRange = 1.0f..12.0f
                                )
                            }
                        }
                    } else {
                        val label = DiffusionModelTypes.label(state.modelType)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "512×512 · Native $label (fixed CFG 7.5, text2img only in MNN)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }

                    // Expandable Advanced modelType override
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Advanced Model Override",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(visible = showAdvanced) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                DiffusionModelTypes.SD_1_5 to "SD 1.5",
                                DiffusionModelTypes.TAIYI to "Taiyi",
                                DiffusionModelTypes.SANA to "SANA"
                            ).forEach { (code, name) ->
                                FilterChip(
                                    selected = state.modelType == code,
                                    onClick = { viewModel.updateModelType(code) },
                                    label = { Text(name) }
                                )
                            }
                        }
                    }
                }
            }

            state.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Preview card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = "Generated image preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Image,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.saveLatestToGallery(context) },
                        enabled = previewBitmap != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save to Gallery")
                    }
                }
            }

            if (state.historyImages.isNotEmpty()) {
                Text("Previous Renders", style = MaterialTheme.typography.titleSmall)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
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
                                contentDescription = "Previous render",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (selected) 2.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { viewModel.selectHistoryImage(imgPath) }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { viewModel.selectHistoryImage(imgPath) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Image,
                                    contentDescription = null,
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
