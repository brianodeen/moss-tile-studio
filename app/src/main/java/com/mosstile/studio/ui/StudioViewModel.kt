package com.mosstile.studio.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mosstile.studio.data.DeviceDiagnostics
import com.mosstile.studio.data.DeviceInfo
import com.mosstile.studio.data.DownloadProgress
import com.mosstile.studio.data.GalleryRepository
import com.mosstile.studio.data.ModelArtifact
import com.mosstile.studio.data.ModelBundlePreset
import com.mosstile.studio.data.ModelRepository
import com.mosstile.studio.data.ModelSlot
import com.mosstile.studio.data.RunBreadcrumbStore
import com.mosstile.studio.data.SavedCreation
import com.mosstile.studio.engine.EngineConfig
import com.mosstile.studio.engine.GenerationRequest
import com.mosstile.studio.engine.ImageBuffer
import com.mosstile.studio.engine.MossModelPaths
import com.mosstile.studio.engine.MossNativeBridge
import com.mosstile.studio.engine.MossNativeEngine
import com.mosstile.studio.engine.TileUpscaleConfig
import com.mosstile.studio.service.GenerationForegroundService
import com.mosstile.studio.tiling.MossTilePipeline
import com.mosstile.studio.tiling.PipelinePhase
import com.mosstile.studio.tiling.TileGridPlan
import com.mosstile.studio.tiling.TileGridPlanner
import com.mosstile.studio.tiling.TileSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

data class SizePreset(val label: String, val width: Int, val height: Int)

enum class PreviewMode {
    SPLIT,
    UPSCALED,
    BASE
}

data class StudioUiState(
    // Prompt & Stage 1 (Small Base)
    val prompt: String = "A sunlit moss-covered stone cottage beside a misty forest creek, warm golden hour light, sharp cinematic photography, subtle wooden sign reading 'MOSS'",
    val negativePrompt: String = "blurry, low quality, distorted, watermark",
    val baseWidth: Int = 512,
    val baseHeight: Int = 512,
    val baseSteps: Int = 16,
    val cfgScale: Float = 3.0f,
    val flowShift: Float = 5.0f,
    val seed: Long = 42L,
    val randomizeSeed: Boolean = true,

    // Stage 2 (Tiled Upscaling)
    val autoTileUpscale: Boolean = false,
    val scaleFactor: Float = 2.0f,
    val tileSize: Int = 512,
    val tileOverlap: Int = 64,
    val denoiseStrength: Float = 0.35f,
    val tileSteps: Int = 12,
    val preserveSeedPerTile: Boolean = false,

    // Live Generation / Upscale Status
    val isRunning: Boolean = false,
    val phase: PipelinePhase = PipelinePhase.COMPLETED,
    val statusText: String = "",
    val progressFraction: Float = 0f,
    val currentTileIndex: Int = -1,
    val totalTiles: Int = 0,
    val activeTile: TileSpec? = null,
    val gridPlan: TileGridPlan? = null,
    val stepSeconds: Float = 0f,
    val currentStep: Int = 0,
    val totalSteps: Int = 0,
    val elapsedSeconds: Long = 0L,
    val computeOpsPerSec: Long = 0L,
    val totalComputeOps: Long = 0L,
    val etaSeconds: Long = -1L,
    val appRssMb: Long = -1L,
    val phoneFreeRamMb: Long = -1L,
    val engineLogs: List<String> = emptyList(),
    val previousCrashReport: String? = null,

    // Active Canvas Images
    val baseBitmap: Bitmap? = null,
    val upscaledBitmap: Bitmap? = null,
    val livePreviewBitmap: Bitmap? = null,
    val previewMode: PreviewMode = PreviewMode.SPLIT,
    val lastBaseElapsedMs: Long = 0L,
    val lastUpscaleElapsedMs: Long = 0L,

    // Models & Engine Settings
    val modelPaths: MossModelPaths = MossModelPaths("", "", "", ""),
    val threads: Int = 4,
    val maxRamGb: Int = 4,
    val lowRamMode: Boolean = true,
    val enableMmap: Boolean = true,
    val flashAttention: Boolean = true,
    val vaeTiling: Boolean = true,
    val deviceInfo: DeviceInfo? = null,
    val activeDownload: DownloadProgress? = null,

    // Gallery & Feedback
    val gallery: List<SavedCreation> = emptyList(),
    val snackbarMessage: String? = null
) {
    val plannedTileGrid: TileGridPlan
        get() {
            val srcW = baseBitmap?.width ?: baseWidth
            val srcH = baseBitmap?.height ?: baseHeight
            val (tw, th) = TileGridPlanner.computeTargetDimensions(srcW, srcH, scaleFactor)
            return TileGridPlanner.plan(tw, th, tileSize, tileOverlap)
        }
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    val modelRepository = ModelRepository(appContext)
    val galleryRepository = GalleryRepository(appContext)
    private val breadcrumbStore = RunBreadcrumbStore(appContext)
    private val engine = MossNativeEngine()
    private val pipeline = MossTilePipeline(engine)

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var heartbeatJob: Job? = null
    private var downloadJob: Job? = null

    init {
        val diag = DeviceDiagnostics.inspect(appContext)
        val interrupted = breadcrumbStore.readInterruptedReport()
        _uiState.update {
            it.copy(
                deviceInfo = diag,
                threads = diag.recommendedThreads,
                maxRamGb = diag.recommendedMaxRamGb,
                modelPaths = modelRepository.getModelPaths(),
                gallery = galleryRepository.listCreations(),
                previousCrashReport = interrupted
            )
        }
    }

    fun updatePrompt(value: String) = _uiState.update { it.copy(prompt = value) }
    fun updateNegativePrompt(value: String) = _uiState.update { it.copy(negativePrompt = value) }
    fun updateBaseSize(w: Int, h: Int) = _uiState.update { it.copy(baseWidth = w, baseHeight = h) }
    fun updateBaseSteps(steps: Int) = _uiState.update { it.copy(baseSteps = steps.coerceIn(4, 40)) }
    fun updateCfgScale(cfg: Float) = _uiState.update { it.copy(cfgScale = cfg.coerceIn(1.0f, 8.0f)) }
    fun updateSeed(seed: Long) = _uiState.update { it.copy(seed = seed) }
    fun updateRandomizeSeed(enabled: Boolean) = _uiState.update { it.copy(randomizeSeed = enabled) }

    fun updateAutoTileUpscale(enabled: Boolean) = _uiState.update { it.copy(autoTileUpscale = enabled) }
    fun updateScaleFactor(scale: Float) = _uiState.update { it.copy(scaleFactor = scale) }
    fun updateTileSize(size: Int) = _uiState.update { it.copy(tileSize = size) }
    fun updateTileOverlap(overlap: Int) = _uiState.update { it.copy(tileOverlap = overlap) }
    fun updateDenoiseStrength(strength: Float) = _uiState.update { it.copy(denoiseStrength = strength.coerceIn(0.10f, 0.80f)) }
    fun updateTileSteps(steps: Int) = _uiState.update { it.copy(tileSteps = steps.coerceIn(4, 30)) }
    fun updatePreviewMode(mode: PreviewMode) = _uiState.update { it.copy(previewMode = mode) }

    fun updateThreads(t: Int) = _uiState.update { it.copy(threads = t.coerceIn(1, 16)) }
    fun updateMaxRamGb(gb: Int) = _uiState.update { it.copy(maxRamGb = gb.coerceIn(2, 16)) }
    fun updateLowRamMode(v: Boolean) = _uiState.update { it.copy(lowRamMode = v) }
    fun updateEnableMmap(v: Boolean) = _uiState.update { it.copy(enableMmap = v) }
    fun updateFlashAttention(v: Boolean) = _uiState.update { it.copy(flashAttention = v) }
    fun updateVaeTiling(v: Boolean) = _uiState.update { it.copy(vaeTiling = v) }
    fun dismissCrashReport() {
        breadcrumbStore.clear()
        _uiState.update { it.copy(previousCrashReport = null) }
    }
    fun updateLoraMultiplier(mult: Float) {
        modelRepository.setLoraMultiplier(mult)
        refreshModels()
    }

    fun clearSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }

    fun refreshDiagnosticsAndGallery() {
        val diag = DeviceDiagnostics.inspect(appContext)
        _uiState.update {
            it.copy(
                deviceInfo = diag,
                modelPaths = modelRepository.getModelPaths(),
                gallery = galleryRepository.listCreations()
            )
        }
    }

    private fun refreshModels() {
        _uiState.update { it.copy(modelPaths = modelRepository.getModelPaths()) }
    }

    private fun buildEngineConfig(state: StudioUiState): EngineConfig = EngineConfig(
        modelPaths = state.modelPaths,
        threads = state.threads,
        maxRamGb = state.maxRamGb,
        backend = "auto",
        enableMmap = state.enableMmap,
        flashAttention = state.flashAttention,
        lowRamMode = state.lowRamMode,
        vaeTiling = state.vaeTiling,
        conditioningCacheSize = 4
    )

    private fun buildTileConfig(state: StudioUiState): TileUpscaleConfig = TileUpscaleConfig(
        scaleFactor = state.scaleFactor,
        tileSize = state.tileSize,
        tileOverlap = state.tileOverlap,
        denoiseStrength = state.denoiseStrength,
        tileSteps = state.tileSteps,
        cfgScale = state.cfgScale,
        flowShift = state.flowShift,
        preserveSeedPerTile = state.preserveSeedPerTile
    )

    private fun startHeartbeat(notificationTitle: String) {
        stopHeartbeat(markClean = false)
        if (MossNativeBridge.isLibraryLoaded) {
            runCatching { MossNativeBridge.nativeClearLogs() }
        }
        val startedMs = System.currentTimeMillis()
        var lastOps = if (MossNativeBridge.isLibraryLoaded) {
            runCatching { MossNativeBridge.nativeGetComputeOpCount() }.getOrDefault(0L)
        } else 0L
        var peakRssMb = 0L

        breadcrumbStore.writeRunningSnapshot(
            stage = "Starting MOSS-Image...",
            elapsedSec = 0L,
            appRssMb = if (MossNativeBridge.isLibraryLoaded) runCatching { MossNativeBridge.nativeGetProcessRssMb() }.getOrDefault(-1L) else -1L,
            peakRssMb = 0L,
            freeRamMb = DeviceDiagnostics.getAvailableRamMb(appContext),
            opsPerSec = 0L,
            recentLogs = emptyList()
        )

        heartbeatJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(1000L)
                val elapsed = (System.currentTimeMillis() - startedMs) / 1000L
                val opsNow = if (MossNativeBridge.isLibraryLoaded) {
                    runCatching { MossNativeBridge.nativeGetComputeOpCount() }.getOrDefault(lastOps)
                } else 0L
                val deltaOps = (opsNow - lastOps).coerceAtLeast(0L)
                lastOps = opsNow

                val rssMb = if (MossNativeBridge.isLibraryLoaded) {
                    runCatching { MossNativeBridge.nativeGetProcessRssMb() }.getOrDefault(-1L)
                } else -1L
                if (rssMb > peakRssMb) peakRssMb = rssMb
                val freeMb = DeviceDiagnostics.getAvailableRamMb(appContext)

                val logs = if (MossNativeBridge.isLibraryLoaded) {
                    runCatching { MossNativeBridge.nativeGetRecentLogs().toList() }.getOrDefault(emptyList())
                } else emptyList()

                var notifText = ""
                var notifPct = 0
                var stageSnap = ""
                _uiState.update { cur ->
                    val eta = if (cur.stepSeconds > 0f && cur.totalSteps > 0 && cur.currentStep in 1 until cur.totalSteps) {
                        val remSteps = cur.totalSteps - cur.currentStep
                        val remTiles = if (cur.totalTiles > 1 && cur.currentTileIndex >= 0) {
                            (cur.totalTiles - 1 - cur.currentTileIndex).coerceAtLeast(0)
                        } else 0
                        ((remSteps + remTiles * cur.totalSteps) * cur.stepSeconds).toLong()
                    } else -1L

                    val activitySuffix = if (deltaOps > 0L) " · $deltaOps ops/s" else ""
                    val ramSuffix = if (rssMb > 0L) String.format(" · %.1fGB RAM", rssMb / 1024.0) else ""
                    notifText = "${formatDuration(elapsed)} · ${cur.statusText}$activitySuffix$ramSuffix"
                    notifPct = (cur.progressFraction * 100f).toInt().coerceIn(0, 100)
                    stageSnap = cur.statusText

                    cur.copy(
                        elapsedSeconds = elapsed,
                        computeOpsPerSec = deltaOps,
                        totalComputeOps = opsNow,
                        etaSeconds = eta,
                        appRssMb = rssMb,
                        phoneFreeRamMb = freeMb,
                        engineLogs = logs
                    )
                }
                breadcrumbStore.writeRunningSnapshot(
                    stage = stageSnap.ifBlank { "Working..." },
                    elapsedSec = elapsed,
                    appRssMb = rssMb,
                    peakRssMb = peakRssMb,
                    freeRamMb = freeMb,
                    opsPerSec = deltaOps,
                    recentLogs = logs
                )
                if (notifText.isNotBlank()) {
                    GenerationForegroundService.updateProgress(appContext, notificationTitle, notifText, notifPct)
                }
            }
        }
    }

    private fun stopHeartbeat(markClean: Boolean = true) {
        heartbeatJob?.cancel()
        heartbeatJob = null
        if (markClean) {
            breadcrumbStore.markCleanExit()
        }
    }

    fun startGeneration() {
        val snapshot = _uiState.value
        if (snapshot.isRunning) return
        if (snapshot.prompt.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Enter a prompt first.") }
            return
        }
        if (!snapshot.modelPaths.isComplete()) {
            _uiState.update {
                it.copy(snackbarMessage = "Download or import MOSS-Image models in the Models tab first.")
            }
            return
        }

        val usedSeed = if (snapshot.randomizeSeed) Random.nextLong(1L, Int.MAX_VALUE.toLong()) else snapshot.seed
        _uiState.update {
            it.copy(
                seed = usedSeed,
                isRunning = true,
                phase = PipelinePhase.LOADING_MODELS,
                statusText = "Starting MOSS-Image...",
                progressFraction = 0.01f,
                currentStep = 0,
                totalSteps = snapshot.baseSteps,
                stepSeconds = 0f,
                elapsedSeconds = 0L,
                computeOpsPerSec = 0L,
                totalComputeOps = 0L,
                etaSeconds = -1L,
                engineLogs = emptyList(),
                upscaledBitmap = null,
                livePreviewBitmap = null,
                gridPlan = null,
                activeTile = null
            )
        }

        val engineConfig = buildEngineConfig(snapshot)
        val baseReq = GenerationRequest(
            prompt = snapshot.prompt.trim(),
            negativePrompt = snapshot.negativePrompt.trim(),
            width = snapshot.baseWidth,
            height = snapshot.baseHeight,
            steps = snapshot.baseSteps,
            cfgScale = snapshot.cfgScale,
            flowShift = snapshot.flowShift,
            seed = usedSeed,
            loraPath = snapshot.modelPaths.loraPath,
            loraMultiplier = snapshot.modelPaths.loraMultiplier
        )
        val tileCfg = if (snapshot.autoTileUpscale) buildTileConfig(snapshot) else null

        startHeartbeat("MOSS-Image Studio")
        activeJob = viewModelScope.launch(Dispatchers.Default) {
            GenerationForegroundService.updateProgress(
                appContext, "MOSS-Image Studio", "Generating small base image...", 1
            )
            try {
                val result = pipeline.generateAndTileUpscale(
                    engineConfig = engineConfig,
                    baseRequest = baseReq,
                    tileConfig = tileCfg,
                    onBaseReady = { baseBuf, baseMs ->
                        val bmp = baseBuf.toBitmap()
                        _uiState.update {
                            it.copy(
                                baseBitmap = bmp,
                                livePreviewBitmap = bmp,
                                lastBaseElapsedMs = baseMs
                            )
                        }
                    },
                    onProgress = { p ->
                        val previewBmp = p.previewImage?.toBitmap()
                        _uiState.update { cur ->
                            cur.copy(
                                phase = p.phase,
                                statusText = p.statusText,
                                progressFraction = p.fraction,
                                currentTileIndex = p.currentTileIndex,
                                totalTiles = p.totalTiles,
                                activeTile = p.activeTile,
                                gridPlan = p.gridPlan,
                                stepSeconds = if (p.stepSeconds > 0f) p.stepSeconds else cur.stepSeconds,
                                currentStep = if (p.totalSteps > 0) p.currentStep else cur.currentStep,
                                totalSteps = if (p.totalSteps > 0) p.totalSteps else cur.totalSteps,
                                livePreviewBitmap = previewBmp ?: cur.livePreviewBitmap
                            )
                        }
                    }
                )

                val finalBase = result.baseImage.toBitmap()
                val finalUpscaled = result.upscaledImage?.toBitmap()

                galleryRepository.saveCreation(
                    prompt = baseReq.prompt,
                    negativePrompt = baseReq.negativePrompt,
                    seed = usedSeed,
                    baseBitmap = finalBase,
                    upscaledBitmap = finalUpscaled,
                    tileCount = result.gridPlan?.tiles?.size ?: 0
                )

                _uiState.update {
                    it.copy(
                        isRunning = false,
                        phase = PipelinePhase.COMPLETED,
                        baseBitmap = finalBase,
                        upscaledBitmap = finalUpscaled,
                        livePreviewBitmap = finalUpscaled ?: finalBase,
                        previewMode = if (finalUpscaled != null) PreviewMode.SPLIT else PreviewMode.BASE,
                        lastBaseElapsedMs = result.baseElapsedMs,
                        lastUpscaleElapsedMs = result.upscaleElapsedMs,
                        gridPlan = result.gridPlan,
                        activeTile = null,
                        computeOpsPerSec = 0L,
                        etaSeconds = -1L,
                        gallery = galleryRepository.listCreations(),
                        snackbarMessage = if (finalUpscaled != null) {
                            "Generated ${finalBase.width}×${finalBase.height} → tiled upscale ${finalUpscaled.width}×${finalUpscaled.height}"
                        } else {
                            "Small base ready (${finalBase.width}×${finalBase.height}). Tap 'Upsize' when ready!"
                        }
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        statusText = "Cancelled",
                        activeTile = null,
                        computeOpsPerSec = 0L,
                        etaSeconds = -1L,
                        snackbarMessage = "Generation cancelled"
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        statusText = "Error: ${e.message}",
                        activeTile = null,
                        computeOpsPerSec = 0L,
                        etaSeconds = -1L,
                        snackbarMessage = e.message ?: "Generation failed"
                    )
                }
            } finally {
                stopHeartbeat()
                GenerationForegroundService.stop(appContext)
            }
        }
    }

    /**
     * Stage 2 on demand: takes the current small base image (generated or imported)
     * and upsizes it using MOSS-Image overlapping tiled img2img + raised-cosine feathering.
     */
    fun upscaleCurrentBaseWithTiles() {
        val snapshot = _uiState.value
        if (snapshot.isRunning) return
        val baseBmp = snapshot.baseBitmap ?: run {
            _uiState.update { it.copy(snackbarMessage = "Generate a small image or import a photo first.") }
            return
        }
        if (!snapshot.modelPaths.isComplete()) {
            _uiState.update { it.copy(snackbarMessage = "Download or import MOSS-Image models first.") }
            return
        }

        val engineConfig = buildEngineConfig(snapshot)
        val tileCfg = buildTileConfig(snapshot)
        val sourceBuffer = ImageBuffer.fromBitmap(baseBmp)

        _uiState.update {
            it.copy(
                isRunning = true,
                phase = PipelinePhase.PREPARING_TILES,
                statusText = "Preparing tile grid...",
                progressFraction = 0.02f,
                currentStep = 0,
                totalSteps = tileCfg.tileSteps,
                stepSeconds = 0f,
                elapsedSeconds = 0L,
                computeOpsPerSec = 0L,
                totalComputeOps = 0L,
                etaSeconds = -1L,
                engineLogs = emptyList(),
                upscaledBitmap = null,
                livePreviewBitmap = baseBmp,
                activeTile = null
            )
        }

        startHeartbeat("MOSS Tile Upscale")
        activeJob = viewModelScope.launch(Dispatchers.Default) {
            GenerationForegroundService.updateProgress(
                appContext, "MOSS Tile Upscale", "Starting tiled upscaling...", 2
            )
            try {
                val (upscaledBuf, plan, elapsedMs) = pipeline.upscaleWithTiles(
                    engineConfig = engineConfig,
                    sourceImage = sourceBuffer,
                    prompt = snapshot.prompt.ifBlank { "high resolution detailed photograph, crisp textures" },
                    negativePrompt = snapshot.negativePrompt,
                    baseSeed = snapshot.seed,
                    tileConfig = tileCfg
                ) { p ->
                    val previewBmp = p.previewImage?.toBitmap()
                    _uiState.update { cur ->
                        cur.copy(
                            phase = p.phase,
                            statusText = p.statusText,
                            progressFraction = p.fraction,
                            currentTileIndex = p.currentTileIndex,
                            totalTiles = p.totalTiles,
                            activeTile = p.activeTile,
                            gridPlan = p.gridPlan,
                            stepSeconds = if (p.stepSeconds > 0f) p.stepSeconds else cur.stepSeconds,
                            currentStep = if (p.totalSteps > 0) p.currentStep else cur.currentStep,
                            totalSteps = if (p.totalSteps > 0) p.totalSteps else cur.totalSteps,
                            livePreviewBitmap = previewBmp ?: cur.livePreviewBitmap
                        )
                    }
                }

                val upscaledBmp = upscaledBuf.toBitmap()
                galleryRepository.saveCreation(
                    prompt = snapshot.prompt,
                    negativePrompt = snapshot.negativePrompt,
                    seed = snapshot.seed,
                    baseBitmap = baseBmp,
                    upscaledBitmap = upscaledBmp,
                    tileCount = plan.tiles.size
                )

                _uiState.update {
                    it.copy(
                        isRunning = false,
                        phase = PipelinePhase.COMPLETED,
                        upscaledBitmap = upscaledBmp,
                        livePreviewBitmap = upscaledBmp,
                        previewMode = PreviewMode.SPLIT,
                        lastUpscaleElapsedMs = elapsedMs,
                        gridPlan = plan,
                        activeTile = null,
                        computeOpsPerSec = 0L,
                        etaSeconds = -1L,
                        gallery = galleryRepository.listCreations(),
                        snackbarMessage = "Tiled upscale complete: ${upscaledBmp.width}×${upscaledBmp.height} (${plan.tiles.size} tiles)"
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        statusText = "Tile upscale cancelled",
                        activeTile = null,
                        computeOpsPerSec = 0L,
                        etaSeconds = -1L,
                        snackbarMessage = "Tile upscale cancelled"
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        statusText = "Error: ${e.message}",
                        activeTile = null,
                        computeOpsPerSec = 0L,
                        etaSeconds = -1L,
                        snackbarMessage = e.message ?: "Tile upscale failed"
                    )
                }
            } finally {
                stopHeartbeat()
                GenerationForegroundService.stop(appContext)
            }
        }
    }

    fun cancelGeneration() {
        engine.cancel()
        activeJob?.cancel()
    }

    fun unloadModelsFromRam() {
        if (_uiState.value.isRunning) {
            _uiState.update { it.copy(snackbarMessage = "Cancel active generation before unloading models.") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            engine.unloadModels()
            refreshDiagnosticsAndGallery()
            _uiState.update { it.copy(snackbarMessage = "Models unloaded from RAM.") }
        }
    }

    fun importImageForUpscaling(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                } ?: error("Could not decode image")
            }.onSuccess { bmp ->
                _uiState.update {
                    it.copy(
                        baseBitmap = bmp,
                        upscaledBitmap = null,
                        livePreviewBitmap = bmp,
                        previewMode = PreviewMode.BASE,
                        snackbarMessage = "Loaded ${bmp.width}×${bmp.height} image. Adjust tile settings & tap 'Upscale with Tiles'."
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Import failed: ${err.message}") }
            }
        }
    }

    fun loadCreationIntoWorkspace(creation: SavedCreation) {
        viewModelScope.launch(Dispatchers.IO) {
            val base = galleryRepository.loadBitmap(creation.baseFilePath)
            val up = creation.upscaledFilePath?.let { galleryRepository.loadBitmap(it) }
            if (base != null) {
                _uiState.update {
                    it.copy(
                        prompt = creation.prompt,
                        negativePrompt = creation.negativePrompt,
                        seed = creation.seed,
                        baseBitmap = base,
                        upscaledBitmap = up,
                        livePreviewBitmap = up ?: base,
                        previewMode = if (up != null) PreviewMode.SPLIT else PreviewMode.BASE
                    )
                }
            }
        }
    }

    fun deleteCreation(item: SavedCreation) {
        viewModelScope.launch(Dispatchers.IO) {
            galleryRepository.deleteCreation(item)
            _uiState.update { it.copy(gallery = galleryRepository.listCreations()) }
        }
    }

    fun saveActiveToPhotos(preferUpscaled: Boolean = true) {
        val state = _uiState.value
        val target = if (preferUpscaled) (state.upscaledBitmap ?: state.baseBitmap) else state.baseBitmap
        if (target == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val uri = galleryRepository.exportToPhotos(
                bitmap = target,
                suffix = if (target === state.upscaledBitmap) "tiled" else "base"
            )
            _uiState.update {
                it.copy(
                    snackbarMessage = if (uri != null) {
                        "Saved ${target.width}×${target.height} PNG to Pictures/MossTileStudio"
                    } else {
                        "Failed saving to Photos"
                    }
                )
            }
        }
    }

    suspend fun prepareShareUri(bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        galleryRepository.createShareUri(bitmap)
    }

    fun downloadBundle(bundle: ModelBundlePreset) {
        if (downloadJob?.isActive == true) {
            _uiState.update { it.copy(snackbarMessage = "A download is already in progress.") }
            return
        }
        downloadJob = viewModelScope.launch {
            try {
                for (artifact in bundle.artifacts) {
                    modelRepository.downloadArtifact(artifact) { progress ->
                        _uiState.update { it.copy(activeDownload = progress) }
                    }
                    refreshModels()
                }
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "${bundle.title} bundle ready for offline MOSS generation!"
                    )
                }
                refreshDiagnosticsAndGallery()
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(activeDownload = null, snackbarMessage = "Download paused (resumable)")
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "Download failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun downloadSingleArtifact(artifact: ModelArtifact) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            try {
                modelRepository.downloadArtifact(artifact) { p ->
                    _uiState.update { it.copy(activeDownload = p) }
                }
                refreshModels()
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "Downloaded ${artifact.displayName}"
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(activeDownload = null, snackbarMessage = "Download paused") }
            } catch (e: Throwable) {
                _uiState.update { it.copy(activeDownload = null, snackbarMessage = "Error: ${e.message}") }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun importLocalModel(slot: ModelSlot, uri: Uri) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            try {
                modelRepository.importFromUri(slot, uri) { p ->
                    _uiState.update { it.copy(activeDownload = p) }
                }
                refreshModels()
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "Imported ${slot.label}"
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "Import failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun clearModelSlot(slot: ModelSlot) {
        modelRepository.clearSlot(slot)
        refreshModels()
    }

    override fun onCleared() {
        engine.release()
        super.onCleared()
    }

    companion object {
        val BASE_SIZE_PRESETS = listOf(
            SizePreset("384² Fast", 384, 384),
            SizePreset("512² Square", 512, 512),
            SizePreset("512×768 Portrait", 512, 768),
            SizePreset("768×512 Landscape", 768, 512),
            SizePreset("640² Detailed", 640, 640)
        )

        fun formatDuration(totalSeconds: Long): String {
            val s = totalSeconds.coerceAtLeast(0L)
            val mins = s / 60L
            val secs = s % 60L
            return if (mins > 0L) String.format("%d:%02d", mins, secs) else String.format("0:%02d", secs)
        }
    }
}
