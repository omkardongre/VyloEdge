package com.vyloedge.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.camera.CameraManager
import com.vyloedge.app.vision.ObjectDetectionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for managing vision/camera features
 * Handles object detection and camera lifecycle
 */
class VisionViewModel(application: Application) : AndroidViewModel(application) {
    
    private val _detectedObjects = MutableStateFlow<List<String>>(emptyList())
    val detectedObjects: StateFlow<List<String>> = _detectedObjects.asStateFlow()
    
    private val _isCameraActive = MutableStateFlow(false)
    val isCameraActive: StateFlow<Boolean> = _isCameraActive.asStateFlow()
    
    private val _visionError = MutableStateFlow<String?>(null)
    val visionError: StateFlow<String?> = _visionError.asStateFlow()
    
    private val _inferenceTime = MutableStateFlow(0L)
    val inferenceTime: StateFlow<Long> = _inferenceTime.asStateFlow()
    
    private var cameraManager: CameraManager? = null
    private var detectionService: ObjectDetectionService? = null
    
    // Performance monitoring for ARM optimization display
    private var performanceMonitor: PerformanceMonitor? = null
    
    companion object {
        private const val TAG = "VisionViewModel"
        private const val DETECTION_THRESHOLD = 0.5f
        private const val MAX_RESULTS = 5
    }
    
    /**
     * Set performance monitor for tracking vision latency
     */
    fun setPerformanceMonitor(monitor: PerformanceMonitor) {
        performanceMonitor = monitor
    }
    
    /**
     * Initialize vision services (synchronous - must complete before camera starts)
     */
    fun initializeVision() {
        Log.d(TAG, "Initializing vision services...")
        
        try {
            // Create detection service
            detectionService = ObjectDetectionService(
                context = getApplication(),
                threshold = DETECTION_THRESHOLD,
                maxResults = MAX_RESULTS,
                delegate = ObjectDetectionService.DELEGATE_CPU,
                detectionListener = object : ObjectDetectionService.DetectionListener {
                    override fun onError(error: String) {
                        _visionError.value = error
                        Log.e(TAG, "Detection error: $error")
                    }
                    
                    override fun onResults(result: ObjectDetectionService.DetectionResult) {
                        // Extract object labels from detections
                        val objects = result.detections.mapNotNull { detection ->
                            detection.categories().firstOrNull()?.let { category ->
                                if (category.score() >= DETECTION_THRESHOLD) {
                                    category.categoryName()
                                } else null
                            }
                        }.distinct()
                        
                        _detectedObjects.value = objects
                        _inferenceTime.value = result.inferenceTime
                        
                        // Record latency to Performance Dashboard
                        performanceMonitor?.recordLatency("Vision", result.inferenceTime.toFloat())
                        
                        Log.d(TAG, "Detected ${objects.size} objects: $objects")
                    }
                }
            )
            
            // Create camera manager
            cameraManager = CameraManager(
                context = getApplication(),
                detectionService = detectionService!!
            )
            
            Log.d(TAG, "Vision services initialized successfully")
            
        } catch (e: Exception) {
            _visionError.value = "Failed to initialize vision: ${e.message}"
            Log.e(TAG, "Vision initialization failed", e)
        }
    }
    
    /**
     * Start camera and object detection
     */
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        Log.d(TAG, "startCamera called - checking initialization...")
        
        // Ensure services are initialized
        if (cameraManager == null || detectionService == null) {
            Log.d(TAG, "Services not initialized, initializing now...")
            initializeVision()
        }
        
        // Check again after initialization
        if (cameraManager == null) {
            Log.e(TAG, "CRITICAL: CameraManager is still null after initialization!")
            _visionError.value = "Failed to initialize camera manager"
            return
        }
        
        if (detectionService == null) {
            Log.e(TAG, "CRITICAL: DetectionService is still null after initialization!")
            _visionError.value = "Failed to initialize detection service"
            return
        }
        
        Log.d(TAG, "Starting camera with initialized services...")
        cameraManager?.startCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            onError = { error ->
                _visionError.value = error
                _isCameraActive.value = false
                Log.e(TAG, "Camera start error: $error")
            }
        )
        
        _isCameraActive.value = true
        Log.d(TAG, "Camera started")
    }
    
    /**
     * Stop camera and detection
     */
    fun stopCamera() {
        cameraManager?.stopCamera()
        _isCameraActive.value = false
        _detectedObjects.value = emptyList()
        // Clear vision latency from Performance Dashboard
        performanceMonitor?.clearModelLatency("Vision")
        Log.d(TAG, "Camera stopped")
    }
    
    /**
     * Toggle camera on/off
     */
    fun toggleCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        if (_isCameraActive.value) {
            stopCamera()
        } else {
            startCamera(lifecycleOwner, previewView)
        }
    }
    
    override fun onCleared() {
        super.onCleared()
        cameraManager?.release()
        detectionService?.clearDetector()
        Log.d(TAG, "Vision resources released")
    }
}
