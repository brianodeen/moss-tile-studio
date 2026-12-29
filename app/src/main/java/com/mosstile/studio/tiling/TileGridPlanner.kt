package com.mosstile.studio.tiling

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TileSpec(
    val index: Int,
    val row: Int,
    val col: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val hasLeftOverlap: Boolean,
    val hasRightOverlap: Boolean,
    val hasTopOverlap: Boolean,
    val hasBottomOverlap: Boolean,
    val overlapPx: Int
)

data class TileGridPlan(
    val targetWidth: Int,
    val targetHeight: Int,
    val rows: Int,
    val cols: Int,
    val tileSize: Int,
    val overlapPx: Int,
    val tiles: List<TileSpec>
)

/**
 * Plans an overlapping tile grid whose canvas and individual tile dimensions
 * are strictly divisible by 16 (as required by MOSS-Image's FLUX.2 VAE + DiT).
 */
object TileGridPlanner {

    fun alignTo16(value: Int, minimum: Int = 64): Int {
        val clamped = max(minimum, value)
        return ((clamped + 8) / 16) * 16
    }

    fun computeTargetDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        scaleFactor: Float
    ): Pair<Int, Int> {
        require(sourceWidth > 0 && sourceHeight > 0) { "Source dimensions must be positive" }
        require(scaleFactor >= 1.0f) { "Scale factor must be >= 1.0" }
        val w = alignTo16((sourceWidth * scaleFactor).roundToInt(), minimum = 64)
        val h = alignTo16((sourceHeight * scaleFactor).roundToInt(), minimum = 64)
        return w to h
    }

    fun plan(
        targetWidth: Int,
        targetHeight: Int,
        requestedTileSize: Int = 512,
        requestedOverlap: Int = 64
    ): TileGridPlan {
        val canvasW = alignTo16(targetWidth, minimum = 64)
        val canvasH = alignTo16(targetHeight, minimum = 64)
        val tileSize = alignTo16(requestedTileSize, minimum = 128)

        val maxAllowedOverlap = ((tileSize / 2) / 16) * 16 - 16
        val overlap = alignTo16(
            requestedOverlap.coerceIn(16, max(16, maxAllowedOverlap)),
            minimum = 16
        )

        val xStarts = computeAxisStarts(canvasW, tileSize, overlap)
        val yStarts = computeAxisStarts(canvasH, tileSize, overlap)

        val tileW = min(tileSize, canvasW)
        val tileH = min(tileSize, canvasH)

        val tiles = ArrayList<TileSpec>(xStarts.size * yStarts.size)
        var idx = 0
        for (row in yStarts.indices) {
            val y = yStarts[row]
            val hasTop = row > 0
            val hasBottom = row < yStarts.lastIndex
            for (col in xStarts.indices) {
                val x = xStarts[col]
                val hasLeft = col > 0
                val hasRight = col < xStarts.lastIndex
                tiles.add(
                    TileSpec(
                        index = idx++,
                        row = row,
                        col = col,
                        x = x,
                        y = y,
                        width = tileW,
                        height = tileH,
                        hasLeftOverlap = hasLeft,
                        hasRightOverlap = hasRight,
                        hasTopOverlap = hasTop,
                        hasBottomOverlap = hasBottom,
                        overlapPx = overlap
                    )
                )
            }
        }

        return TileGridPlan(
            targetWidth = canvasW,
            targetHeight = canvasH,
            rows = yStarts.size,
            cols = xStarts.size,
            tileSize = tileSize,
            overlapPx = overlap,
            tiles = tiles
        )
    }

    private fun computeAxisStarts(canvasLen: Int, tileLen: Int, overlap: Int): List<Int> {
        if (canvasLen <= tileLen) {
            return listOf(0)
        }
        val stride = (tileLen - overlap).coerceAtLeast(16)
        val starts = mutableListOf<Int>()
        var pos = 0
        while (pos + tileLen < canvasLen) {
            starts.add(pos)
            pos += stride
        }
        val lastStart = canvasLen - tileLen
        if (starts.isEmpty() || starts.last() != lastStart) {
            starts.add(lastStart)
        }
        return starts
    }
}
