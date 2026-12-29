package com.mosstile.studio.engine

interface NativeProgressListener {
    fun onNativeProgress(
        stage: String,
        detail: String,
        completed: Long,
        total: Long,
        stepSeconds: Float
    )
}

object MossNativeBridge {
    @Volatile
    var isLibraryLoaded: Boolean = false
        private set

    @Volatile
    var loadError: String? = null
        private set

    init {
        try {
            System.loadLibrary("mosstile_jni")
            isLibraryLoaded = true
        } catch (t: Throwable) {
            isLibraryLoaded = false
            loadError = t.message ?: t.javaClass.simpleName
        }
    }

    external fun nativeGetSystemInfo(): String
    external fun nativeListDevices(): String
    external fun nativeGetPhysicalCores(): Int
    external fun nativeGetComputeOpCount(): Long
    external fun nativeGetProcessRssMb(): Long
    external fun nativeGetRecentLogs(): Array<String>
    external fun nativeClearLogs()
    external fun nativeGetLastError(): String

    external fun nativeCreateContext(
        diffusionPath: String,
        llmPath: String,
        vaePath: String,
        tokenizerPath: String,
        nThreads: Int,
        maxRam: String,
        backend: String,
        enableMmap: Boolean,
        flashAttn: Boolean,
        lowRamMode: Boolean,
        conditioningCacheSize: Int
    ): Long

    external fun nativeUnloadModels(handlePtr: Long)
    external fun nativeDestroyContext(handlePtr: Long)
    external fun nativeCancel(handlePtr: Long)

    external fun nativeGenerateImage(
        handlePtr: Long,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        flowShift: Float,
        seed: Long,
        sampleMethod: String,
        scheduler: String,
        initArgb: IntArray?,
        initWidth: Int,
        initHeight: Int,
        strength: Float,
        vaeTiling: Boolean,
        loraPath: String,
        loraMultiplier: Float,
        progressListener: NativeProgressListener?
    ): IntArray?
}
