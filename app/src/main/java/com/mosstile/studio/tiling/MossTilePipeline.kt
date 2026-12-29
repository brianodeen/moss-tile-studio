package com.mosstile.studio.tiling

import com.mosstile.studio.engine.EngineConfig
import com.mosstile.studio.engine.GenerationRequest
import com.mosstile.studio.engine.ImageBuffer
import com.mosstile.studio.engine.MossInferenceEngine
import com.mosstile.studio.engine.TileUpscaleConfig

enum class PipelinePhase {
    LOADING_MODELS,
    GENERATING_BASE,
    PREPARING_TILES,
    UPSCALING_TILES,
    COMPLETED
}

data class PipelineProgress(
    val phase: PipelinePhase,
    val statusText: String,
    val fraction: Float,
    val currentTileIndex: Int = -1,
    val totalTiles: Int = 0,
    val activeTile: TileSpec? = null,
    val gridPlan: TileGridPlan? = null,
    val previewImage: ImageBuffer? = null,
    val stepSeconds: Float = 0f,
    val currentStep: Int = 0,
    val totalSteps: Int = 0
)

data class TwoStageResult(
    val baseImage: ImageBuffer,
    val upscaledImage: ImageBuffer?,
    val gridPlan: TileGridPlan?,
    val baseElapsedMs: Long,
    val upscaleElapsedMs: Long
)

/**
 * Coordinates MOSS-Image two-stage generation:
 * 1) Fast small base image generation (txt2img)
 * 2) Seamless tiled diffusion upscaling (Lanczos pre-upscale -> overlapping MOSS img2img tiles -> raised-cosine feather blend)
 */
class MossTilePipeline(
    private val engine: MossInferenceEngine
) {

    fun generateSmallBase(
        engineConfig: EngineConfig,
        request: GenerationRequest,
        onProgress: (PipelineProgress) -> Unit
    ): Pair<ImageBuffer, Long> {
        val startMs = System.currentTimeMillis()
        onProgress(
            PipelineProgress(
                phase = PipelinePhase.LOADING_MODELS,
                statusText = "Initializing MOSS-Image engine...",
                fraction = 0.02f
            )
        )
        engine.ensureLoaded(engineConfig)

        val alignedW = TileGridPlanner.alignTo16(request.width)
        val alignedH = TileGridPlanner.alignTo16(request.height)

        var lastFraction = 0.02f
        val baseImage = engine.generate(
            request = request.copy(
                width = alignedW,
                height = alignedH,
                initImage = null
            )
        ) { nativeEvt ->
            val subFrac = if (nativeEvt.total > 0) {
                (nativeEvt.completed.toFloat() / nativeEvt.total.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val stageLower = nativeEvt.stage.lowercase()
            val mappedFrac: Float
            val label: String
            var curStep = 0
            var totSteps = 0
            var stepSec = 0f

            when (stageLower) {
                "loading" -> {
                    mappedFrac = maxOf(lastFraction, 0.02f + 0.20f * subFrac)
                    val detailPart = nativeEvt.detail.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                    label = if (nativeEvt.total > 0) {
                        "Loading MOSS weights · ${nativeEvt.completed}/${nativeEvt.total} tensors$detailPart"
                    } else {
                        "Loading MOSS weights$detailPart..."
                    }
                }
                "preparing" -> {
                    mappedFrac = maxOf(lastFraction, 0.24f)
                    label = "Preparing graphs & encoding prompt with Qwen3.5..."
                }
                "conditioning" -> {
                    mappedFrac = maxOf(lastFraction, 0.26f)
                    label = "Encoding prompt with Qwen3.5..."
                }
                "sampling" -> {
                    mappedFrac = 0.28f + 0.64f * subFrac
                    curStep = nativeEvt.completed.toInt()
                    totSteps = nativeEvt.total.toInt()
                    stepSec = nativeEvt.stepSeconds
                    label = if (nativeEvt.total > 0) {
                        "Denoising ${alignedW}×${alignedH} · Step ${nativeEvt.completed}/${nativeEvt.total}"
                    } else {
                        "Denoising ${alignedW}×${alignedH}..."
                    }
                }
                "vae_encode" -> {
                    mappedFrac = maxOf(lastFraction, 0.26f)
                    label = "Encoding latents with FLUX.2 VAE..."
                }
                "vae_decode", "vae_decoding", "decoding" -> {
                    mappedFrac = 0.94f
                    label = "Decoding final image with FLUX.2 VAE..."
                }
                else -> {
                    mappedFrac = maxOf(lastFraction, 0.25f)
                    label = "Running MOSS (${nativeEvt.stage.ifBlank { "working" }})..."
                }
            }
            lastFraction = mappedFrac.coerceIn(0.02f, 0.98f)

            onProgress(
                PipelineProgress(
                    phase = if (stageLower == "loading") PipelinePhase.LOADING_MODELS else PipelinePhase.GENERATING_BASE,
                    statusText = label,
                    fraction = lastFraction,
                    stepSeconds = stepSec,
                    currentStep = curStep,
                    totalSteps = totSteps
                )
            )
        }

        val elapsed = System.currentTimeMillis() - startMs
        return baseImage to elapsed
    }

    fun upscaleWithTiles(
        engineConfig: EngineConfig,
        sourceImage: ImageBuffer,
        prompt: String,
        negativePrompt: String,
        baseSeed: Long,
        tileConfig: TileUpscaleConfig,
        onProgress: (PipelineProgress) -> Unit
    ): Triple<ImageBuffer, TileGridPlan, Long> {
        val startMs = System.currentTimeMillis()

        onProgress(
            PipelineProgress(
                phase = PipelinePhase.PREPARING_TILES,
                statusText = "Pre-upscaling base image (Lanczos-3)...",
                fraction = 0.02f
            )
        )

        val (targetW, targetH) = TileGridPlanner.computeTargetDimensions(
            sourceWidth = sourceImage.width,
            sourceHeight = sourceImage.height,
            scaleFactor = tileConfig.scaleFactor
        )
        val preUpscaled = LanczosResizer.resize(sourceImage, targetW, targetH)
        val plan = TileGridPlanner.plan(
            targetWidth = targetW,
            targetHeight = targetH,
            requestedTileSize = tileConfig.tileSize,
            requestedOverlap = tileConfig.tileOverlap
        )

        engine.ensureLoaded(engineConfig)

        val accumulator = TileCanvasAccumulator(plan.targetWidth, plan.targetHeight)
        val totalTiles = plan.tiles.size

        onProgress(
            PipelineProgress(
                phase = PipelinePhase.UPSCALING_TILES,
                statusText = "Planned ${plan.cols}×${plan.rows} grid ($totalTiles tiles) → ${plan.targetWidth}×${plan.targetHeight}",
                fraction = 0.05f,
                currentTileIndex = 0,
                totalTiles = totalTiles,
                activeTile = plan.tiles.firstOrNull(),
                gridPlan = plan,
                previewImage = preUpscaled
            )
        )

        for ((idx, tile) in plan.tiles.withIndex()) {
            val tileCrop = TileBlender.cropTile(preUpscaled, tile)
            val tileSeed = if (tileConfig.preserveSeedPerTile) baseSeed else baseSeed + idx.toLong() + 1L

            val tileRequest = GenerationRequest(
                prompt = prompt,
                negativePrompt = negativePrompt,
                width = tile.width,
                height = tile.height,
                steps = tileConfig.tileSteps,
                cfgScale = tileConfig.cfgScale,
                flowShift = tileConfig.flowShift,
                seed = tileSeed,
                sampleMethod = tileConfig.sampleMethod,
                scheduler = tileConfig.scheduler,
                initImage = tileCrop,
                strength = tileConfig.denoiseStrength,
                loraPath = engineConfig.modelPaths.loraPath,
                loraMultiplier = engineConfig.modelPaths.loraMultiplier
            )

            val refinedTile = engine.generate(tileRequest) { nativeEvt ->
                val subFrac = if (nativeEvt.total > 0) {
                    (nativeEvt.completed.toFloat() / nativeEvt.total.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val stageLower = nativeEvt.stage.lowercase()
                val innerFrac: Float
                val detailLabel: String
                var curStep = 0
                var totSteps = 0
                var stepSec = 0f

                when (stageLower) {
                    "loading" -> {
                        innerFrac = 0.08f * subFrac
                        val dp = nativeEvt.detail.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                        detailLabel = "Tile ${idx + 1}/$totalTiles · Loading weights$dp"
                    }
                    "preparing", "vae_encode" -> {
                        innerFrac = 0.14f
                        detailLabel = "Tile ${idx + 1}/$totalTiles · Encoding tile latents..."
                    }
                    "sampling" -> {
                        innerFrac = 0.15f + 0.78f * subFrac
                        curStep = nativeEvt.completed.toInt()
                        totSteps = nativeEvt.total.toInt()
                        stepSec = nativeEvt.stepSeconds
                        detailLabel = if (nativeEvt.total > 0) {
                            "Tile ${idx + 1}/$totalTiles (${tile.width}×${tile.height}) · Step ${nativeEvt.completed}/${nativeEvt.total}"
                        } else {
                            "Tile ${idx + 1}/$totalTiles · Denoising..."
                        }
                    }
                    "vae_decode", "vae_decoding", "decoding" -> {
                        innerFrac = 0.95f
                        detailLabel = "Tile ${idx + 1}/$totalTiles · Decoding tile with VAE..."
                    }
                    else -> {
                        innerFrac = 0.12f
                        detailLabel = "Tile ${idx + 1}/$totalTiles · ${nativeEvt.stage.ifBlank { "refining" }}"
                    }
                }
                val overallFrac = 0.05f + 0.93f * ((idx + innerFrac) / totalTiles.toFloat())
                onProgress(
                    PipelineProgress(
                        phase = PipelinePhase.UPSCALING_TILES,
                        statusText = detailLabel,
                        fraction = overallFrac,
                        currentTileIndex = idx,
                        totalTiles = totalTiles,
                        activeTile = tile,
                        gridPlan = plan,
                        stepSeconds = stepSec,
                        currentStep = curStep,
                        totalSteps = totSteps
                    )
                )
            }

            accumulator.blendTile(refinedTile, tile)
            val stitchedPreview = accumulator.composeProgressPreview(preUpscaled)

            onProgress(
                PipelineProgress(
                    phase = PipelinePhase.UPSCALING_TILES,
                    statusText = "Blended tile ${idx + 1}/$totalTiles seamlessly",
                    fraction = 0.05f + 0.93f * ((idx + 1f) / totalTiles.toFloat()),
                    currentTileIndex = idx,
                    totalTiles = totalTiles,
                    activeTile = tile,
                    gridPlan = plan,
                    previewImage = stitchedPreview
                )
            )
        }

        val finalImage = accumulator.finalizeImage()
        val elapsed = System.currentTimeMillis() - startMs

        onProgress(
            PipelineProgress(
                phase = PipelinePhase.COMPLETED,
                statusText = "Upscaled to ${finalImage.width}×${finalImage.height} in ${elapsed / 1000}s",
                fraction = 1.0f,
                currentTileIndex = totalTiles,
                totalTiles = totalTiles,
                gridPlan = plan,
                previewImage = finalImage
            )
        )

        return Triple(finalImage, plan, elapsed)
    }

    fun generateAndTileUpscale(
        engineConfig: EngineConfig,
        baseRequest: GenerationRequest,
        tileConfig: TileUpscaleConfig?,
        onBaseReady: (ImageBuffer, Long) -> Unit = { _, _ -> },
        onProgress: (PipelineProgress) -> Unit
    ): TwoStageResult {
        val hasUpscale = tileConfig != null
        val (baseImg, baseMs) = generateSmallBase(engineConfig, baseRequest) { p ->
            val scaledFrac = if (hasUpscale) p.fraction * 0.40f else p.fraction
            onProgress(p.copy(fraction = scaledFrac))
        }
        onBaseReady(baseImg, baseMs)

        if (tileConfig == null) {
            onProgress(
                PipelineProgress(
                    phase = PipelinePhase.COMPLETED,
                    statusText = "Generated ${baseImg.width}×${baseImg.height} in ${baseMs / 1000}s",
                    fraction = 1.0f,
                    previewImage = baseImg
                )
            )
            return TwoStageResult(
                baseImage = baseImg,
                upscaledImage = null,
                gridPlan = null,
                baseElapsedMs = baseMs,
                upscaleElapsedMs = 0L
            )
        }

        val (upscaled, plan, upscaleMs) = upscaleWithTiles(
            engineConfig = engineConfig,
            sourceImage = baseImg,
            prompt = baseRequest.prompt,
            negativePrompt = baseRequest.negativePrompt,
            baseSeed = baseRequest.seed,
            tileConfig = tileConfig
        ) { p ->
            val scaledFrac = 0.40f + p.fraction * 0.60f
            onProgress(p.copy(fraction = scaledFrac))
        }

        return TwoStageResult(
            baseImage = baseImg,
            upscaledImage = upscaled,
            gridPlan = plan,
            baseElapsedMs = baseMs,
            upscaleElapsedMs = upscaleMs
        )
    }
}
