package com.mosstile.studio.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SavedCreation(
    val id: String,
    val prompt: String,
    val negativePrompt: String,
    val seed: Long,
    val baseWidth: Int,
    val baseHeight: Int,
    val upscaledWidth: Int?,
    val upscaledHeight: Int?,
    val tileCount: Int,
    val baseFilePath: String,
    val upscaledFilePath: String?,
    val createdAtMs: Long
) {
    val primaryFilePath: String get() = upscaledFilePath ?: baseFilePath
    val displayWidth: Int get() = upscaledWidth ?: baseWidth
    val displayHeight: Int get() = upscaledHeight ?: baseHeight
}

class GalleryRepository(private val context: Context) {

    private val galleryDir: File = File(context.filesDir, "gallery").apply {
        if (!exists()) mkdirs()
    }

    fun saveCreation(
        prompt: String,
        negativePrompt: String,
        seed: Long,
        baseBitmap: Bitmap,
        upscaledBitmap: Bitmap?,
        tileCount: Int
    ): SavedCreation {
        val id = UUID.randomUUID().toString().take(8) + "_" + System.currentTimeMillis()
        val baseFile = File(galleryDir, "${id}_base.png")
        FileOutputStream(baseFile).use { out ->
            baseBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        var upscaledFile: File? = null
        if (upscaledBitmap != null) {
            upscaledFile = File(galleryDir, "${id}_upscaled.png")
            FileOutputStream(upscaledFile).use { out ->
                upscaledBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }

        val item = SavedCreation(
            id = id,
            prompt = prompt,
            negativePrompt = negativePrompt,
            seed = seed,
            baseWidth = baseBitmap.width,
            baseHeight = baseBitmap.height,
            upscaledWidth = upscaledBitmap?.width,
            upscaledHeight = upscaledBitmap?.height,
            tileCount = tileCount,
            baseFilePath = baseFile.absolutePath,
            upscaledFilePath = upscaledFile?.absolutePath,
            createdAtMs = System.currentTimeMillis()
        )

        val meta = JSONObject().apply {
            put("id", item.id)
            put("prompt", item.prompt)
            put("negativePrompt", item.negativePrompt)
            put("seed", item.seed)
            put("baseWidth", item.baseWidth)
            put("baseHeight", item.baseHeight)
            if (item.upscaledWidth != null) put("upscaledWidth", item.upscaledWidth)
            if (item.upscaledHeight != null) put("upscaledHeight", item.upscaledHeight)
            put("tileCount", item.tileCount)
            put("baseFilePath", item.baseFilePath)
            if (item.upscaledFilePath != null) put("upscaledFilePath", item.upscaledFilePath)
            put("createdAtMs", item.createdAtMs)
        }
        File(galleryDir, "${id}.json").writeText(meta.toString(2))
        return item
    }

    fun listCreations(): List<SavedCreation> {
        val files = galleryDir.listFiles { f -> f.extension == "json" } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                val obj = JSONObject(file.readText())
                val basePath = obj.getString("baseFilePath")
                if (!File(basePath).exists()) return@mapNotNull null
                val upPath = obj.optString("upscaledFilePath", "").takeIf { it.isNotBlank() && File(it).exists() }
                SavedCreation(
                    id = obj.getString("id"),
                    prompt = obj.optString("prompt", ""),
                    negativePrompt = obj.optString("negativePrompt", ""),
                    seed = obj.optLong("seed", 0L),
                    baseWidth = obj.optInt("baseWidth", 512),
                    baseHeight = obj.optInt("baseHeight", 512),
                    upscaledWidth = if (obj.has("upscaledWidth") && upPath != null) obj.getInt("upscaledWidth") else null,
                    upscaledHeight = if (obj.has("upscaledHeight") && upPath != null) obj.getInt("upscaledHeight") else null,
                    tileCount = obj.optInt("tileCount", 0),
                    baseFilePath = basePath,
                    upscaledFilePath = upPath,
                    createdAtMs = obj.optLong("createdAtMs", file.lastModified())
                )
            }.getOrNull()
        }.sortedByDescending { it.createdAtMs }
    }

    fun deleteCreation(item: SavedCreation) {
        File(item.baseFilePath).delete()
        item.upscaledFilePath?.let { File(it).delete() }
        File(galleryDir, "${item.id}.json").delete()
    }

    fun loadBitmap(path: String): Bitmap? = runCatching {
        BitmapFactory.decodeFile(path)
    }.getOrNull()

    fun exportToPhotos(bitmap: Bitmap, suffix: String = "moss"): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "MossTile_${suffix}_${stamp}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MossTileStudio")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }

    fun createShareUri(bitmap: Bitmap): Uri {
        val shareDir = File(context.cacheDir, "share").apply { if (!exists()) mkdirs() }
        val file = File(shareDir, "mosstile_share_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
