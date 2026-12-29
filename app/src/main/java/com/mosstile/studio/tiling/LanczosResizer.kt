package com.mosstile.studio.tiling

import com.mosstile.studio.engine.ImageBuffer
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * High-quality separable 2-pass Lanczos-3 image resizer operating on ARGB_8888 ImageBuffer.
 * Produces crisp pre-upscaled base tiles for MOSS-Image tiled img2img refinement.
 */
object LanczosResizer {
    private const val A = 3.0

    fun resize(src: ImageBuffer, targetWidth: Int, targetHeight: Int): ImageBuffer {
        require(targetWidth > 0 && targetHeight > 0) {
            "Target size must be positive: ${targetWidth}x${targetHeight}"
        }
        if (src.width == targetWidth && src.height == targetHeight) {
            return ImageBuffer(src.width, src.height, src.pixels.copyOf())
        }

        // Pass 1: Horizontal resize -> intermediate float RGB buffer [targetWidth * src.height * 3]
        val horiz = FloatArray(targetWidth * src.height * 3)
        val xScale = src.width.toDouble() / targetWidth.toDouble()
        val xFilterScale = if (xScale > 1.0) xScale else 1.0
        val xSupport = A * xFilterScale

        val xStarts = IntArray(targetWidth)
        val xCounts = IntArray(targetWidth)
        val xWeightsList = Array(targetWidth) { FloatArray(0) }

        for (dx in 0 until targetWidth) {
            val center = (dx + 0.5) * xScale - 0.5
            val left = floor(center - xSupport).toInt().coerceAtLeast(0)
            val right = ceil(center + xSupport).toInt().coerceAtMost(src.width - 1)
            val count = (right - left + 1).coerceAtLeast(1)
            val weights = FloatArray(count)
            var sum = 0.0
            for (i in 0 until count) {
                val sx = left + i
                val w = lanczos((sx - center) / xFilterScale)
                weights[i] = w.toFloat()
                sum += w
            }
            if (sum != 0.0) {
                val inv = (1.0 / sum).toFloat()
                for (i in 0 until count) weights[i] *= inv
            } else {
                weights[0] = 1f
            }
            xStarts[dx] = left
            xCounts[dx] = count
            xWeightsList[dx] = weights
        }

        for (y in 0 until src.height) {
            val srcRow = y * src.width
            val dstRow = y * targetWidth * 3
            for (dx in 0 until targetWidth) {
                val start = xStarts[dx]
                val count = xCounts[dx]
                val weights = xWeightsList[dx]
                var r = 0f
                var g = 0f
                var b = 0f
                for (i in 0 until count) {
                    val px = src.pixels[srcRow + start + i]
                    val w = weights[i]
                    r += ((px ushr 16) and 0xFF) * w
                    g += ((px ushr 8) and 0xFF) * w
                    b += (px and 0xFF) * w
                }
                val outIdx = dstRow + dx * 3
                horiz[outIdx] = r
                horiz[outIdx + 1] = g
                horiz[outIdx + 2] = b
            }
        }

        // Pass 2: Vertical resize -> final ARGB_8888 pixels
        val outPixels = IntArray(targetWidth * targetHeight)
        val yScale = src.height.toDouble() / targetHeight.toDouble()
        val yFilterScale = if (yScale > 1.0) yScale else 1.0
        val ySupport = A * yFilterScale

        for (dy in 0 until targetHeight) {
            val center = (dy + 0.5) * yScale - 0.5
            val top = floor(center - ySupport).toInt().coerceAtLeast(0)
            val bottom = ceil(center + ySupport).toInt().coerceAtMost(src.height - 1)
            val count = (bottom - top + 1).coerceAtLeast(1)
            val weights = FloatArray(count)
            var sum = 0.0
            for (i in 0 until count) {
                val sy = top + i
                val w = lanczos((sy - center) / yFilterScale)
                weights[i] = w.toFloat()
                sum += w
            }
            if (sum != 0.0) {
                val inv = (1.0 / sum).toFloat()
                for (i in 0 until count) weights[i] *= inv
            } else {
                weights[0] = 1f
            }

            val dstRow = dy * targetWidth
            for (dx in 0 until targetWidth) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (i in 0 until count) {
                    val sy = top + i
                    val idx = (sy * targetWidth + dx) * 3
                    val w = weights[i]
                    r += horiz[idx] * w
                    g += horiz[idx + 1] * w
                    b += horiz[idx + 2] * w
                }
                val ri = r.roundToInt().coerceIn(0, 255)
                val gi = g.roundToInt().coerceIn(0, 255)
                val bi = b.roundToInt().coerceIn(0, 255)
                outPixels[dstRow + dx] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        return ImageBuffer(targetWidth, targetHeight, outPixels)
    }

    private fun sinc(x: Double): Double {
        if (x == 0.0) return 1.0
        val px = PI * x
        return sin(px) / px
    }

    private fun lanczos(x: Double): Double {
        val ax = kotlin.math.abs(x)
        if (ax >= A) return 0.0
        return sinc(ax) * sinc(ax / A)
    }
}
