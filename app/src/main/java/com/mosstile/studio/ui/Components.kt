package com.mosstile.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosstile.studio.tiling.TileGridPlan
import com.mosstile.studio.ui.theme.MossAmber
import com.mosstile.studio.ui.theme.MossPrimary

/**
 * Interactive draggable split-screen viewer comparing the Small Base image (left)
 * against the Seamless Tiled Upscaled image (right).
 */
@Composable
fun BeforeAfterComparisonView(
    baseBitmap: Bitmap,
    upscaledBitmap: Bitmap,
    modifier: Modifier = Modifier
) {
    var splitFraction by remember { mutableFloatStateOf(0.5f) }
    val aspect = (upscaledBitmap.width.toFloat() / upscaledBitmap.height.toFloat()).coerceIn(0.5f, 2.0f)
    val baseImg = remember(baseBitmap) { baseBitmap.asImageBitmap() }
    val upImg = remember(upscaledBitmap) { upscaledBitmap.asImageBitmap() }

    Box(
        modifier = modifier
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    splitFraction = (splitFraction + dragAmount / size.width.toFloat()).coerceIn(0.04f, 0.96f)
                }
            }
    ) {
        // Full right layer: Upscaled image
        Image(
            bitmap = upImg,
            contentDescription = "Tiled upscaled result",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        // Clipped left layer: Small base image
        Canvas(modifier = Modifier.fillMaxSize()) {
            val splitX = size.width * splitFraction
            clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                drawImage(
                    image = baseImg,
                    dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())
                )
            }
            // Divider line + handle
            drawLine(
                color = Color.White.copy(alpha = 0.92f),
                start = Offset(splitX, 0f),
                end = Offset(splitX, size.height),
                strokeWidth = 2.5.dp.toPx()
            )
            drawCircle(
                color = MossPrimary,
                radius = 12.dp.toPx(),
                center = Offset(splitX, size.height / 2f)
            )
            drawCircle(
                color = Color.White,
                radius = 12.dp.toPx(),
                center = Offset(splitX, size.height / 2f),
                style = Stroke(width = 2.dp.toPx())
            )
        }

        // Resolution pills
        Text(
            text = "Base ${baseBitmap.width}×${baseBitmap.height}",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Text(
            text = "Tiled ${upscaledBitmap.width}×${upscaledBitmap.height}",
            color = MossPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Displays live stitched tile preview with an interactive tile grid overlay
 * highlighting completed tiles (emerald) and the currently rendering tile (amber).
 */
@Composable
fun TileGridOverlayPreview(
    bitmap: Bitmap,
    gridPlan: TileGridPlan?,
    currentTileIndex: Int,
    modifier: Modifier = Modifier
) {
    val aspect = (bitmap.width.toFloat() / bitmap.height.toFloat()).coerceIn(0.5f, 2.0f)
    val img = remember(bitmap) { bitmap.asImageBitmap() }

    Box(
        modifier = modifier
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(14.dp))
            .clipToBounds()
            .background(Color.Black)
    ) {
        Image(
            bitmap = img,
            contentDescription = "MOSS generation preview",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        if (gridPlan != null && currentTileIndex in 0 until gridPlan.tiles.size) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val sx = size.width / gridPlan.targetWidth.toFloat()
                val sy = size.height / gridPlan.targetHeight.toFloat()

                for (tile in gridPlan.tiles) {
                    val left = tile.x * sx
                    val top = tile.y * sy
                    val w = tile.width * sx
                    val h = tile.height * sy
                    val isDone = tile.index < currentTileIndex
                    val isActive = tile.index == currentTileIndex

                    val strokeColor = when {
                        isActive -> MossAmber
                        isDone -> MossPrimary.copy(alpha = 0.65f)
                        else -> Color.White.copy(alpha = 0.25f)
                    }
                    val strokeWidth = if (isActive) 2.5.dp.toPx() else 1.dp.toPx()
                    if (isActive) {
                        drawRect(
                            color = MossAmber.copy(alpha = 0.14f),
                            topLeft = Offset(left, top),
                            size = Size(w, h)
                        )
                    }
                    drawRect(
                        color = strokeColor,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        style = Stroke(width = strokeWidth)
                    )
                }
            }
        }
    }
}
