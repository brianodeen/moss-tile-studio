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
        // Base RAM cap on currently available RAM so Android's LMK doesn't SIGKILL the process.
        val recMaxRam = (availRamGb * 0.65).toInt().coerceIn(2, 6)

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

    fun getAvailableRamMb(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mem)
        return mem.availMem / (1024L * 1024L)
    }

    fun getModelsDir(context: Context): File {
        val base = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        if (!base.exists()) base.mkdirs()
        return base
    }
}

/**
 * Persists a lightweight 1-second diagnostic breadcrumb to disk while generating.
 * If Android's Low Memory Killer (lmkd) SIGKILLs the process mid-run, the next app launch
 * reads this file and shows the exact stage, peak RAM, and final engine logs.
 */
class RunBreadcrumbStore(context: Context) {
    private val file = File(context.filesDir, "last_run_diag.txt")

    fun writeRunningSnapshot(
        stage: String,
        elapsedSec: Long,
        appRssMb: Long,
        peakRssMb: Long,
        freeRamMb: Long,
        opsPerSec: Long,
        recentLogs: List<String>
    ) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("STATUS=RUNNING")
            sb.appendLine("Stage: $stage")
            sb.appendLine("Elapsed: ${elapsedSec}s | Ops/s: $opsPerSec")
            sb.appendLine("App RAM (VmRSS): ${appRssMb} MB (Peak: ${peakRssMb} MB) | Phone Free RAM: ${freeRamMb} MB")
            if (recentLogs.isNotEmpty()) {
                sb.appendLine("--- Last Engine Logs ---")
                recentLogs.takeLast(8).forEach { sb.appendLine(it) }
            }
            file.writeText(sb.toString())
        }
    }

    fun markCleanExit() {
        runCatching {
            if (file.exists()) {
                file.writeText("STATUS=CLEAN\n")
            }
        }
    }

    fun readInterruptedReport(): String? {
        return runCatching {
            if (!file.exists()) return null
            val text = file.readText().trim()
            if (text.startsWith("STATUS=RUNNING")) {
                text.removePrefix("STATUS=RUNNING").trim()
            } else {
                null
            }
        }.getOrNull()
    }

    fun clear() {
        runCatching { file.delete() }
    }
}
