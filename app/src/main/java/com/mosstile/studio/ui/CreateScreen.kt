package com.mosstile.studio.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosstile.studio.ui.theme.MossAmber
import com.mosstile.studio.ui.theme.MossBorder
import com.mosstile.studio.ui.theme.MossError
import com.mosstile.studio.ui.theme.MossPrimary
import com.mosstile.studio.ui.theme.MossSurface
import com.mosstile.studio.ui.theme.MossSurfaceElevated
import com.mosstile.studio.ui.theme.MossTextMuted
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CreateScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onOpenModelsTab: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importImageForUpscaling(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Previous Run Interrupted (Android LMK / Crash Diagnostic Report)
        state.previousCrashReport?.let { report ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MossError.copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, MossError.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Previous run closed by Android (Low Memory / Crash)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MossError,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(report))
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text("Copy", fontSize = 11.sp, color = MossPrimary)
                        }
                        TextButton(
                            onClick = { viewModel.dismissCrashReport() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text("Dismiss", fontSize = 11.sp, color = MossTextMuted)
                        }
                    }
                    Text(
                        text = report,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFFFD8D8)
                    )
                    Text(
                        text = "Tip: Keep Low-RAM Sequential Mode ON (Models tab), use the Compact Q2_K/IQ2_XXS bundle on 8 GB phones, or lower Base Size to 384×384.",
                        fontSize = 11.sp,
                        color = MossTextMuted
                    )
                }
            }
        }

        // Model Readiness Banner
        if (!state.modelPaths.isComplete()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MossAmber.copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, MossAmber.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MossAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "MOSS-Image weights not set up yet",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = MossAmber
                        )
                        Text(
                            text = "Download a mobile GGUF bundle or import files to run offline.",
                            fontSize = 12.sp,
                            color = MossTextMuted
                        )
                    }
                    TextButton(onClick = onOpenModelsTab) {
                        Text("Setup", color = MossAmber, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Preview Canvas Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MossSurface),
            border = BorderStroke(1.dp, MossBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val base = state.baseBitmap
                val up = state.upscaledBitmap
                val live = state.livePreviewBitmap

                when {
                    state.isRunning && live != null -> {
                        TileGridOverlayPreview(
                            bitmap = live,
                            gridPlan = state.gridPlan,
                            currentTileIndex = state.currentTileIndex,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    base != null && up != null -> {
                        when (state.previewMode) {
                            PreviewMode.SPLIT -> BeforeAfterComparisonView(
                                baseBitmap = base,
                                upscaledBitmap = up,
                                modifier = Modifier.fillMaxWidth()
                            )
                            PreviewMode.UPSCALED -> TileGridOverlayPreview(
                                bitmap = up,
                                gridPlan = null,
                                currentTileIndex = -1,
                                modifier = Modifier.fillMaxWidth()
                            )
                            PreviewMode.BASE -> TileGridOverlayPreview(
                                bitmap = base,
                                gridPlan = null,
                                currentTileIndex = -1,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = state.previewMode == PreviewMode.SPLIT,
                                onClick = { viewModel.updatePreviewMode(PreviewMode.SPLIT) },
                                label = { Text("Compare Split") }
                            )
                            FilterChip(
                                selected = state.previewMode == PreviewMode.UPSCALED,
                                onClick = { viewModel.updatePreviewMode(PreviewMode.UPSCALED) },
                                label = { Text("Upscaled (${up.width}×${up.height})") }
                            )
                            FilterChip(
                                selected = state.previewMode == PreviewMode.BASE,
                                onClick = { viewModel.updatePreviewMode(PreviewMode.BASE) },
                                label = { Text("Small (${base.width}×${base.height})") }
                            )
                        }
                    }
                    base != null -> {
                        TileGridOverlayPreview(
                            bitmap = base,
                            gridPlan = null,
                            currentTileIndex = -1,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MossSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.GridView,
                                    contentDescription = null,
                                    tint = MossPrimary,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "Two-Stage MOSS-Image Canvas",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = "Generate a fast small draft first, then seamlessly upsize it tile-by-tile on your phone.",
                                    fontSize = 12.sp,
                                    color = MossTextMuted
                                )
                                OutlinedButton(
                                    onClick = {
                                        pickPhotoLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                ) {
                                    Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Import Photo to Tile Upscale")
                                }
                            }
                        }
                    }
                }

                // Live Second-by-Second Progress & Telemetry Section
                if (state.isRunning) {
                    var showFullLog by remember { mutableStateOf(false) }
                    val activePulse = (state.elapsedSeconds % 2L) == 0L
                    val heartbeatColor = if (state.computeOpsPerSec > 0L) MossPrimary else MossAmber

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MossSurfaceElevated)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.statusText.ifBlank { "Working..." },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MossPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${(state.progressFraction * 100f).roundToInt()}%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MossAmber
                            )
                        }

                        LinearProgressIndicator(
                            progress = { state.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MossPrimary,
                            trackColor = MossSurface
                        )

                        // Second-by-second heartbeat row: elapsed clock + compute ops/s + ETA
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(heartbeatColor.copy(alpha = if (activePulse) 1f else 0.45f))
                                )
                                val heartbeatText = when {
                                    state.computeOpsPerSec > 0L -> "Active · ${state.computeOpsPerSec} ops/s"
                                    state.totalComputeOps > 0L -> "Computing (${state.totalComputeOps} ops)"
                                    else -> "Loading / preparing..."
                                }
                                Text(
                                    text = heartbeatText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = heartbeatColor
                                )
                            }

                            val rightStats = buildString {
                                append(StudioViewModel.formatDuration(state.elapsedSeconds))
                                if (state.stepSeconds > 0f) {
                                    append(String.format(" · %.1fs/step", state.stepSeconds))
                                }
                                if (state.etaSeconds > 0L) {
                                    append(" · ~${StudioViewModel.formatDuration(state.etaSeconds)} left")
                                }
                            }
                            Text(
                                text = rightStats,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MossTextMuted
                            )
                        }

                        if (state.appRssMb > 0L || state.phoneFreeRamMb > 0L) {
                            val ramLine = buildString {
                                if (state.appRssMb > 0L) {
                                    append(String.format("App RAM: %.2f GB", state.appRssMb / 1024.0))
                                }
                                if (state.phoneFreeRamMb > 0L) {
                                    if (isNotEmpty()) append(" · ")
                                    append(String.format("Phone Free: %.2f GB", state.phoneFreeRamMb / 1024.0))
                                }
                                append(if (state.lowRamMode) " · Low-RAM Disk Mode" else " · Full RAM Mode")
                            }
                            Text(
                                text = ramLine,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (state.phoneFreeRamMb in 1L..700L) MossError else MossTextMuted
                            )
                        }

                        // Live engine log line + tap to expand last 8 lines
                        if (state.engineLogs.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .clickable { showFullLog = !showFullLog }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "LIVE ENGINE LOG",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MossTextMuted
                                    )
                                    Text(
                                        text = if (showFullLog) "Hide" else "Show (${state.engineLogs.size})",
                                        fontSize = 9.sp,
                                        color = MossPrimary
                                    )
                                }
                                val linesToShow = if (showFullLog) state.engineLogs.takeLast(8) else state.engineLogs.takeLast(2)
                                linesToShow.forEach { line ->
                                    Text(
                                        text = line,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFFCDE5D8),
                                        maxLines = if (showFullLog) 2 else 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Action Row for Active Image
                if (state.baseBitmap != null && !state.isRunning) {
                    val plan = state.plannedTileGrid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { viewModel.upscaleCurrentBaseWithTiles() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = MossAmber, contentColor = Color(0xFF231602))
                        ) {
                            Icon(Icons.Default.GridView, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Upsize ${plan.targetWidth}×${plan.targetHeight} (${plan.tiles.size} tiles)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        IconButton(onClick = { viewModel.saveActiveToPhotos(preferUpscaled = true) }) {
                            Icon(Icons.Default.Download, contentDescription = "Save to Photos", tint = MossPrimary)
                        }
                        IconButton(
                            onClick = {
                                val target = state.upscaledBitmap ?: state.baseBitmap ?: return@IconButton
                                scope.launch {
                                    val uri = viewModel.prepareShareUri(target)
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Share MOSS Image"))
                                }
                            }
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = MossPrimary)
                        }
                    }
                }
            }
        }

        // Prompt Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MossSurface),
            border = BorderStroke(1.dp, MossBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Prompt", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    TextButton(
                        onClick = {
                            pickPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Default.Image, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import Base", fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = state.prompt,
                    onValueChange = viewModel::updatePrompt,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("Describe the image (MOSS-Image also renders crisp quoted text)") },
                    enabled = !state.isRunning
                )

                OutlinedTextField(
                    value = state.negativePrompt,
                    onValueChange = viewModel::updateNegativePrompt,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Negative prompt") },
                    enabled = !state.isRunning
                )
            }
        }

        // Stage 1: Small Base Image Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = MossSurface),
            border = BorderStroke(1.dp, MossBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Stage 1 · Small Base Draft",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = MossPrimary
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioViewModel.BASE_SIZE_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = state.baseWidth == preset.width && state.baseHeight == preset.height,
                            onClick = { viewModel.updateBaseSize(preset.width, preset.height) },
                            label = { Text(preset.label, fontSize = 12.sp) },
                            enabled = !state.isRunning
                        )
                    }
                }

                SettingSlider(
                    label = "Base Steps",
                    valueText = "${state.baseSteps}",
                    value = state.baseSteps.toFloat(),
                    valueRange = 4f..32f,
                    steps = 27,
                    enabled = !state.isRunning,
                    onValueChange = { viewModel.updateBaseSteps(it.roundToInt()) }
                )

                SettingSlider(
                    label = "CFG Guidance",
                    valueText = String.format("%.1f", state.cfgScale),
                    value = state.cfgScale,
                    valueRange = 1.0f..6.0f,
                    steps = 49,
                    enabled = !state.isRunning,
                    onValueChange = { viewModel.updateCfgScale((it * 10f).roundToInt() / 10f) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Shuffle, null, tint = MossTextMuted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Random Seed", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Last seed: ${state.seed}", fontSize = 11.sp, color = MossTextMuted)
                        }
                    }
                    Switch(
                        checked = state.randomizeSeed,
                        onCheckedChange = viewModel::updateRandomizeSeed,
                        enabled = !state.isRunning
                    )
                }
            }
        }

        // Stage 2: Tile Upscaling Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = MossSurface),
            border = BorderStroke(1.dp, MossBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            val plan = state.plannedTileGrid
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Stage 2 · Tiled Diffusion Upscale",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MossAmber
                        )
                        Text(
                            text = "Auto-run right after small draft completes",
                            fontSize = 11.sp,
                            color = MossTextMuted
                        )
                    }
                    Switch(
                        checked = state.autoTileUpscale,
                        onCheckedChange = viewModel::updateAutoTileUpscale,
                        enabled = !state.isRunning
                    )
                }

                // Live Tile Plan Summary
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MossSurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Output ${plan.targetWidth}×${plan.targetHeight} · ${plan.cols}×${plan.rows} grid (${plan.tiles.size} tiles of ${plan.tileSize}px, ${plan.overlapPx}px cosine feather)",
                        fontSize = 12.sp,
                        color = MossPrimary,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text("Upscale Factor", fontSize = 12.sp, color = MossTextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1.5f to "1.5×", 2.0f to "2×", 3.0f to "3×", 4.0f to "4×").forEach { (factor, label) ->
                        FilterChip(
                            selected = state.scaleFactor == factor,
                            onClick = { viewModel.updateScaleFactor(factor) },
                            label = { Text(label) },
                            enabled = !state.isRunning
                        )
                    }
                }

                Text("Tile Size (kept small to fit phone RAM)", fontSize = 12.sp, color = MossTextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(384, 512, 640).forEach { ts ->
                        FilterChip(
                            selected = state.tileSize == ts,
                            onClick = { viewModel.updateTileSize(ts) },
                            label = { Text("${ts}×${ts}") },
                            enabled = !state.isRunning
                        )
                    }
                }

                SettingSlider(
                    label = "Tile Overlap (Seam Feather)",
                    valueText = "${state.tileOverlap} px",
                    value = state.tileOverlap.toFloat(),
                    valueRange = 32f..128f,
                    steps = 5,
                    enabled = !state.isRunning,
                    onValueChange = {
                        val snapped = ((it / 16f).roundToInt() * 16).coerceIn(32, 128)
                        viewModel.updateTileOverlap(snapped)
                    }
                )

                SettingSlider(
                    label = "Tile Denoise Strength",
                    valueText = String.format("%.2f", state.denoiseStrength),
                    value = state.denoiseStrength,
                    valueRange = 0.15f..0.65f,
                    steps = 49,
                    enabled = !state.isRunning,
                    onValueChange = { viewModel.updateDenoiseStrength((it * 100f).roundToInt() / 100f) }
                )

                SettingSlider(
                    label = "Steps per Tile",
                    valueText = "${state.tileSteps}",
                    value = state.tileSteps.toFloat(),
                    valueRange = 6f..24f,
                    steps = 17,
                    enabled = !state.isRunning,
                    onValueChange = { viewModel.updateTileSteps(it.roundToInt()) }
                )
            }
        }

        // Primary CTA Button
        if (state.isRunning) {
            Button(
                onClick = { viewModel.cancelGeneration() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MossError)
            ) {
                Icon(Icons.Default.Close, null)
                Spacer(Modifier.width(8.dp))
                Text("Cancel Generation", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        } else {
            Button(
                onClick = { viewModel.startGeneration() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.AutoAwesome, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (state.autoTileUpscale) {
                        "Generate ${state.baseWidth}×${state.baseHeight} + Tile Upscale"
                    } else {
                        "Generate Small Draft (${state.baseWidth}×${state.baseHeight})"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 12.sp, color = MossTextMuted)
            Text(valueText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled
        )
    }
}
