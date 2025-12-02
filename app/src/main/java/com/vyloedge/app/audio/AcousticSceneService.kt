package com.vyloedge.app.audio

import android.content.Context
import android.util.Log
import com.vyloedge.app.VyloEdgeApplication
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.ml.EdgeImpulseAcousticClassifier
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Service for periodic acoustic scene classification
 * 
 * Captures ambient audio every N seconds and classifies the acoustic scene
 * to provide environmental context to the LLM.
 * 
 * Scenes: cafe, car, indoor, street, transit
 */
class AcousticSceneService(
    private val context: Context,
    private val audioCaptureManager: AudioCaptureManager
) {
    companion object {
        private const val TAG = "AcousticSceneService"
        
        // Classification interval (30 seconds between classifications)
        private const val CLASSIFICATION_INTERVAL_MS = 30_000L
        
        // Audio capture duration (3 seconds for model input)
        private const val CAPTURE_DURATION_MS = 3_000L
        
        // Minimum confidence to report a scene
        private const val MIN_CONFIDENCE = 0.5f
    }
    
    private val classifier = EdgeImpulseAcousticClassifier()
    private var classificationJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    // Performance monitoring
    private val performanceMonitor: PerformanceMonitor? = try {
        (context.applicationContext as? VyloEdgeApplication)?.performanceMonitor
    } catch (e: Exception) {
        null
    }
    
    // Current detected scene
    private val _currentScene = MutableStateFlow<SceneState>(SceneState.Unknown)
    val currentScene: StateFlow<SceneState> = _currentScene.asStateFlow()
    
    // Service running state
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    /**
     * Acoustic scene state
     */
    sealed class SceneState {
        object Unknown : SceneState()
        object Detecting : SceneState()
        data class Detected(
            val scene: String,
            val confidence: Float,
            val timestamp: Long = System.currentTimeMillis()
        ) : SceneState() {
            val confidencePercent: Int get() = (confidence * 100).toInt()
        }
        data class Error(val message: String) : SceneState()
    }
    
    /**
     * Start periodic acoustic scene classification
     */
    fun start() {
        if (_isRunning.value) {
            Log.w(TAG, "Service already running")
            return
        }
        
        // Check if classifier is available
        if (!EdgeImpulseAcousticClassifier.isAvailable()) {
            val error = EdgeImpulseAcousticClassifier.getLoadError() ?: "Unknown error"
            Log.e(TAG, "❌ Cannot start: classifier not available. Error: $error")
            _currentScene.value = SceneState.Error("Classifier not available: $error")
            return
        }
        
        Log.i(TAG, "🏠 Starting acoustic scene service")
        _isRunning.value = true
        
        classificationJob = scope.launch {
            // Initial delay to let app settle
            delay(5_000L)
            
            while (isActive) {
                try {
                    classifyCurrentScene()
                } catch (e: Exception) {
                    Log.e(TAG, "Classification error: ${e.message}", e)
                    _currentScene.value = SceneState.Error(e.message ?: "Unknown error")
                }
                
                delay(CLASSIFICATION_INTERVAL_MS)
            }
        }
    }
    
    /**
     * Stop periodic classification
     */
    fun stop() {
        Log.i(TAG, "🛑 Stopping acoustic scene service")
        classificationJob?.cancel()
        classificationJob = null
        _isRunning.value = false
        _currentScene.value = SceneState.Unknown
        // Clear latency from dashboard when stopped
        performanceMonitor?.clearModelLatency("Acoustic Scene")
    }
    
    /**
     * Perform a single classification (can be called manually)
     */
    suspend fun classifyOnce(): SceneState {
        return classifyCurrentScene()
    }
    
    /**
     * Internal classification logic
     */
    private suspend fun classifyCurrentScene(): SceneState = withContext(Dispatchers.IO) {
        _currentScene.value = SceneState.Detecting
        
        // Check permission
        if (!audioCaptureManager.hasPermission()) {
            val error = SceneState.Error("Microphone permission required")
            _currentScene.value = error
            return@withContext error
        }
        
        try {
            // Capture 3 seconds of audio
            val audioData = captureAudioForClassification()
            if (audioData == null) {
                val error = SceneState.Error("Failed to capture audio")
                _currentScene.value = error
                return@withContext error
            }
            
            Log.d(TAG, "Captured ${audioData.size} samples for classification")
            
            // Run classification with timing
            val startTime = System.currentTimeMillis()
            val result = classifier.getTopSceneWithThreshold(audioData, MIN_CONFIDENCE)
            val inferenceTime = System.currentTimeMillis() - startTime
            
            // Record latency for performance monitoring
            performanceMonitor?.recordLatency("Acoustic Scene", inferenceTime.toFloat())
            
            val state = if (result != null) {
                SceneState.Detected(
                    scene = result.scene,
                    confidence = result.confidence
                )
            } else {
                // Below threshold or no result
                val allResults = classifier.classify(audioData)
                if (allResults.isNotEmpty()) {
                    val top = allResults.first()
                    Log.d(TAG, "Scene below threshold: ${top.scene} (${top.confidencePercent}%)")
                    SceneState.Detected(
                        scene = top.scene,
                        confidence = top.confidence
                    )
                } else {
                    SceneState.Unknown
                }
            }
            
            _currentScene.value = state
            
            if (state is SceneState.Detected) {
                Log.i(TAG, "🏠 Detected scene: ${state.scene} (${state.confidencePercent}%)")
            }
            
            state
        } catch (e: Exception) {
            Log.e(TAG, "Classification failed: ${e.message}", e)
            val error = SceneState.Error(e.message ?: "Classification failed")
            _currentScene.value = error
            error
        }
    }
    
    /**
     * Capture audio samples for classification
     * Returns 48000 samples (3 seconds @ 16kHz)
     */
    private suspend fun captureAudioForClassification(): FloatArray? = withContext(Dispatchers.IO) {
        val requiredSamples = classifier.requiredSampleCount
        Log.d(TAG, "Capturing $requiredSamples samples (${CAPTURE_DURATION_MS}ms)")
        
        try {
            // Initialize audio capture
            if (!audioCaptureManager.initialize()) {
                Log.e(TAG, "Failed to initialize audio capture")
                return@withContext null
            }
            
            // Start recording
            audioCaptureManager.startRecording()
            
            // Wait for capture duration
            delay(CAPTURE_DURATION_MS)
            
            // Capture the required samples
            val audioData = audioCaptureManager.captureAudioSamples(requiredSamples)
            
            // Stop recording
            audioCaptureManager.stopRecording()
            
            if (audioData == null || audioData.size < requiredSamples) {
                Log.e(TAG, "Insufficient audio data: ${audioData?.size ?: 0} / $requiredSamples")
                return@withContext null
            }
            
            audioData
        } catch (e: Exception) {
            Log.e(TAG, "Audio capture error: ${e.message}", e)
            try {
                audioCaptureManager.stopRecording()
            } catch (stopError: Exception) {
                Log.w(TAG, "Error stopping recording: ${stopError.message}")
            }
            null
        }
    }
    
    /**
     * Get human-readable scene description
     */
    fun getSceneDescription(scene: String): String {
        return when (scene.lowercase()) {
            "indoor" -> "Indoor environment (home/office)"
            "car" -> "Inside a vehicle"
            "cafe" -> "Cafe or restaurant"
            "street" -> "Outdoor urban area"
            "transit" -> "Public transportation"
            else -> "Unknown environment"
        }
    }
    
    /**
     * Cleanup resources
     */
    fun destroy() {
        stop()
        scope.cancel()
    }
}
