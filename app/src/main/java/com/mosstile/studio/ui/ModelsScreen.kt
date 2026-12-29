package com.mosstile.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosstile.studio.data.ModelCatalog
import com.mosstile.studio.data.ModelSlot
import com.mosstile.studio.ui.theme.MossAmber
import com.mosstile.studio.ui.theme.MossBorder
import com.mosstile.studio.ui.theme.MossError
import com.mosstile.studio.ui.theme.MossPrimary
import com.mosstile.studio.ui.theme.MossSurface
import com.mosstile.studio.ui.theme.MossSurfaceElevated
import com.mosstile.studio.ui.theme.MossTextMuted
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ModelsScreen(
    state: StudioUiState,
    viewModel: StudioViewModel
) {
    var pendingImportSlot by remember { mutableStateOf<ModelSlot?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val slot = pendingImportSlot
        pendingImportSlot = null
        if (uri != null && slot != null) {
            viewModel.importLocalModel(slot, uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Device Diagnostics Card
        state.deviceInfo?.let { info ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MossSurface),
                border = BorderStroke(1.dp, MossBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Memory, null, tint = MossPrimary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(info.deviceName, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Text(
                        text = String.format(
                            "RAM: %.1f GB free / %.1f GB total · Storage: %.1f GB free · %d CPU cores",
                            info.availableRamGb,
                            info.totalRamGb,
                            info.freeStorageGb,
                            info.cpuCores
                        ),
                        fontSize = 12.sp,
                        color = MossTextMuted
                    )
                    Text(
                        text = "Engine: ${if (info.nativeLoaded) "stable-diffusion.cpp ARM64 ready" else info.nativeBackends}",
                        fontSize = 12.sp,
                        color = if (info.nativeLoaded) MossPrimary else MossError
                    )
                }
            }
        }

        // Active Download Progress Card
        state.activeDownload?.let { dl ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MossSurfaceElevated),
                border = BorderStroke(1.dp, MossPrimary),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(dl.label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.cancelDownload() }) {
                            Icon(Icons.Default.Close, null, tint = MossError, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause", color = MossError)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { dl.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MossPrimary
                    )
                    val speedText = if (dl.bytesPerSec > 0L) " · ${ModelCatalog.formatBytes(dl.bytesPerSec)}/s" else ""
                    Text(
                        text = "${ModelCatalog.formatBytes(dl.downloadedBytes)} / ${ModelCatalog.formatBytes(dl.totalBytes)}$speedText",
                        fontSize = 11.sp,
                        color = MossTextMuted
                    )
                }
            }
        }

        // One-Tap Mobile Bundles
        Text(
            text = "Recommended MOSS-Image Mobile Bundles",
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            color = MossPrimary
        )

        ModelCatalog.bundles.forEach { bundle ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MossSurface),
                border = BorderStroke(1.dp, if (bundle.recommended) MossPrimary else MossBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(bundle.title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                if (bundle.recommended) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "RECOMMENDED",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MossPrimary)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(bundle.subtitle, fontSize = 12.sp, color = MossTextMuted)
                        }
                    }

                    bundle.artifacts.forEach { art ->
                        val downloaded = viewModel.modelRepository.isArtifactDownloaded(art)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (downloaded) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (downloaded) MossPrimary else MossTextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${art.displayName} (${ModelCatalog.formatBytes(art.approxSizeBytes)})",
                                fontSize = 12.sp,
                                color = if (downloaded) Color.White else MossTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = { viewModel.downloadBundle(bundle) },
                        enabled = state.activeDownload == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Download & Select (${ModelCatalog.formatBytes(bundle.totalBytes)})")
                    }
                }
            }
        }

        // Individual Slots / Local File Import
        Text(
            text = "Active Model Slots (or Import Local Files)",
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            color = MossAmber
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = MossSurface),
            border = BorderStroke(1.dp, MossBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModelSlot.entries.forEach { slot ->
                    val currentPath = when (slot) {
                        ModelSlot.DIFFUSION -> state.modelPaths.diffusionModelPath
                        ModelSlot.TEXT_ENCODER -> state.modelPaths.textEncoderPath
                        ModelSlot.VAE -> state.modelPaths.vaePath
                        ModelSlot.TOKENIZER -> state.modelPaths.tokenizerPath
                        ModelSlot.LORA -> state.modelPaths.loraPath
                    }
                    val fileExists = currentPath.isNotBlank() && File(currentPath).exists()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (fileExists) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (fileExists) MossPrimary else MossTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = slot.label + if (!slot.required) " (Optional)" else "",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = if (fileExists) File(currentPath).name else slot.description,
                                fontSize = 11.sp,
                                color = if (fileExists) MossPrimary else MossTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (fileExists && !slot.required) {
                            TextButton(onClick = { viewModel.clearModelSlot(slot) }) {
                                Text("Clear", color = MossError, fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                pendingImportSlot = slot
                                filePicker.launch(arrayOf("*/*"))
                            },
                            enabled = state.activeDownload == null
                        ) {
                            Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Engine & Memory Tuning Card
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
                Text("On-Device Memory & Engine Tuning", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("CPU Threads", fontSize = 12.sp, color = MossTextMuted)
                    Text("${state.threads}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = state.threads.toFloat(),
                    onValueChange = { viewModel.updateThreads(it.roundToInt()) },
                    valueRange = 1f..12f,
                    steps = 10
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("RAM Budget (auto_fit)", fontSize = 12.sp, color = MossTextMuted)
                    Text("${state.maxRamGb} GB", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = state.maxRamGb.toFloat(),
                    onValueChange = { viewModel.updateMaxRamGb(it.roundToInt()) },
                    valueRange = 2f..14f,
                    steps = 11
                )

                ToggleRow(
                    title = "Low-RAM Sequential Mode (Recommended)",
                    subtitle = "Releases Qwen3.5-9B right after prompt encoding & unbatches CFG (prevents Android OOM kills)",
                    checked = state.lowRamMode,
                    onCheckedChange = viewModel::updateLowRamMode
                )
                ToggleRow(
                    title = "Memory-Mapped Weights (mmap)",
                    subtitle = "Keeps weights in reclaimable OS file cache instead of private heap",
                    checked = state.enableMmap,
                    onCheckedChange = viewModel::updateEnableMmap
                )
                ToggleRow(
                    title = "Flash Attention",
                    subtitle = "Lower peak RAM during 512–640px tile attention",
                    checked = state.flashAttention,
                    onCheckedChange = viewModel::updateFlashAttention
                )
                ToggleRow(
                    title = "Tiled VAE Encode / Decode",
                    subtitle = "Prevents VAE out-of-memory on mobile GPUs/CPUs",
                    checked = state.vaeTiling,
                    onCheckedChange = viewModel::updateVaeTiling
                )

                OutlinedButton(
                    onClick = { viewModel.unloadModelsFromRam() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isRunning
                ) {
                    Text("Unload Cached Models from RAM")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, fontSize = 11.sp, color = MossTextMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
