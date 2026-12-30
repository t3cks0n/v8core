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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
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
import com.v8core.app.engine.SdPreviewMode
import com.v8core.app.ui.components.FullscreenImageLightbox
import com.v8core.app.ui.components.LightboxRequest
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

private val BATCH_OPTIONS = listOf(1, 2, 3, 4)
private val CLIP_SKIP_OPTIONS = listOf(1, 2, 3)
private val MEMORY_MODES = listOf(
    MemoryMode.LOW_RAM to "Low RAM",
    MemoryMode.BALANCED to "Balanced",
    MemoryMode.FAST to "Fast"
)
private val ASPECT_PRESETS = listOf(
    Triple("1:1", 512, 512),
    Triple("3:4", 384, 512),
    Triple("4:3", 512, 384),
    Triple("9:16", 384, 640)
)
private val PowerBg = Color(0xFF2B1619)
private val PowerFg = Color(0xFFF87171)
private val IncognitoViolet = Color(0xFFA78BFA)
private val IncognitoBg = Color(0xFF1F192E)

@Composable
fun DiffusionScreen(
    viewModel: DiffusionViewModel,
    engineMode: EngineMode,
    activeDiffusionModel: InstalledModel?,
    imeVisible: Boolean,
    onShareGalleryItem: (com.v8core.app.data.GalleryImageItem) -> Unit = {},
    onUnload: () -> Unit,
    onOpenModelsTab: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showAdvanced by remember { mutableStateOf(false) }
    var showNegative by remember { mutableStateOf(false) }
    var lightbox by remember { mutableStateOf<LightboxRequest?>(null) }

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

    val previewBitmap = state.previewBitmap
    val isLoaded = activeDiffusionModel != null
    val resLabel = "${state.width}×${state.height}"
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
                        onClick = viewModel::toggleIncognito,
                        shape = CircleShape,
                        color = if (state.isIncognito) IncognitoBg else ObsidianCard,
                        border = if (state.isIncognito) BorderStroke(0.5.dp, IncognitoViolet.copy(alpha = 0.6f)) else BorderStroke(0.5.dp, ObsidianBorder),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.VisibilityOff,
                                contentDescription = "Incognito diffusion",
                                tint = if (state.isIncognito) IncognitoViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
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
                                text = "Incognito Diffusion · RAM only · Gallery & prompts not saved",
                                style = MaterialTheme.typography.labelSmall,
                                color = IncognitoViolet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = { viewModel.burnIncognitoImage(exitIncognito = false) },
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
            }
        }

        // Scrollable studio content (imePadding keeps prompt flush above Gboard when bar hides)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .imePadding()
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

            // Minimalist OCD-free Canvas / Live Preview
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val showLivePreview = state.isGenerating && state.isShowingPreview && previewBitmap != null
                if (previewBitmap == null || (state.isGenerating && !state.isShowingPreview && state.progress < 100)) {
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
                            .height(184.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianCard)
                            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                            .clickable(enabled = !state.isGenerating) {
                                lightbox = LightboxRequest(
                                    bitmap = if (state.isIncognito) viewModel.currentIncognitoBitmap() else null,
                                    imagePath = if (!state.isIncognito) state.latestImagePath else null,
                                    title = state.selectedGalleryItem?.displayName
                                        ?: activeDiffusionModel?.name
                                        ?: "Diffusion Output",
                                    subtitle = if (state.isIncognito) "RAM only · $resLabel" else resLabel,
                                    canShare = !state.isIncognito && state.selectedGalleryItem != null
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.animation.Crossfade(
                            targetState = previewBitmap,
                            label = "sdLivePreview"
                        ) { bmp ->
                            Image(
                                bitmap = bmp,
                                contentDescription = if (showLivePreview) "Live preview" else "Generated preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (showLivePreview) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianBg.copy(alpha = 0.80f),
                                border = BorderStroke(0.5.dp, ObsidianBorder),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = "Step ${state.currentStep}/${state.steps} · ${state.previewMode.label} preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentBlue,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        } else {
                            if (state.isIncognito && state.incognitoResultReady) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IncognitoBg.copy(alpha = 0.90f),
                                    border = BorderStroke(0.5.dp, IncognitoViolet.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        text = "Not saved to gallery",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IncognitoViolet,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val selectedGal = state.selectedGalleryItem
                                if (!state.isIncognito && selectedGal != null) {
                                    Surface(
                                        onClick = { onShareGalleryItem(selectedGal) },
                                        shape = CircleShape,
                                        color = ObsidianBg.copy(alpha = 0.8f),
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Surface(
                                        onClick = { viewModel.deleteGalleryItem(selectedGal) },
                                        shape = CircleShape,
                                        color = PowerBg.copy(alpha = 0.9f),
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = PowerFg, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                                Surface(
                                    onClick = { viewModel.saveLatestToGallery(context) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = ObsidianBg.copy(alpha = 0.84f),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Download,
                                            contentDescription = if (state.isIncognito) "Save Copy" else "Save to gallery",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        if (state.isIncognito) {
                                            Text("Save Copy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                                        }
                                    }
                                }
                            }
                        }
                        if (state.isGenerating) {
                            LinearProgressIndicator(
                                progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                                color = AccentBlue,
                                trackColor = ObsidianCardHigh,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(3.dp)
                            )
                        }
                    }
                }

                if (!state.isIncognito && state.galleryItems.isNotEmpty()) {
                    Text(
                        text = "Recent (${state.galleryItems.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        items(
                            items = state.galleryItems,
                            key = { it.id },
                            contentType = { "gallery_thumb" }
                        ) { item ->
                            val thumbKey = item.filePath.ifBlank { item.uriString }
                            val thumb = state.thumbnails[thumbKey]
                            val selected = state.selectedGalleryItem?.id == item.id ||
                                (item.filePath.isNotBlank() && item.filePath == state.latestImagePath)
                            LaunchedEffect(item.id) {
                                if (thumb == null) viewModel.ensureGalleryThumbnail(context, item)
                            }
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = item.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (selected) 1.5.dp else 0.5.dp,
                                            color = if (selected) AccentBlue else ObsidianBorder,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable { viewModel.selectGalleryItem(item) }
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ObsidianCardHigh)
                                        .border(0.5.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                        .clickable { viewModel.selectGalleryItem(item) }
                                )
                            }
                        }
                    }
                }
            }

            // Compact borderless positive prompt (grows naturally from 1..4 lines)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        minLines = 1,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (state.prompt.isEmpty()) {
                                Text(
                                    "Describe the image...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    )
                }

                // Collapsible Negative Prompt
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = { showNegative = !showNegative },
                        shape = RoundedCornerShape(10.dp),
                        color = if (showNegative || state.negativePrompt.isNotBlank()) AccentBlueDim else ObsidianCard,
                        modifier = Modifier.height(26.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                if (showNegative) Icons.Rounded.ExpandLess else Icons.Rounded.Add,
                                contentDescription = null,
                                tint = if (showNegative || state.negativePrompt.isNotBlank()) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (showNegative) "Negative prompt" else "+ Negative prompt",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (showNegative || state.negativePrompt.isNotBlank()) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                AnimatedVisibility(visible = showNegative) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianCard, RoundedCornerShape(10.dp))
                            .border(0.5.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        BasicTextField(
                            value = state.negativePrompt,
                            onValueChange = viewModel::updateNegativePrompt,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(AccentBlue),
                            minLines = 1,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (state.negativePrompt.isEmpty()) {
                                    Text(
                                        "blurry, watermark, distorted...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        )
                    }
                }
            }

            // Sampling Card (slider-only steps, CFG Scale, CLIP Skip)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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

                    // Pure PrecisionSlider for Steps (no quick buttons)
                    SdSliderRow(
                        label = "Steps",
                        valueText = "${state.steps}",
                        value = state.steps.toFloat(),
                        range = 1f..20f,
                        onValueChange = { viewModel.updateSteps(it.roundToInt().coerceIn(1, 20)) }
                    )

                    // CFG Scale PrecisionSlider
                    SdSliderRow(
                        label = "CFG Scale",
                        valueText = String.format(Locale.US, "%.1f", state.cfgScale),
                        value = state.cfgScale,
                        range = 1.0f..15.0f,
                        onValueChange = { viewModel.updateCfgScale(((it * 2f).roundToInt() / 2f).coerceIn(1.0f, 15.0f)) }
                    )
                    if (state.samplerId == DiffusionSampler.LCM && state.cfgScale > 1.05f) {
                        Text(
                            text = "LCM runs ~2x faster at CFG 1.0",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusAmber,
                            maxLines = 1
                        )
                    }

                    // CLIP Skip pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("CLIP Skip", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            CLIP_SKIP_OPTIONS.forEach { skip ->
                                val selected = state.clipSkip == skip
                                Surface(
                                    onClick = { viewModel.updateClipSkip(skip) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "$skip",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (false) {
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
                    }
                }
            }

            // Resolution Card (aspect presets + W/H PrecisionSliders)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Resolution", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            ASPECT_PRESETS.forEach { (label, w, h) ->
                                val selected = state.width == w && state.height == h
                                Surface(
                                    onClick = { viewModel.updateResolution(w, h) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SdSliderRow(
                        label = "Width",
                        valueText = "${state.width}",
                        value = state.width.toFloat(),
                        range = 256f..768f,
                        onValueChange = { viewModel.updateResolution(((it / 64f).roundToInt() * 64).coerceIn(256, 768), state.height) }
                    )
                    SdSliderRow(
                        label = "Height",
                        valueText = "${state.height}",
                        value = state.height.toFloat(),
                        range = 256f..768f,
                        onValueChange = { viewModel.updateResolution(state.width, ((it / 64f).roundToInt() * 64).coerceIn(256, 768)) }
                    )

                    if (!isLoaded) {
                        Text(
                            text = "Select a .gguf / .safetensors / .ckpt model in Models → SD",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            // Seed / Batch / Memory Card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(0.5.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("Fast VAE (TAESD)", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = when {
                                    state.taesdDownloading -> "Downloading ${(state.taesdProgress * 100).toInt()}%..."
                                    state.taesdInstalled -> "TAESD 1.3 ready"
                                    else -> "9.3 MB · ~100x faster CPU decode"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.taesdInstalled) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (state.taesdInstalled) {
                            Switch(
                                checked = state.useTaesd,
                                onCheckedChange = viewModel::toggleUseTaesd
                            )
                        } else {
                            Surface(
                                onClick = { if (!state.taesdDownloading) viewModel.downloadTaesd() },
                                shape = RoundedCornerShape(10.dp),
                                color = AccentBlueDim,
                                modifier = Modifier.height(28.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (state.taesdDownloading) "${(state.taesdProgress * 100).toInt()}%" else "Get TAESD",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AccentBlue,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (state.taesdDownloading) {
                        LinearProgressIndicator(
                            progress = { state.taesdProgress.coerceIn(0f, 1f) },
                            color = AccentBlue,
                            trackColor = ObsidianCardHigh,
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Live Preview", style = MaterialTheme.typography.bodySmall)
                            if (!state.taesdInstalled) {
                                Text(
                                    text = "Install TAESD for TAE mode",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            SdPreviewMode.entries.forEach { mode ->
                                val enabled = mode != SdPreviewMode.TAE || state.taesdInstalled
                                val selected = state.previewMode == mode
                                Surface(
                                    onClick = { if (enabled) viewModel.updatePreviewMode(mode) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AccentBlueDim else ObsidianCardHigh,
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                selected -> AccentBlue
                                                enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.isGenerating && state.latestLogLine.isNotBlank()) {
                        Text(
                            text = "> ${state.latestLogLine}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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

        // Pinned compact bottom Generate bar (hidden while keyboard is open to avoid wasted gap)
        if (!imeVisible) {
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
                            onClick = { if (state.isGenerating) viewModel.cancelGeneration() else viewModel.generate() },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isGenerating) Color(0xFFEF4444) else AccentBlue,
                                contentColor = if (state.isGenerating) Color.White else Color(0xFF081426)
                            ),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    state.isGenerating -> "Stop Generation"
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
    lightbox?.let { req ->
        val shareHandler: (() -> Unit)? = if (req.canShare && state.selectedGalleryItem != null) {
            { onShareGalleryItem(state.selectedGalleryItem!!) }
        } else {
            null
        }
        FullscreenImageLightbox(
            bitmap = req.bitmap,
            imagePath = req.imagePath,
            title = req.title,
            subtitle = req.subtitle,
            onShare = shareHandler,
            onDismiss = { lightbox = null }
        )
    }
}

@Composable
private fun SdSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Surface(shape = RoundedCornerShape(6.dp), color = ObsidianCardHigh) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        PrecisionSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
