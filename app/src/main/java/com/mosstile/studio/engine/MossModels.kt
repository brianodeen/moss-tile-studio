package com.mosstile.studio.engine

import android.graphics.Bitmap

/**
 * Pure pixel buffer (ARGB_8888) used across native JNI, tile slicing,
 * feather blending, and JVM unit tests without coupling core math to Android Bitmap.
 */
data class ImageBuffer(
    val width: Int,
    val height: Int,
    val pixels: IntArray
) {
    init {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x${height}" }
        require(pixels.size == width * height) {
            "Pixel count ${pixels.size} != ${width * height}"
        }
    }

    fun toBitmap(): Bitmap {
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ImageBuffer) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }

    companion object {
        fun fromBitmap(bitmap: Bitmap): ImageBuffer {
            val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            val pixels = IntArray(argb.width * argb.height)
            argb.getPixels(pixels, 0, argb.width, 0, 0, argb.width, argb.height)
            if (argb !== bitmap) {
                argb.recycle()
            }
            return ImageBuffer(argb.width, argb.height, pixels)
        }
    }
}

data class MossModelPaths(
    val diffusionModelPath: String,
    val textEncoderPath: String,
    val vaePath: String,
    val tokenizerPath: String,
    val loraPath: String = "",
    val loraMultiplier: Float = 1.0f
) {
    fun isComplete(): Boolean =
        diffusionModelPath.isNotBlank() &&
            textEncoderPath.isNotBlank() &&
            vaePath.isNotBlank() &&
            tokenizerPath.isNotBlank()
}

data class EngineConfig(
    val modelPaths: MossModelPaths,
    val threads: Int = 4,
    val maxRamGb: Int = 4,
    val backend: String = "auto",
    val enableMmap: Boolean = true,
    val flashAttention: Boolean = true,
    val lowRamMode: Boolean = true,
    val vaeTiling: Boolean = true,
    val conditioningCacheSize: Int = 4
)

data class GenerationRequest(
    val prompt: String,
    val negativePrompt: String = "",
    val width: Int = 512,
    val height: Int = 512,
    val steps: Int = 16,
    val cfgScale: Float = 3.0f,
    val flowShift: Float = 5.0f,
    val seed: Long = 42L,
    val sampleMethod: String = "euler",
    val scheduler: String = "discrete",
    val initImage: ImageBuffer? = null,
    val strength: Float = 0.35f,
    val loraPath: String = "",
    val loraMultiplier: Float = 1.0f
)

data class TileUpscaleConfig(
    val scaleFactor: Float = 2.0f,
    val tileSize: Int = 512,
    val tileOverlap: Int = 64,
    val denoiseStrength: Float = 0.35f,
    val tileSteps: Int = 12,
    val cfgScale: Float = 3.0f,
    val flowShift: Float = 5.0f,
    val sampleMethod: String = "euler",
    val scheduler: String = "discrete",
    val preserveSeedPerTile: Boolean = false
)

data class NativeProgressEvent(
    val stage: String,
    val detail: String,
    val completed: Long,
    val total: Long,
    val stepSeconds: Float
)

interface MossInferenceEngine {
    fun ensureLoaded(config: EngineConfig)
    fun generate(
        request: GenerationRequest,
        onProgress: (NativeProgressEvent) -> Unit = {}
    ): ImageBuffer
    fun cancel()
    fun unloadModels()
    fun release()
}
