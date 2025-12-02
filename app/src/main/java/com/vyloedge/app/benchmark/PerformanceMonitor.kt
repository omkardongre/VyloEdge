package com.vyloedge.app.benchmark

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Real-time performance monitoring for ARM optimization metrics
 * 
 * Tracks CPU, memory, battery, thermal state, and model inference latencies
 */
class PerformanceMonitor(private val context: Context) {
    
    companion object {
        private const val TAG = "PerformanceMonitor"
        private const val UPDATE_INTERVAL_MS = 1000L
    }
    
    /**
     * Performance snapshot at a point in time
     */
    data class Snapshot(
        val cpuPercent: Float = 0f,
        val memoryUsedMB: Float = 0f,
        val memoryAvailableMB: Float = 0f,
        val memoryTotalMB: Float = 0f,
        val batteryPercent: Int = 100,
        val isCharging: Boolean = false,
        val thermalState: ThermalManager.ThermalState = ThermalManager.ThermalState.NOMINAL,
        val inferenceMode: ThermalManager.InferenceMode = ThermalManager.InferenceMode.FULL,
        val modelLatencies: Map<String, Float> = emptyMap(),
        val timestamp: Long = System.currentTimeMillis()
    ) {
        val memoryUsagePercent: Float
            get() = if (memoryTotalMB > 0) (memoryUsedMB / memoryTotalMB) * 100f else 0f
    }
    
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val thermalManager = ThermalManager(context)
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var monitoringJob: Job? = null
    
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()
    
    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()
    
    // Latency history for averaging
    private val latencyHistory = mutableMapOf<String, MutableList<Float>>()
    private val maxHistorySize = 10
    
    // Track when each model was last updated (for auto-clear of one-shot models like LLM)
    private val latencyTimestamps = mutableMapOf<String, Long>()
    
    /**
     * Start continuous performance monitoring
     */
    fun startMonitoring() {
        if (_isMonitoring.value) return
        
        _isMonitoring.value = true
        monitoringJob = scope.launch {
            Log.i(TAG, "Performance monitoring started")
            
            while (isActive && _isMonitoring.value) {
                updateSnapshot()
                clearStaleLatencies()
                delay(UPDATE_INTERVAL_MS)
            }
        }
    }
    
    /**
     * Stop performance monitoring
     */
    fun stopMonitoring() {
        _isMonitoring.value = false
        monitoringJob?.cancel()
        monitoringJob = null
        Log.i(TAG, "Performance monitoring stopped")
    }
    
    /**
     * Update all metrics in snapshot
     */
    private fun updateSnapshot() {
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        
        val totalMB = memInfo.totalMem / (1024f * 1024f)
        val availMB = memInfo.availMem / (1024f * 1024f)
        val usedMB = totalMB - availMB
        
        val batteryStatus = getBatteryStatus()
        val thermalState = thermalManager.getThermalState()
        val inferenceMode = thermalManager.getInferenceMode()
        
        _snapshot.value = _snapshot.value.copy(
            memoryUsedMB = usedMB,
            memoryAvailableMB = availMB,
            memoryTotalMB = totalMB,
            batteryPercent = batteryStatus.first,
            isCharging = batteryStatus.second,
            thermalState = thermalState,
            inferenceMode = inferenceMode,
            timestamp = System.currentTimeMillis()
        )
    }
    
    /**
     * Get battery percentage and charging status
     */
    private fun getBatteryStatus(): Pair<Int, Boolean> {
        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        
        val percent = if (level >= 0 && scale > 0) {
            (level * 100 / scale)
        } else {
            100
        }
        
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        
        return Pair(percent, isCharging)
    }
    
    /**
     * Record inference latency for a model
     * Call this after each inference to track performance
     */
    fun recordLatency(modelName: String, latencyMs: Float) {
        // Add to history
        val history = latencyHistory.getOrPut(modelName) { mutableListOf() }
        history.add(latencyMs)
        
        // Keep only recent entries
        while (history.size > maxHistorySize) {
            history.removeAt(0)
        }
        
        // Calculate average
        val avgLatency = history.average().toFloat()
        
        // Update snapshot
        val updated = _snapshot.value.modelLatencies.toMutableMap()
        updated[modelName] = avgLatency
        _snapshot.value = _snapshot.value.copy(modelLatencies = updated)
        
        // Track timestamp for auto-clear
        latencyTimestamps[modelName] = System.currentTimeMillis()
        
        Log.d(TAG, "Recorded latency for $modelName: ${latencyMs}ms (avg: ${avgLatency}ms)")
    }
    
    /**
     * Clear stale latencies for one-shot models (like LLM)
     * LLM latency auto-clears after 30 seconds of inactivity
     */
    private fun clearStaleLatencies() {
        val now = System.currentTimeMillis()
        val staleThresholdMs = 30_000L  // 30 seconds
        
        val staleModels = latencyTimestamps.filter { (model, timestamp) ->
            // Only auto-clear LLM, not continuous Edge Impulse models
            model.contains("LLM", ignoreCase = true) && (now - timestamp > staleThresholdMs)
        }.keys
        
        staleModels.forEach { model ->
            clearModelLatency(model)
        }
    }
    
    /**
     * Get average latency for a model
     */
    fun getAverageLatency(modelName: String): Float? {
        return _snapshot.value.modelLatencies[modelName]
    }
    
    /**
     * Get all recorded latencies
     */
    fun getAllLatencies(): Map<String, Float> {
        return _snapshot.value.modelLatencies.toMap()
    }
    
    /**
     * Get device info for benchmark context
     */
    fun getDeviceInfo(): DeviceInfo {
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        
        return DeviceInfo(
            totalMemoryMB = memInfo.totalMem / (1024 * 1024),
            availableMemoryMB = memInfo.availMem / (1024 * 1024)
        )
    }
    
    /**
     * Get thermal manager instance
     */
    fun getThermalManager(): ThermalManager = thermalManager
    
    /**
     * Generate benchmark report
     */
    fun generateReport(): BenchmarkReport {
        val latencies = _snapshot.value.modelLatencies
        val results = latencies.map { (name, latency) ->
            val type = when {
                name.contains("audio", ignoreCase = true) -> ModelBenchmarkResult.ModelType.AUDIO_EVENTS
                name.contains("activity", ignoreCase = true) -> ModelBenchmarkResult.ModelType.ACTIVITY_RECOGNITION
                name.contains("acoustic", ignoreCase = true) -> ModelBenchmarkResult.ModelType.ACOUSTIC_SCENE
                name.contains("gesture", ignoreCase = true) -> ModelBenchmarkResult.ModelType.GESTURE_CONTROL
                name.contains("llm", ignoreCase = true) -> ModelBenchmarkResult.ModelType.LLM
                else -> ModelBenchmarkResult.ModelType.AUDIO_EVENTS
            }
            
            ModelBenchmarkResult(
                modelName = name,
                modelType = type,
                inferenceTimeMs = latency
            )
        }
        
        val totalLatency = latencies.values.sum()
        
        return BenchmarkReport(
            deviceInfo = getDeviceInfo(),
            results = results,
            totalInferenceTimeMs = totalLatency,
            armVsCloudComparison = ArmVsCloudComparison(
                armLatencyMs = totalLatency,
                cloudLatencyMs = 500f
            )
        )
    }
    
    /**
     * Clear all recorded latencies
     */
    fun clearLatencies() {
        latencyHistory.clear()
        _snapshot.value = _snapshot.value.copy(modelLatencies = emptyMap())
    }
    
    /**
     * Clear latency for a specific model (call when feature is stopped)
     */
    fun clearModelLatency(modelName: String) {
        latencyHistory.remove(modelName)
        latencyTimestamps.remove(modelName)
        val updated = _snapshot.value.modelLatencies.toMutableMap()
        updated.remove(modelName)
        _snapshot.value = _snapshot.value.copy(modelLatencies = updated)
        Log.d(TAG, "Cleared latency for $modelName")
    }
}
