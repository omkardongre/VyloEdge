package com.vyloedge.app.sensors

import android.content.Context
import android.util.Log
import com.vyloedge.app.VyloEdgeApplication
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.ml.EdgeImpulseGestureClassifier
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Service for continuous gesture recognition
 * 
 * Detects intentional gestures like wave, shake, tap, swipe
 * Uses shorter windows than activity recognition for responsive detection
 */
class GestureRecognitionService(private val context: Context) {
    
    companion object {
        private const val TAG = "GestureRecognition"
        private const val CONFIDENCE_THRESHOLD = 0.60f  // 60% minimum confidence
        private const val DETECTION_INTERVAL_MS = 500L  // Check every 500ms for responsiveness
        private const val COOLDOWN_MS = 1500L  // Cooldown between gesture detections
    }
    
    private val imuManager = IMUSensorManager(context)
    private val classifier = EdgeImpulseGestureClassifier()
    
    // Performance monitoring
    private val performanceMonitor: PerformanceMonitor? = try {
        (context.applicationContext as? VyloEdgeApplication)?.performanceMonitor
    } catch (e: Exception) {
        null
    }
    
    private var recognitionJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    private val _currentGesture = MutableStateFlow<GestureRecognitionResult?>(null)
    val currentGesture: StateFlow<GestureRecognitionResult?> = _currentGesture.asStateFlow()
    
    private var lastGestureTime = 0L
    private var lastDetectedGesture: String? = null
    
    /**
     * Initialize the service
     */
    fun initialize(): Boolean {
        return imuManager.initialize()
    }
    
    /**
     * Start continuous gesture recognition
     * 
     * @param onGestureDetected Callback when a gesture is detected (not idle)
     */
    fun start(onGestureDetected: (String, Float) -> Unit) {
        if (_isRunning.value) {
            Log.w(TAG, "Gesture recognition already running")
            return
        }
        
        if (!imuManager.initialize()) {
            Log.e(TAG, "Failed to initialize IMU sensors")
            return
        }
        
        _isRunning.value = true
        imuManager.startRecording()
        
        recognitionJob = scope.launch {
            Log.i(TAG, "Starting continuous gesture recognition")
            
            while (isActive && _isRunning.value) {
                try {
                    // Short interval for responsive gesture detection
                    delay(DETECTION_INTERVAL_MS)
                    
                    // Get IMU window for gesture (shorter than activity)
                    val imuWindow = imuManager.getGestureWindow()
                    
                    if (imuWindow == null) {
                        Log.d(TAG, "Not enough IMU data yet, waiting...")
                        continue
                    }
                    
                    // Run classification with timing
                    val startTime = System.currentTimeMillis()
                    val results = classifier.classify(imuWindow.features)
                    val inferenceTime = System.currentTimeMillis() - startTime
                    
                    // Record latency for performance monitoring
                    performanceMonitor?.recordLatency("Gesture", inferenceTime.toFloat())
                    
                    if (results.isNotEmpty()) {
                        val topResult = results.first()
                        
                        // Only process non-idle gestures above threshold
                        if (topResult.gesture != "idle" && 
                            topResult.confidence >= CONFIDENCE_THRESHOLD) {
                            
                            val currentTime = System.currentTimeMillis()
                            
                            // Check cooldown to prevent repeated detections
                            if (currentTime - lastGestureTime > COOLDOWN_MS ||
                                topResult.gesture != lastDetectedGesture) {
                                
                                Log.i(TAG, "🖐️ Gesture detected: ${topResult.gesture} " +
                                    "(${(topResult.confidence * 100).toInt()}%)")
                                
                                lastGestureTime = currentTime
                                lastDetectedGesture = topResult.gesture
                                
                                _currentGesture.value = GestureRecognitionResult(
                                    gesture = topResult.gesture,
                                    confidence = topResult.confidence,
                                    timestamp = currentTime
                                )
                                
                                // Callback on main thread
                                withContext(Dispatchers.Main) {
                                    onGestureDetected(topResult.gesture, topResult.confidence)
                                }
                            }
                        }
                    }
                    
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error in gesture recognition loop", e)
                }
            }
        }
    }
    
    /**
     * Stop gesture recognition
     */
    fun stop() {
        Log.i(TAG, "Stopping gesture recognition")
        _isRunning.value = false
        recognitionJob?.cancel()
        recognitionJob = null
        imuManager.stopRecording()
        _currentGesture.value = null
        lastDetectedGesture = null
        // Clear latency from dashboard when stopped
        performanceMonitor?.clearModelLatency("Gesture")
    }
    
    /**
     * Clean up resources
     */
    fun release() {
        stop()
        scope.cancel()
    }
}

/**
 * Result of gesture recognition
 */
data class GestureRecognitionResult(
    val gesture: String,
    val confidence: Float,
    val timestamp: Long
)
