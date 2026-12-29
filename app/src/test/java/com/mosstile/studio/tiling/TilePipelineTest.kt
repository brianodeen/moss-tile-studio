package com.mosstile.studio.tiling

import com.mosstile.studio.engine.EngineConfig
import com.mosstile.studio.engine.GenerationRequest
import com.mosstile.studio.engine.ImageBuffer
import com.mosstile.studio.engine.MossInferenceEngine
import com.mosstile.studio.engine.MossModelPaths
import com.mosstile.studio.engine.NativeProgressEvent
import com.mosstile.studio.engine.TileUpscaleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TilePipelineTest {

    @Test
    fun tileGridPlanner_coversEveryPixelAndAlignsTo16() {
        val (targetW, targetH) = TileGridPlanner.computeTargetDimensions(512, 512, 2.0f)
        assertEquals(1024, targetW)
        assertEquals(1024, targetH)

        val plan = TileGridPlanner.plan(targetW, targetH, requestedTileSize = 512, requestedOverlap = 64)
        assertEquals(1024, plan.targetWidth)
        assertEquals(1024, plan.targetHeight)
        assertTrue(plan.tiles.size >= 4)

        val covered = BooleanArray(plan.targetWidth * plan.targetHeight)
        for (tile in plan.tiles) {
            assertEquals(0, tile.width % 16)
            assertEquals(0, tile.height % 16)
            assertTrue(tile.x >= 0 && tile.x + tile.width <= plan.targetWidth)
            assertTrue(tile.y >= 0 && tile.y + tile.height <= plan.targetHeight)
            for (y in tile.y until tile.y + tile.height) {
                for (x in tile.x until tile.x + tile.width) {
                    covered[y * plan.targetWidth + x] = true
                }
            }
        }
        assertTrue("Every pixel must be covered by at least one tile", covered.all { it })
    }

    @Test
    fun tileGridPlanner_handlesNonSquare1Point5Scale() {
        val (tw, th) = TileGridPlanner.computeTargetDimensions(512, 768, 1.5f)
        assertEquals(0, tw % 16)
        assertEquals(0, th % 16)
        assertEquals(768, tw)
        assertEquals(1152, th)

        val plan = TileGridPlanner.plan(tw, th, requestedTileSize = 512, requestedOverlap = 64)
        assertEquals(2, plan.cols)
        assertEquals(3, plan.rows)
        assertEquals(6, plan.tiles.size)
    }

    @Test
    fun tileBlender_preservesGradientWithZeroSeamArtifacts() {
        val w = 320
        val h = 320
        val srcPixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val r = (x * 255) / (w - 1)
            val g = (y * 255) / (h - 1)
            val b = ((x + y) * 255) / (w + h - 2)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val source = ImageBuffer(w, h, srcPixels)
        val plan = TileGridPlanner.plan(w, h, requestedTileSize = 192, requestedOverlap = 48)
        assertEquals(4, plan.tiles.size)

        val acc = TileCanvasAccumulator(w, h)
        for (tile in plan.tiles) {
            val crop = TileBlender.cropTile(source, tile)
            acc.blendTile(crop, tile)
        }
        val stitched = acc.finalizeImage()

        var maxChannelDiff = 0
        for (i in srcPixels.indices) {
            val a = srcPixels[i]
            val b = stitched.pixels[i]
            val dr = abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF))
            val dg = abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF))
            val db = abs((a and 0xFF) - (b and 0xFF))
            maxChannelDiff = maxOf(maxChannelDiff, dr, dg, db)
        }
        assertTrue("Expected <=1 rounding error across tile seams, got $maxChannelDiff", maxChannelDiff <= 1)
    }

    @Test
    fun lanczosResizer_preservesUniformColorExactly() {
        val color = (0xFF shl 24) or (114 shl 16) or (198 shl 8) or 142
        val small = ImageBuffer(64, 64, IntArray(64 * 64) { color })
        val upscaled = LanczosResizer.resize(small, 128, 128)
        assertEquals(128, upscaled.width)
        assertEquals(128, upscaled.height)
        for (px in upscaled.pixels) {
            assertEquals(color, px)
        }
    }

    @Test
    fun twoStagePipeline_generatesSmallBaseThenRefinesEveryTile() {
        val calls = mutableListOf<GenerationRequest>()
        val fakeEngine = object : MossInferenceEngine {
            override fun ensureLoaded(config: EngineConfig) {}
            override fun generate(
                request: GenerationRequest,
                onProgress: (NativeProgressEvent) -> Unit
            ): ImageBuffer {
                calls.add(request)
                onProgress(NativeProgressEvent("sampling", "step", 1, 1, 0.1f))
                val init = request.initImage
                return if (init != null) {
                    // Identity refinement verifying img2img tile dimensions match
                    ImageBuffer(init.width, init.height, init.pixels.copyOf())
                } else {
                    val px = IntArray(request.width * request.height) { (0xFF shl 24) or (80 shl 16) or (180 shl 8) or 120 }
                    ImageBuffer(request.width, request.height, px)
                }
            }
            override fun cancel() {}
            override fun unloadModels() {}
            override fun release() {}
        }

        val pipeline = MossTilePipeline(fakeEngine)
        val engineConfig = EngineConfig(
            modelPaths = MossModelPaths("dit.gguf", "qwen.gguf", "vae.safetensors", "tokenizer.json")
        )
        val baseReq = GenerationRequest(
            prompt = "test moss scene",
            width = 128,
            height = 128,
            steps = 8,
            seed = 7L
        )
        val tileCfg = TileUpscaleConfig(
            scaleFactor = 2.0f,
            tileSize = 160,
            tileOverlap = 32,
            denoiseStrength = 0.35f,
            tileSteps = 6
        )

        val result = pipeline.generateAndTileUpscale(
            engineConfig = engineConfig,
            baseRequest = baseReq,
            tileConfig = tileCfg
        ) {}

        assertEquals(128, result.baseImage.width)
        assertEquals(128, result.baseImage.height)
        val upscaled = result.upscaledImage!!
        assertEquals(256, upscaled.width)
        assertEquals(256, upscaled.height)
        assertEquals(4, result.gridPlan!!.tiles.size)
        // 1 txt2img call + 4 img2img tile calls
        assertEquals(5, calls.size)
        assertEquals(null, calls[0].initImage)
        for (i in 1..4) {
            assertTrue(calls[i].initImage != null)
            assertEquals(160, calls[i].width)
            assertEquals(160, calls[i].height)
            assertEquals(0.35f, calls[i].strength, 1e-4f)
        }
    }

    @Test
    fun maxRamFormatting_outputsPlainNumericGiB() {
        assertEquals("6", com.mosstile.studio.engine.MossNativeEngine.formatMaxRamGiB(6))
        assertEquals("2", com.mosstile.studio.engine.MossNativeEngine.formatMaxRamGiB(0))
        assertEquals("12", com.mosstile.studio.engine.MossNativeEngine.formatMaxRamGiB(12))
    }
}
