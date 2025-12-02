package com.vyloedge.app.benchmark

import android.os.Build

/**
 * Benchmark result for a single model inference
 */
data class ModelBenchmarkResult(
    val modelName: String,
    val modelType: ModelType,
    val inferenceTimeMs: Float,
    val inferenceTimeStdDev: Float = 0f,
    val peakMemoryMB: Float = 0f,
    val modelSizeKB: Long = 0,
    val quantization: String = "INT8",
    val armOptimizations: List<String> = listOf("XNNPACK", "NEON SIMD"),
    val iterations: Int = 1
) {
    enum class ModelType {
        AUDIO_EVENTS,
        ACTIVITY_RECOGNITION,
        ACOUSTIC_SCENE,
        GESTURE_CONTROL,
        LLM,
        RAG_EMBEDDING
    }
    
    val inferenceTimeFormatted: String
        get() = "%.1f ms".format(inferenceTimeMs)
}

/**
 * Device information for benchmark context
 */
data class DeviceInfo(
    val manufacturer: String = Build.MANUFACTURER,
    val model: String = Build.MODEL,
    val sdkVersion: Int = Build.VERSION.SDK_INT,
    val cpuAbi: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
    val totalMemoryMB: Long = 0,
    val availableMemoryMB: Long = 0
) {
    val deviceName: String
        get() = "$manufacturer $model"
    
    val isArm64: Boolean
        get() = cpuAbi.contains("arm64") || cpuAbi.contains("aarch64")
}

/**
 * ARM vs Cloud comparison data
 */
data class ArmVsCloudComparison(
    val armLatencyMs: Float,
    val cloudLatencyMs: Float = 500f,
    val armPrivacy: Boolean = true,
    val cloudPrivacy: Boolean = false,
    val armOfflineCapable: Boolean = true,
    val cloudOfflineCapable: Boolean = false,
    val armCostPerOp: Float = 0f,
    val cloudCostPerOp: Float = 0.01f
) {
    val speedupFactor: Float
        get() = if (armLatencyMs > 0) cloudLatencyMs / armLatencyMs else 0f
    
    val speedupFormatted: String
        get() = "%.1fx faster".format(speedupFactor)
}

/**
 * Complete benchmark report
 */
data class BenchmarkReport(
    val deviceInfo: DeviceInfo,
    val timestamp: Long = System.currentTimeMillis(),
    val results: List<ModelBenchmarkResult> = emptyList(),
    val totalInferenceTimeMs: Float = 0f,
    val armVsCloudComparison: ArmVsCloudComparison? = null
) {
    val modelCount: Int
        get() = results.size
    
    fun getResultByType(type: ModelBenchmarkResult.ModelType): ModelBenchmarkResult? {
        return results.find { it.modelType == type }
    }
}
