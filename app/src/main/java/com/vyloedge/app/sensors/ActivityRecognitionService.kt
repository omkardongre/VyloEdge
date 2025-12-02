package com.vyloedge.app.sensors

import android.content.Context
import android.util.Log
import com.vyloedge.app.VyloEdgeApplication
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.ml.EdgeImpulseActivityClassifier
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Background service for continuous activity recognition
 * 
 * Manages IMU sensors and runs Edge Impulse classification
 */
class ActivityRecognitionService(private val context: Context) {
    
    companion object {
        private const val TAG = "ActivityRecognition"
        private const val CONFIDENCE_THRESHOLD = 0.50f  // 50% minimum confidence
        private const val CLASSIFICATION_INTERVAL_MS = 2000L  // Classify every 2 seconds
    }
    
    private val imuManager = IMUSensorManager(context)
    private val classifier = EdgeImpulseActivityClassifier()
    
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
    
    private val _currentActivity = MutableStateFlow<ActivityRecognitionResult?>(null)
    val currentActivity: StateFlow<ActivityRecognitionResult?> = _currentActivity.asStateFlow()
    
    /**
     * Initialize the service
     */
    fun initialize(): Boolean {
        return imuManager.initialize()
    }
    
    /**
     * Start continuous activity recognition
     * 
     * @param onActivityDetected Callback for activity changes
     */
    fun start(onActivityDetected: (String, Float) -> Unit) {
        if (_isRunning.value) {
            Log.w(TAG, "Activity recognition already running")
            return
        }
        
        if (!imuManager.initialize()) {
            Log.e(TAG, "Failed to initialize IMU sensors")
            return
        }
        
        _isRunning.value = true
        imuManager.startRecording()
        
        recognitionJob = scope.launch {
            Log.i(TAG, "Starting continuous activity recognition")
            
            while (isActive && _isRunning.value) {
                try {
                    // Wait for 2 seconds to collect data
                    delay(CLASSIFICATION_INTERVAL_MS)
                    
                    // Get IMU window
                    val imuWindow = imuManager.getSensorWindow()
                    
                    if (imuWindow == null) {
                        Log.d(TAG, "Not enough IMU data yet, waiting...")
                        continue
                    }
                    
                    // Run classification with timing
                    val startTime = System.currentTimeMillis()
                    val results = classifier.classify(imuWindow.features)
                    val inferenceTime = System.currentTimeMillis() - startTime
                    
                    // Record latency for performance monitoring
                    performanceMonitor?.recordLatency("Activity", inferenceTime.toFloat())
                    
                    if (results.isNotEmpty()) {
                        val topResult = results.first()
                        
                        Log.d(TAG, "Activity results:")
                        results.take(3).forEach { result ->
                            Log.d(TAG, "  ${result.activity}: ${(result.confidence * 100).toInt()}%")
                        }
                        
                        // Emit result if confidence is above threshold
                        if (topResult.confidence >= CONFIDENCE_THRESHOLD) {
                            _currentActivity.value = ActivityRecognitionResult(
                                activity = topResult.activity,
                                confidence = topResult.confidence,
                                timestamp = System.currentTimeMillis()
                            )
                            
                            // Callback on main thread
                            withContext(Dispatchers.Main) {
                                onActivityDetected(topResult.activity, topResult.confidence)
                            }
                            
                            Log.i(TAG, "🏃 Activity: ${topResult.activity} (${(topResult.confidence * 100).toInt()}%)")
                        } else {
                            Log.d(TAG, "Below threshold: ${topResult.activity} (${(topResult.confidence * 100).toInt()}%)")
                        }
                    }
                    
                } catch (e: CancellationException) {
                    // Job was cancelled, exit gracefully
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "Error during activity recognition", e)
                    delay(CLASSIFICATION_INTERVAL_MS)
                }
            }
            
            Log.i(TAG, "Activity recognition loop ended")
        }
    }
    
    /**
     * Stop activity recognition
     */
    fun stop() {
        Log.i(TAG, "Stopping activity recognition service")
        _isRunning.value = false
        recognitionJob?.cancel()
        recognitionJob = null
        imuManager.stopRecording()
        // Clear latency from dashboard when stopped
        performanceMonitor?.clearModelLatency("Activity")
    }
    
    /**
     * Release all resources
     */
    fun release() {
        stop()
        imuManager.release()
        scope.cancel()
        Log.i(TAG, "Released activity recognition service resources")
    }
}

/**
 * Activity recognition result data class
 */
data class ActivityRecognitionResult(
    val activity: String,
    val confidence: Float,
    val timestamp: Long
)
