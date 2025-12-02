package com.vyloedge.app.audio

import android.content.Context
import android.util.Log
import com.vyloedge.app.VyloEdgeApplication
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.benchmark.ThermalManager
import com.vyloedge.app.ml.EdgeImpulseClassifier
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Background service for continuous audio classification
 * 
 * Captures audio, runs Edge Impulse inference, and emits results.
 * Includes thermal-aware inference throttling and performance monitoring.
 */
class ClassificationService(private val context: Context) {
    
    companion object {
        private const val TAG = "ClassificationService"
        private const val CONFIDENCE_THRESHOLD = 0.70f  // 70% for most sounds
        private const val DEFAULT_INTERVAL_MS = 1500L  // Default classify interval
        private const val SOUND_CLEAR_AFTER_MS = 3000L  // Clear sound from UI after 3 seconds
        
        // Filter out sounds that cause too many false positives
        private val FILTERED_SOUNDS = setOf("cough")
    }
    
    private val audioCaptureManager = AudioCaptureManager(context)
    private val classifier = EdgeImpulseClassifier()
    
    // Performance monitoring
    private val performanceMonitor: PerformanceMonitor? = try {
        (context.applicationContext as? VyloEdgeApplication)?.performanceMonitor
    } catch (e: Exception) {
        Log.w(TAG, "PerformanceMonitor not available")
        null
    }
    
    private val thermalManager: ThermalManager? = performanceMonitor?.getThermalManager()
    
    private var classificationJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    private val _lastResult = MutableStateFlow<ClassificationResult?>(null)
    val lastResult: StateFlow<ClassificationResult?> = _lastResult.asStateFlow()
    
    private var lastDetectionTime = 0L
    
    /**
     * Initialize the service
     */
    fun initialize(): Boolean {
        return audioCaptureManager.initialize()
    }
    
    /**
     * Check if microphone permission is granted
     */
    fun hasPermission(): Boolean {
        return audioCaptureManager.hasPermission()
    }
    
    /**
     * Start continuous classification
     * 
     * @param onResult Callback for classification results (label, confidence)
     * @param onClear Callback when no sound detected for a while (to clear UI)
     */
    fun start(onResult: (String, Float) -> Unit, onClear: (() -> Unit)? = null) {
        if (_isRunning.value) {
            Log.w(TAG, "Classification already running")
            return
        }
        
        if (!audioCaptureManager.initialize()) {
            Log.e(TAG, "Failed to initialize audio capture")
            return
        }
        
        _isRunning.value = true
        
        classificationJob = scope.launch {
            val sampleCount = classifier.getSampleCount()
            Log.i(TAG, "Starting continuous classification (${sampleCount} samples)")
            
            while (isActive && _isRunning.value) {
                try {
                    // Check thermal state before inference
                    if (thermalManager?.shouldRunInference() == false) {
                        Log.w(TAG, "Inference paused due to thermal state")
                        delay(thermalManager.getRecommendedIntervalMs())
                        continue
                    }
                    
                    // Capture audio buffer
                    val audioData = audioCaptureManager.captureBuffer(sampleCount)
                    
                    if (audioData == null) {
                        Log.e(TAG, "Failed to capture audio")
                        delay(getClassificationInterval())
                        continue
                    }
                    
                    // Run classification with timing
                    val startTime = System.currentTimeMillis()
                    val results = classifier.classify(audioData)
                    val inferenceTime = System.currentTimeMillis() - startTime
                    
                    // Record latency for performance monitoring
                    performanceMonitor?.recordLatency("Audio Events", inferenceTime.toFloat())
                    
                    if (results.isNotEmpty()) {
                        val topResult = results.first()  // Already sorted by confidence
                        
                        // Log all results
                        Log.d(TAG, "Classification results:")
                        results.take(3).forEach { result ->
                            Log.d(TAG, "  ${result.label}: ${(result.score * 100).toInt()}%")
                        }
                        
                        // Emit result if confidence is above threshold
                        val labelLower = topResult.label.lowercase()
                        
                        // Skip filtered sounds (too many false positives)
                        if (labelLower in FILTERED_SOUNDS) {
                            Log.d(TAG, "Filtered sound: $labelLower")
                        } else if (topResult.score >= CONFIDENCE_THRESHOLD) {
                            val currentTime = System.currentTimeMillis()
                            lastDetectionTime = currentTime
                            _lastResult.value = ClassificationResult(
                                label = topResult.label,
                                confidence = topResult.score,
                                timestamp = lastDetectionTime,
                                inferenceTimeMs = inferenceTime
                            )
                            
                            // Callback on main thread
                            withContext(Dispatchers.Main) {
                                onResult(topResult.label, topResult.score)
                            }
                            
                            Log.i(TAG, "🔊 Detected: ${topResult.label} (${(topResult.score * 100).toInt()}%)")
                        } else {
                            // Check if we should clear stale detection
                            val timeSinceLastDetection = System.currentTimeMillis() - lastDetectionTime
                            if (lastDetectionTime > 0 && timeSinceLastDetection > SOUND_CLEAR_AFTER_MS) {
                                _lastResult.value = null
                                withContext(Dispatchers.Main) {
                                    onClear?.invoke()
                                }
                                Log.d(TAG, "Cleared stale sound detection")
                                lastDetectionTime = 0  // Reset to prevent repeated clears
                            }
                            Log.d(TAG, "Below threshold: ${topResult.label} (${(topResult.score * 100).toInt()}%)")
                        }
                    }
                    
                    // Thermal-aware delay between classifications
                    delay(getClassificationInterval())
                    
                } catch (e: CancellationException) {
                    // Job was cancelled, exit gracefully
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "Error during classification", e)
                    delay(getClassificationInterval())
                }
            }
            
            Log.i(TAG, "Classification loop ended")
        }
    }
    
    /**
     * Stop classification
     */
    fun stop() {
        Log.i(TAG, "Stopping classification service")
        _isRunning.value = false
        classificationJob?.cancel()
        classificationJob = null
        audioCaptureManager.stop()
        // Clear latency from dashboard when stopped
        performanceMonitor?.clearModelLatency("Audio Events")
    }
    
    /**
     * Release all resources
     */
    fun release() {
        stop()
        audioCaptureManager.release()
        scope.cancel()
        Log.i(TAG, "Released classification service resources")
    }
    
    /**
     * Get sample rate from classifier
     */
    fun getSampleRate(): Int = classifier.getFrequency()
    
    /**
     * Get audio classes
     */
    fun getLabels(): List<String> = classifier.getLabels()
    
    /**
     * Get classification interval based on thermal state
     */
    private fun getClassificationInterval(): Long {
        return thermalManager?.getRecommendedIntervalMs() ?: DEFAULT_INTERVAL_MS
    }
}

/**
 * Classification result data class
 */
data class ClassificationResult(
    val label: String,
    val confidence: Float,
    val timestamp: Long,
    val inferenceTimeMs: Long = 0
)
