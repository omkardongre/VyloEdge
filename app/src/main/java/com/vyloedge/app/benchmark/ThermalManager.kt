package com.vyloedge.app.benchmark

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * Manages thermal state monitoring and adaptive inference throttling
 * 
 * Adjusts inference frequency based on device thermal status to prevent
 * overheating during continuous ML inference.
 */
class ThermalManager(context: Context) {
    
    companion object {
        private const val TAG = "ThermalManager"
    }
    
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    
    /**
     * Inference mode based on thermal state
     */
    enum class InferenceMode {
        FULL,      // All models at full speed (1s interval)
        REDUCED,   // Slower inference rate (2s interval)
        MINIMAL,   // Only critical sounds (5s interval)
        PAUSED     // Stop non-critical inference
    }
    
    /**
     * Thermal state representation
     */
    enum class ThermalState {
        NOMINAL,   // Device is cool
        FAIR,      // Slightly warm
        SERIOUS,   // Hot, should throttle
        CRITICAL   // Very hot, pause inference
    }
    
    /**
     * Get current thermal state
     */
    fun getThermalState(): ThermalState {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE,
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalState.NOMINAL
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalState.FAIR
                PowerManager.THERMAL_STATUS_SEVERE -> ThermalState.SERIOUS
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalState.CRITICAL
                else -> ThermalState.NOMINAL
            }
        }
        return ThermalState.NOMINAL
    }
    
    /**
     * Get recommended inference mode based on thermal state
     */
    fun getInferenceMode(): InferenceMode {
        return when (getThermalState()) {
            ThermalState.NOMINAL -> InferenceMode.FULL
            ThermalState.FAIR -> InferenceMode.REDUCED
            ThermalState.SERIOUS -> InferenceMode.MINIMAL
            ThermalState.CRITICAL -> InferenceMode.PAUSED
        }
    }
    
    /**
     * Get recommended interval between inferences in milliseconds
     */
    fun getRecommendedIntervalMs(): Long {
        return when (getInferenceMode()) {
            InferenceMode.FULL -> 1000L
            InferenceMode.REDUCED -> 2000L
            InferenceMode.MINIMAL -> 5000L
            InferenceMode.PAUSED -> Long.MAX_VALUE
        }
    }
    
    /**
     * Get recommended number of threads for inference
     */
    fun getRecommendedThreadCount(): Int {
        return when (getInferenceMode()) {
            InferenceMode.FULL -> 4
            InferenceMode.REDUCED -> 3
            InferenceMode.MINIMAL -> 2
            InferenceMode.PAUSED -> 1
        }
    }
    
    /**
     * Get recommended max tokens for LLM inference
     */
    fun getRecommendedLLMMaxTokens(): Int {
        return when (getInferenceMode()) {
            InferenceMode.FULL -> 1024
            InferenceMode.REDUCED -> 512
            InferenceMode.MINIMAL -> 256
            InferenceMode.PAUSED -> 0
        }
    }
    
    /**
     * Check if inference should run
     */
    fun shouldRunInference(): Boolean {
        val mode = getInferenceMode()
        val shouldRun = mode != InferenceMode.PAUSED
        
        if (!shouldRun) {
            Log.w(TAG, "Inference paused due to thermal state: ${getThermalState()}")
        }
        
        return shouldRun
    }
    
    /**
     * Check if only critical sounds should be processed
     */
    fun shouldProcessOnlyCritical(): Boolean {
        return getInferenceMode() == InferenceMode.MINIMAL
    }
    
    /**
     * Get thermal state as user-friendly string
     */
    fun getThermalStateDescription(): String {
        return when (getThermalState()) {
            ThermalState.NOMINAL -> "Cool"
            ThermalState.FAIR -> "Warm"
            ThermalState.SERIOUS -> "Hot"
            ThermalState.CRITICAL -> "Critical"
        }
    }
}
