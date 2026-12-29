package com.mosstile.studio.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.mosstile.studio.engine.MossNativeBridge
import java.io.File

data class DeviceInfo(
    val deviceName: String,
    val totalRamGb: Double,
    val availableRamGb: Double,
    val freeStorageGb: Double,
    val cpuCores: Int,
    val recommendedThreads: Int,
    val recommendedMaxRamGb: Int,
    val nativeLoaded: Boolean,
    val nativeBackends: String
)

object DeviceDiagnostics {
    fun inspect(context: Context): DeviceInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mem)

        val totalRamGb = mem.totalMem / (1024.0 * 1024.0 * 1024.0)
        val availRamGb = mem.availMem / (1024.0 * 1024.0 * 1024.0)

        val storageDir = context.getExternalFilesDir(null) ?: context.filesDir
        val stat = StatFs(storageDir.absolutePath)
        val freeStorageGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)

        val cores = if (MossNativeBridge.isLibraryLoaded) {
            runCatching { MossNativeBridge.nativeGetPhysicalCores() }
                .getOrDefault(Runtime.getRuntime().availableProcessors())
        } else {
            Runtime.getRuntime().availableProcessors()
        }.coerceAtLeast(1)

        val recThreads = (cores / 2).coerceIn(2, 6)
        val recMaxRam = (totalRamGb * 0.55).toInt().coerceIn(3, 12)

        val backends = if (MossNativeBridge.isLibraryLoaded) {
            runCatching { MossNativeBridge.nativeListDevices().trim() }
                .getOrDefault("CPU (ARM64 NEON)")
        } else {
            "Native library error: ${MossNativeBridge.loadError ?: "unknown"}"
        }

        return DeviceInfo(
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            totalRamGb = totalRamGb,
            availableRamGb = availRamGb,
            freeStorageGb = freeStorageGb,
            cpuCores = cores,
            recommendedThreads = recThreads,
            recommendedMaxRamGb = recMaxRam,
            nativeLoaded = MossNativeBridge.isLibraryLoaded,
            nativeBackends = backends
        )
    }

    fun getModelsDir(context: Context): File {
        val base = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        if (!base.exists()) base.mkdirs()
        return base
    }
}
