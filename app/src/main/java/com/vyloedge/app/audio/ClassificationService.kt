package com.vyloedge.app.audio

import android.content.Context
import android.util.Log
import com.vyloedge.app.ml.EdgeImpulseClassifier
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Background service for continuous audio classification
 * 
 * Captures audio, runs Edge Impulse inference, and emits results
 */
class ClassificationService(private val context: Context) {
    
    companion object {
        private const val TAG = "ClassificationService"
        private const val CONFIDENCE_THRESHOLD = 0.25f  // 25% minimum confidence (lowered for ambient sounds)
        private const val CLASSIFICATION_INTERVAL_MS = 1000L  // Classify every 1 second
    }
    
    private val audioCaptureManager = AudioCaptureManager(context)
    private val classifier = EdgeImpulseClassifier()
    
    private var classificationJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    private val _lastResult = MutableStateFlow<ClassificationResult?>(null)
    val lastResult: StateFlow<ClassificationResult?> = _lastResult.asStateFlow()
    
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
     * @param onResult Callback for classification results
     */
    fun start(onResult: (String, Float) -> Unit) {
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
                    // Capture audio buffer
                    val audioData = audioCaptureManager.captureBuffer(sampleCount)
                    
                    if (audioData == null) {
                        Log.e(TAG, "Failed to capture audio")
                        delay(CLASSIFICATION_INTERVAL_MS)
                        continue
                    }
                    
                    // Run classification
                    val results = classifier.classify(audioData)
                    
                    if (results.isNotEmpty()) {
                        val topResult = results.first()  // Already sorted by confidence
                        
                        // Log all results
                        Log.d(TAG, "Classification results:")
                        results.take(3).forEach { result ->
                            Log.d(TAG, "  ${result.label}: ${(result.score * 100).toInt()}%")
                        }
                        
                        // Emit result if confidence is above threshold
                        if (topResult.score >= CONFIDENCE_THRESHOLD) {
                            _lastResult.value = ClassificationResult(
                                label = topResult.label,
                                confidence = topResult.score,
                                timestamp = System.currentTimeMillis()
                            )
                            
                            // Callback on main thread
                            withContext(Dispatchers.Main) {
                                onResult(topResult.label, topResult.score)
                            }
                            
                            Log.i(TAG, "🔊 Detected: ${topResult.label} (${(topResult.score * 100).toInt()}%)")
                        } else {
                            Log.d(TAG, "Below threshold: ${topResult.label} (${(topResult.score * 100).toInt()}%)")
                        }
                    }
                    
                    // Small delay between classifications
                    delay(CLASSIFICATION_INTERVAL_MS)
                    
                } catch (e: CancellationException) {
                    // Job was cancelled, exit gracefully
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "Error during classification", e)
                    delay(CLASSIFICATION_INTERVAL_MS)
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
}

/**
 * Classification result data class
 */
data class ClassificationResult(
    val label: String,
    val confidence: Float,
    val timestamp: Long
)
