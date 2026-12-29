package com.mosstile.studio.engine

import java.io.File
import java.util.concurrent.CancellationException

/**
 * Thread-safe wrapper over the native stable-diffusion.cpp MOSS-Image context.
 * Keeps the sd_ctx_t alive across small base generation and subsequent upscale tiles
 * so prompt embeddings stay cached (avoiding repeated Qwen3.5 9B text encoding).
 */
class MossNativeEngine : MossInferenceEngine {

    private val lock = Any()
    private var handlePtr: Long = 0L
    private var activeConfig: EngineConfig? = null

    @Volatile
    private var cancelled: Boolean = false

    override fun ensureLoaded(config: EngineConfig) {
        if (!MossNativeBridge.isLibraryLoaded) {
            throw IllegalStateException(
                "Native MOSS engine unavailable (${MossNativeBridge.loadError ?: "libmosstile_jni not loaded"})"
            )
        }
        validateFiles(config.modelPaths)

        synchronized(lock) {
            if (handlePtr != 0L && activeConfig == config) {
                return
            }
            if (handlePtr != 0L) {
                MossNativeBridge.nativeDestroyContext(handlePtr)
                handlePtr = 0L
                activeConfig = null
            }

            val maxRamSpec = formatMaxRamGiB(config.maxRamGb)
            val ptr = MossNativeBridge.nativeCreateContext(
                diffusionPath = config.modelPaths.diffusionModelPath,
                llmPath = config.modelPaths.textEncoderPath,
                vaePath = config.modelPaths.vaePath,
                tokenizerPath = config.modelPaths.tokenizerPath,
                nThreads = config.threads.coerceIn(1, 16),
                maxRam = maxRamSpec,
                backend = config.backend,
                enableMmap = config.enableMmap,
                flashAttn = config.flashAttention,
                lowRamMode = config.lowRamMode,
                conditioningCacheSize = config.conditioningCacheSize
            )
            if (ptr == 0L) {
                val err = MossNativeBridge.nativeGetLastError().ifBlank { "Failed to initialize MOSS context" }
                throw IllegalStateException(err)
            }
            handlePtr = ptr
            activeConfig = config
        }
    }

    override fun generate(
        request: GenerationRequest,
        onProgress: (NativeProgressEvent) -> Unit
    ): ImageBuffer {
        cancelled = false
        val currentHandle: Long
        val vaeTiling: Boolean
        synchronized(lock) {
            currentHandle = handlePtr
            vaeTiling = activeConfig?.vaeTiling ?: true
        }
        if (currentHandle == 0L) {
            throw IllegalStateException("MOSS engine context not loaded")
        }

        val alignedW = alignTo16(request.width)
        val alignedH = alignTo16(request.height)

        val listener = object : NativeProgressListener {
            override fun onNativeProgress(
                stage: String,
                detail: String,
                completed: Long,
                total: Long,
                stepSeconds: Float
            ) {
                onProgress(NativeProgressEvent(stage, detail, completed, total, stepSeconds))
            }
        }

        val resultPixels = MossNativeBridge.nativeGenerateImage(
            handlePtr = currentHandle,
            prompt = request.prompt,
            negativePrompt = request.negativePrompt,
            width = alignedW,
            height = alignedH,
            steps = request.steps.coerceAtLeast(1),
            cfgScale = request.cfgScale,
            flowShift = request.flowShift,
            seed = request.seed,
            sampleMethod = request.sampleMethod,
            scheduler = request.scheduler,
            initArgb = request.initImage?.pixels,
            initWidth = request.initImage?.width ?: 0,
            initHeight = request.initImage?.height ?: 0,
            strength = request.strength.coerceIn(0.05f, 1.0f),
            vaeTiling = vaeTiling,
            loraPath = request.loraPath,
            loraMultiplier = request.loraMultiplier,
            progressListener = listener
        )

        if (cancelled) {
            throw CancellationException("Generation cancelled by user")
        }
        if (resultPixels == null || resultPixels.size != alignedW * alignedH) {
            val err = MossNativeBridge.nativeGetLastError().ifBlank { "MOSS image generation failed" }
            if (err.contains("cancelled", ignoreCase = true)) {
                throw CancellationException(err)
            }
            throw IllegalStateException(err)
        }
        return ImageBuffer(alignedW, alignedH, resultPixels)
    }

    override fun cancel() {
        cancelled = true
        val ptr = synchronized(lock) { handlePtr }
        if (ptr != 0L) {
            MossNativeBridge.nativeCancel(ptr)
        }
    }

    override fun unloadModels() {
        val ptr = synchronized(lock) { handlePtr }
        if (ptr != 0L) {
            MossNativeBridge.nativeUnloadModels(ptr)
        }
    }

    override fun release() {
        synchronized(lock) {
            if (handlePtr != 0L) {
                MossNativeBridge.nativeDestroyContext(handlePtr)
                handlePtr = 0L
                activeConfig = null
            }
        }
    }

    private fun validateFiles(paths: MossModelPaths) {
        fun check(label: String, path: String) {
            require(path.isNotBlank()) { "$label path is not set" }
            val f = File(path)
            require(f.exists() && f.isFile && f.length() > 0L) {
                "$label file missing or empty: $path"
            }
        }
        check("MOSS-Image Diffusion Model", paths.diffusionModelPath)
        check("Qwen3.5-9B Text Encoder", paths.textEncoderPath)
        check("FLUX.2 VAE", paths.vaePath)
        check("Qwen3.5 Tokenizer", paths.tokenizerPath)
        if (paths.loraPath.isNotBlank()) {
            check("LoRA", paths.loraPath)
        }
    }

    companion object {
        fun alignTo16(value: Int): Int = ((value + 8) / 16).coerceAtLeast(4) * 16
        fun formatMaxRamGiB(maxRamGb: Int): String = maxRamGb.coerceAtLeast(2).toString()
    }
}
