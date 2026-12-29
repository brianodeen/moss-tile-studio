package com.mosstile.studio.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.mosstile.studio.engine.MossModelPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class DownloadProgress(
    val artifactId: String,
    val label: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSec: Long
) {
    val fraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

class ModelRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("moss_model_prefs", Context.MODE_PRIVATE)
    val modelsDir: File = DeviceDiagnostics.getModelsDir(context)

    fun getPath(slot: ModelSlot): String {
        val saved = prefs.getString(slot.name, "").orEmpty()
        if (saved.isNotBlank() && File(saved).exists()) {
            return saved
        }
        return ""
    }

    fun setPath(slot: ModelSlot, path: String) {
        prefs.edit().putString(slot.name, path).apply()
    }

    fun clearSlot(slot: ModelSlot) {
        prefs.edit().remove(slot.name).apply()
    }

    fun getLoraMultiplier(): Float = prefs.getFloat("LORA_MULTIPLIER", 1.0f)

    fun setLoraMultiplier(value: Float) {
        prefs.edit().putFloat("LORA_MULTIPLIER", value).apply()
    }

    fun getModelPaths(): MossModelPaths = MossModelPaths(
        diffusionModelPath = getPath(ModelSlot.DIFFUSION),
        textEncoderPath = getPath(ModelSlot.TEXT_ENCODER),
        vaePath = getPath(ModelSlot.VAE),
        tokenizerPath = getPath(ModelSlot.TOKENIZER),
        loraPath = getPath(ModelSlot.LORA),
        loraMultiplier = getLoraMultiplier()
    )

    fun isArtifactDownloaded(artifact: ModelArtifact): Boolean {
        val f = File(modelsDir, artifact.fileName)
        return f.exists() && f.length() > 1024L
    }

    fun selectIfDownloaded(artifact: ModelArtifact): Boolean {
        val f = File(modelsDir, artifact.fileName)
        if (f.exists() && f.length() > 1024L) {
            setPath(artifact.slot, f.absolutePath)
            return true
        }
        return false
    }

    /**
     * Resumable HTTP Range download for large MOSS-Image / Qwen3.5 GGUF weights.
     */
    suspend fun downloadArtifact(
        artifact: ModelArtifact,
        onProgress: (DownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val finalFile = File(modelsDir, artifact.fileName)
        if (finalFile.exists() && finalFile.length() >= (artifact.approxSizeBytes * 0.98).toLong()) {
            setPath(artifact.slot, finalFile.absolutePath)
            onProgress(
                DownloadProgress(
                    artifactId = artifact.id,
                    label = artifact.displayName,
                    downloadedBytes = finalFile.length(),
                    totalBytes = finalFile.length(),
                    bytesPerSec = 0L
                )
            )
            return@withContext finalFile
        }

        val partFile = File(modelsDir, "${artifact.fileName}.part")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        var currentUrl = artifact.downloadUrl
        var connection: HttpURLConnection? = null
        try {
            // Follow redirects manually so Range header is preserved across Hugging Face CDN hops.
            var redirects = 0
            while (redirects < 6) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "MossTileStudio-Android/1.0")
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                }
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IOException("Redirect without Location header")
                    conn.disconnect()
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    redirects++
                } else {
                    connection = conn
                    break
                }
            }

            val conn = connection ?: throw IOException("Too many redirects downloading ${artifact.fileName}")
            val code = conn.responseCode
            val append: Boolean
            val totalBytes: Long
            when (code) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    append = true
                    val contentLen = conn.contentLengthLong
                    totalBytes = if (contentLen > 0L) existingBytes + contentLen else artifact.approxSizeBytes
                }
                HttpURLConnection.HTTP_OK -> {
                    append = false
                    existingBytes = 0L
                    val contentLen = conn.contentLengthLong
                    totalBytes = if (contentLen > 0L) contentLen else artifact.approxSizeBytes
                }
                416 -> {
                    // Range already satisfied -> finalize part file.
                    if (partFile.exists()) {
                        if (finalFile.exists()) finalFile.delete()
                        partFile.renameTo(finalFile)
                        setPath(artifact.slot, finalFile.absolutePath)
                        return@withContext finalFile
                    }
                    throw IOException("HTTP 416 Range Not Satisfiable for ${artifact.fileName}")
                }
                else -> throw IOException("HTTP $code downloading ${artifact.displayName}")
            }

            conn.inputStream.use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var downloaded = existingBytes
                    var lastEmitMs = System.currentTimeMillis()
                    var lastEmitBytes = downloaded

                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 300L) {
                            val dt = (now - lastEmitMs).coerceAtLeast(1L)
                            val speed = ((downloaded - lastEmitBytes) * 1000L) / dt
                            onProgress(
                                DownloadProgress(
                                    artifactId = artifact.id,
                                    label = artifact.displayName,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    bytesPerSec = speed
                                )
                            )
                            lastEmitMs = now
                            lastEmitBytes = downloaded
                        }
                    }
                    output.flush()
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                throw IOException("Failed finalizing ${finalFile.name}")
            }
            setPath(artifact.slot, finalFile.absolutePath)
            onProgress(
                DownloadProgress(
                    artifactId = artifact.id,
                    label = artifact.displayName,
                    downloadedBytes = finalFile.length(),
                    totalBytes = finalFile.length(),
                    bytesPerSec = 0L
                )
            )
            finalFile
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Imports a model file selected via Android Storage Access Framework (SAF)
     * into app-private external storage so native C++ fopen/mmap can read it directly.
     */
    suspend fun importFromUri(
        slot: ModelSlot,
        uri: Uri,
        onProgress: (DownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromSingleUri(context, uri)
        val rawName = doc?.name?.takeIf { it.isNotBlank() } ?: "${slot.name.lowercase()}.bin"
        val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val total = doc?.length()?.takeIf { it > 0L } ?: 0L
        val dst = File(modelsDir, safeName)
        val tmp = File(modelsDir, "$safeName.import")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(128 * 1024)
                var copied = 0L
                var lastEmit = System.currentTimeMillis()
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n == -1) break
                    output.write(buf, 0, n)
                    copied += n
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= 250L) {
                        onProgress(
                            DownloadProgress(
                                artifactId = slot.name,
                                label = "Importing $safeName",
                                downloadedBytes = copied,
                                totalBytes = total,
                                bytesPerSec = 0L
                            )
                        )
                        lastEmit = now
                    }
                }
                output.flush()
            }
        } ?: throw IOException("Unable to open selected file")

        if (dst.exists()) dst.delete()
        if (!tmp.renameTo(dst)) throw IOException("Failed saving imported file")
        setPath(slot, dst.absolutePath)
        dst
    }
}
