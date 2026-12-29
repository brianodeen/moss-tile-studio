package com.mosstile.studio.tiling

import com.mosstile.studio.engine.ImageBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Extracts tile crops and accumulates refined MOSS-Image tiles into a seamless
 * high-resolution canvas using raised-cosine (Hann) feather masks on interior overlaps.
 * Exterior canvas edges retain full 1.0 weight so outer borders stay crisp.
 */
object TileBlender {

    fun cropTile(source: ImageBuffer, tile: TileSpec): ImageBuffer {
        require(tile.x >= 0 && tile.y >= 0) { "Negative tile origin: (${tile.x}, ${tile.y})" }
        require(tile.x + tile.width <= source.width && tile.y + tile.height <= source.height) {
            "Tile (${tile.x},${tile.y},${tile.width}x${tile.height}) exceeds source (${source.width}x${source.height})"
        }
        val dst = IntArray(tile.width * tile.height)
        for (row in 0 until tile.height) {
            val srcOffset = (tile.y + row) * source.width + tile.x
            val dstOffset = row * tile.width
            System.arraycopy(source.pixels, srcOffset, dst, dstOffset, tile.width)
        }
        return ImageBuffer(tile.width, tile.height, dst)
    }

    /**
     * Builds 1D raised-cosine feather weights along an axis of length [length].
     * Only interior edges ([fadeStart], [fadeEnd]) feather smoothly over [featherPx].
     */
    fun buildAxisWeights(
        length: Int,
        featherPx: Int,
        fadeStart: Boolean,
        fadeEnd: Boolean
    ): FloatArray {
        val weights = FloatArray(length) { 1.0f }
        val feather = featherPx.coerceIn(1, (length / 2).coerceAtLeast(1))
        for (i in 0 until length) {
            var w = 1.0f
            if (fadeStart && i < feather) {
                val t = (i + 0.5) / feather.toDouble()
                w *= (0.5 * (1.0 - cos(PI * t))).toFloat()
            }
            val distFromEnd = length - 1 - i
            if (fadeEnd && distFromEnd < feather) {
                val t = (distFromEnd + 0.5) / feather.toDouble()
                w *= (0.5 * (1.0 - cos(PI * t))).toFloat()
            }
            weights[i] = w.coerceAtLeast(1e-4f)
        }
        return weights
    }
}

class TileCanvasAccumulator(
    val width: Int,
    val height: Int
) {
    private val size = width * height
    private val rSum = FloatArray(size)
    private val gSum = FloatArray(size)
    private val bSum = FloatArray(size)
    private val wSum = FloatArray(size)

    fun blendTile(tileImage: ImageBuffer, tile: TileSpec) {
        require(tileImage.width == tile.width && tileImage.height == tile.height) {
            "Tile image ${tileImage.width}x${tileImage.height} != spec ${tile.width}x${tile.height}"
        }
        val wx = TileBlender.buildAxisWeights(
            length = tile.width,
            featherPx = tile.overlapPx,
            fadeStart = tile.hasLeftOverlap,
            fadeEnd = tile.hasRightOverlap
        )
        val wy = TileBlender.buildAxisWeights(
            length = tile.height,
            featherPx = tile.overlapPx,
            fadeStart = tile.hasTopOverlap,
            fadeEnd = tile.hasBottomOverlap
        )

        val srcPixels = tileImage.pixels
        for (ty in 0 until tile.height) {
            val weightY = wy[ty]
            val dstRow = (tile.y + ty) * width + tile.x
            val srcRow = ty * tile.width
            for (tx in 0 until tile.width) {
                val w = wx[tx] * weightY
                val px = srcPixels[srcRow + tx]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val dstIdx = dstRow + tx
                rSum[dstIdx] += r * w
                gSum[dstIdx] += g * w
                bSum[dstIdx] += b * w
                wSum[dstIdx] += w
            }
        }
    }

    /**
     * Composes a live preview where completed tiles show their blended refinement
     * and pending regions fall back smoothly to the Lanczos pre-upscaled canvas.
     */
    fun composeProgressPreview(fallbackBase: ImageBuffer): ImageBuffer {
        require(fallbackBase.width == width && fallbackBase.height == height)
        val out = IntArray(size)
        val basePixels = fallbackBase.pixels
        for (i in 0 until size) {
            val w = wSum[i]
            if (w > 0f) {
                val inv = 1f / w
                val r = (rSum[i] * inv).roundToInt().coerceIn(0, 255)
                val g = (gSum[i] * inv).roundToInt().coerceIn(0, 255)
                val b = (bSum[i] * inv).roundToInt().coerceIn(0, 255)
                out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            } else {
                out[i] = basePixels[i]
            }
        }
        return ImageBuffer(width, height, out)
    }

    fun finalizeImage(): ImageBuffer {
        val out = IntArray(size)
        for (i in 0 until size) {
            val w = wSum[i]
            if (w > 0f) {
                val inv = 1f / w
                val r = (rSum[i] * inv).roundToInt().coerceIn(0, 255)
                val g = (gSum[i] * inv).roundToInt().coerceIn(0, 255)
                val b = (bSum[i] * inv).roundToInt().coerceIn(0, 255)
                out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            } else {
                out[i] = 0xFF000000.toInt()
            }
        }
        return ImageBuffer(width, height, out)
    }
}
