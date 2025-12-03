package com.vyloedge.app.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetectorResult

/**
 * Service for managing MediaPipe Object Detection
 * Handles model loading, camera frame analysis, and result callbacks
 */
class ObjectDetectionService(
    private val context: Context,
    var threshold: Float = DEFAULT_THRESHOLD,
    var maxResults: Int = DEFAULT_MAX_RESULTS,
    var delegate: Int = DELEGATE_CPU,
    var runningMode: RunningMode = RunningMode.LIVE_STREAM,
    private var detectionListener: DetectionListener? = null
) {
    
    private var objectDetector: ObjectDetector? = null
    private var imageRotation = -1  // -1 means not yet initialized
    private var imageProcessingOptions: com.google.mediapipe.tasks.vision.core.ImageProcessingOptions? = null
    
    // Flag to suppress callbacks when camera is stopping
    @Volatile
    private var isStopping = false
    
    // Flag to track if detector is being initialized
    @Volatile
    private var isInitializing = false
    
    companion object {
        private const val TAG = "ObjectDetectionService"
        const val DELEGATE_CPU = 0
        const val DELEGATE_GPU = 1
        const val DEFAULT_THRESHOLD = 0.3f  // Lowered for better detection
        const val DEFAULT_MAX_RESULTS = 5
        const val MODEL_NAME = "efficientdet-lite0.tflite"
    }
    
    init {
        // Don't setup detector here - wait for first frame to know rotation
        Log.d(TAG, "ObjectDetectionService created - will initialize on first frame")
    }
    
    /**
     * Initialize the object detector with current settings
     */
    fun setupDetector() {
        try {
            val baseOptionsBuilder = BaseOptions.builder()
            
            // Set CPU or GPU delegate
            when (delegate) {
                DELEGATE_CPU -> baseOptionsBuilder.setDelegate(Delegate.CPU)
                DELEGATE_GPU -> baseOptionsBuilder.setDelegate(Delegate.GPU)
            }
            
            // Set model path (from assets)
            baseOptionsBuilder.setModelAssetPath(MODEL_NAME)
            
            // Validate running mode
            if (runningMode == RunningMode.LIVE_STREAM && detectionListener == null) {
                throw IllegalStateException("DetectionListener must be set for LIVE_STREAM mode")
            }
            
            // Build detector options
            val optionsBuilder = ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(baseOptionsBuilder.build())
                .setScoreThreshold(threshold)
                .setRunningMode(runningMode)
                .setMaxResults(maxResults)
            
            // Set result listener for live stream mode
            if (runningMode == RunningMode.LIVE_STREAM) {
                optionsBuilder
                    .setResultListener { result, input ->
                        returnLivestreamResult(result, input)
                    }
                    .setErrorListener { error ->
                        returnLivestreamError(error)
                    }
            }
            
            // Setup image processing options with rotation
            imageProcessingOptions = com.google.mediapipe.tasks.vision.core.ImageProcessingOptions.builder()
                .setRotationDegrees(imageRotation)
                .build()
            
            objectDetector = ObjectDetector.createFromOptions(context, optionsBuilder.build())
            Log.d(TAG, "Object detector initialized successfully (threshold=$threshold, maxResults=$maxResults)")
            
        } catch (e: IllegalStateException) {
            detectionListener?.onError("Object detector failed to initialize: ${e.message}")
            Log.e(TAG, "Initialization error", e)
        } catch (e: RuntimeException) {
            detectionListener?.onError("GPU initialization failed: ${e.message}")
            Log.e(TAG, "Runtime error", e)
        }
    }
    
    /**
     * Detect objects in a camera frame (live stream mode)
     */
    fun detectLiveFrame(imageProxy: ImageProxy) {
        if (runningMode != RunningMode.LIVE_STREAM) {
            throw IllegalArgumentException("detectLiveFrame requires LIVE_STREAM mode")
        }
        
        val frameTime = System.currentTimeMillis()
        val currentRotation = imageProxy.imageInfo.rotationDegrees
        
        // First frame or rotation changed - initialize/reinitialize detector
        if (imageRotation != currentRotation) {
            Log.d(TAG, "Rotation: $imageRotation -> $currentRotation, initializing detector")
            imageRotation = currentRotation
            
            // Clear existing detector if any
            if (objectDetector != null) {
                clearDetector()
            }
            
            // Setup detector with correct rotation
            setupDetector()
        }
        
        // Skip if detector not ready
        if (objectDetector == null) {
            Log.w(TAG, "Detector not ready, skipping frame")
            imageProxy.close()
            return
        }
        
        // Convert ImageProxy to Bitmap
        val bitmapBuffer = Bitmap.createBitmap(
            imageProxy.width,
            imageProxy.height,
            Bitmap.Config.ARGB_8888
        )
        imageProxy.use { 
            bitmapBuffer.copyPixelsFromBuffer(imageProxy.planes[0].buffer)
        }
        
        // Convert to MPImage and detect
        val mpImage = BitmapImageBuilder(bitmapBuffer).build()
        detectAsync(mpImage, frameTime)
    }
    
    /**
     * Async detection for live stream
     */
    private fun detectAsync(mpImage: MPImage, frameTime: Long) {
        try {
            objectDetector?.detectAsync(mpImage, frameTime)
            Log.d(TAG, "detectAsync called successfully")
        } catch (e: Exception) {
            Log.e(TAG, "detectAsync failed", e)
            detectionListener?.onError("Detection failed: ${e.message}")
        }
    }
    
    /**
     * Return detection results to listener
     */
    private fun returnLivestreamResult(result: ObjectDetectorResult, input: MPImage) {
        // Skip callbacks if stopping - prevents stale results after camera stops
        if (isStopping) {
            Log.d(TAG, "Ignoring detection result - service is stopping")
            return
        }
        
        val inferenceTime = System.currentTimeMillis() - result.timestampMs()
        val detectionCount = result.detections().size
        
        Log.d(TAG, "Detection result received: $detectionCount objects, inference time: ${inferenceTime}ms")
        
        // Log detected objects
        result.detections().forEachIndexed { idx, detection ->
            detection.categories().firstOrNull()?.let { category ->
                Log.d(TAG, "  [$idx] ${category.categoryName()} (${(category.score() * 100).toInt()}%)")
            }
        }
        
        detectionListener?.onResults(
            DetectionResult(
                detections = result.detections(),
                inferenceTime = inferenceTime,
                imageWidth = input.width,
                imageHeight = input.height
            )
        )
    }
    
    /**
     * Return errors to listener
     */
    private fun returnLivestreamError(error: RuntimeException) {
        Log.e(TAG, "Detection error", error)
        detectionListener?.onError(error.message ?: "Unknown detection error")
    }
    
    /**
     * Mark service as stopping - suppresses any pending callbacks
     */
    fun stopDetection() {
        isStopping = true
        Log.d(TAG, "Detection marked as stopping - callbacks will be ignored")
    }
    
    /**
     * Resume detection (call when starting camera again)
     */
    fun resumeDetection() {
        isStopping = false
        Log.d(TAG, "Detection resumed")
    }
    
    /**
     * Clear and release detector resources
     */
    fun clearDetector() {
        isStopping = true
        objectDetector?.close()
        objectDetector = null
        imageRotation = -1  // Reset so next start reinitializes
    }
    
    /**
     * Check if detector is active
     */
    fun isActive(): Boolean = objectDetector != null
    
    /**
     * Data class for detection results
     */
    data class DetectionResult(
        val detections: List<com.google.mediapipe.tasks.components.containers.Detection>,
        val inferenceTime: Long,
        val imageWidth: Int,
        val imageHeight: Int
    )
    
    /**
     * Listener interface for detection callbacks
     */
    interface DetectionListener {
        fun onError(error: String)
        fun onResults(result: DetectionResult)
    }
}
