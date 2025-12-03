package com.vyloedge.app.sign

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hand Landmark Extractor using MediaPipe
 * 
 * ## ARM Optimization:
 * - MediaPipe internally uses ARM NEON for image processing
 * - GPU delegate available for ARM Mali GPUs
 * - Hand landmark model optimized for mobile ARM processors
 * 
 * ## Architecture:
 * Camera Frame → MediaPipe Hands → 21 Landmarks → SignClassifier → ASL Letter
 * 
 * Each hand has 21 landmarks:
 * - Wrist (0)
 * - Thumb (1-4)
 * - Index finger (5-8)
 * - Middle finger (9-12)
 * - Ring finger (13-16)
 * - Pinky (17-20)
 */
class HandLandmarkExtractor(
    private val context: Context,
    private val onLandmarksDetected: (HandLandmarkResult) -> Unit
) {
    companion object {
        private const val TAG = "HandLandmarkExtractor"
        private const val MODEL_NAME = "hand_landmarker.task"
        private const val NUM_HANDS = 2
        private const val MIN_DETECTION_CONFIDENCE = 0.5f
        private const val MIN_TRACKING_CONFIDENCE = 0.5f
    }
    
    private var handLandmarker: HandLandmarker? = null
    
    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()
    
    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()
    
    /**
     * Initialize MediaPipe Hand Landmarker
     * 
     * Uses GPU delegate on supported ARM devices for faster inference
     */
    fun initialize(): Boolean {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_NAME)
                // Use GPU delegate for ARM Mali GPUs
                .setDelegate(Delegate.GPU)
                .build()
            
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(NUM_HANDS)
                .setMinHandDetectionConfidence(MIN_DETECTION_CONFIDENCE)
                .setMinTrackingConfidence(MIN_TRACKING_CONFIDENCE)
                .setResultListener { result, _ ->
                    processResult(result)
                }
                .setErrorListener { error ->
                    Log.e(TAG, "MediaPipe error: ${error.message}")
                }
                .build()
            
            handLandmarker = HandLandmarker.createFromOptions(context, options)
            _isInitialized.value = true
            Log.i(TAG, "HandLandmarker initialized with GPU delegate")
            true
        } catch (e: Exception) {
            Log.w(TAG, "GPU delegate failed, falling back to CPU: ${e.message}")
            initializeWithCPU()
        }
    }
    
    /**
     * Fallback to CPU delegate
     */
    private fun initializeWithCPU(): Boolean {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_NAME)
                .setDelegate(Delegate.CPU)
                .build()
            
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(NUM_HANDS)
                .setMinHandDetectionConfidence(MIN_DETECTION_CONFIDENCE)
                .setMinTrackingConfidence(MIN_TRACKING_CONFIDENCE)
                .setResultListener { result, _ ->
                    processResult(result)
                }
                .setErrorListener { error ->
                    Log.e(TAG, "MediaPipe error: ${error.message}")
                }
                .build()
            
            handLandmarker = HandLandmarker.createFromOptions(context, options)
            _isInitialized.value = true
            Log.i(TAG, "HandLandmarker initialized with CPU delegate (ARM NEON optimized)")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize HandLandmarker: ${e.message}")
            false
        }
    }
    
    /**
     * Process camera frame
     */
    fun processFrame(imageProxy: ImageProxy, timestamp: Long) {
        if (!_isInitialized.value || _isProcessing.value) {
            imageProxy.close()
            return
        }
        
        _isProcessing.value = true
        
        try {
            val bitmap = imageProxyToBitmap(imageProxy)
            if (bitmap != null) {
                val mpImage = BitmapImageBuilder(bitmap).build()
                handLandmarker?.detectAsync(mpImage, timestamp)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing frame: ${e.message}")
        } finally {
            imageProxy.close()
            _isProcessing.value = false
        }
    }
    
    /**
     * Process detection result
     */
    private fun processResult(result: HandLandmarkerResult) {
        if (result.landmarks().isEmpty()) {
            return
        }
        
        // Extract landmarks for each detected hand
        for (i in result.landmarks().indices) {
            val landmarks = result.landmarks()[i]
            val handedness = if (i < result.handednesses().size) {
                result.handednesses()[i].firstOrNull()?.categoryName() ?: "Unknown"
            } else {
                "Unknown"
            }
            
            // Convert to our data class
            val landmarkPoints = landmarks.map { landmark ->
                LandmarkPoint(
                    x = landmark.x(),
                    y = landmark.y(),
                    z = landmark.z()
                )
            }
            
            val handResult = HandLandmarkResult(
                landmarks = landmarkPoints,
                handedness = handedness,
                timestamp = System.currentTimeMillis()
            )
            
            onLandmarksDetected(handResult)
        }
    }
    
    /**
     * Convert ImageProxy to Bitmap
     * Note: MediaPipe also has ARM-optimized image conversion internally
     */
    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            val buffer = imageProxy.planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert ImageProxy to Bitmap: ${e.message}")
            null
        }
    }
    
    /**
     * Process bitmap directly (for testing)
     */
    fun processBitmap(bitmap: Bitmap, timestamp: Long) {
        if (!_isInitialized.value) return
        
        try {
            val mpImage = BitmapImageBuilder(bitmap).build()
            handLandmarker?.detectAsync(mpImage, timestamp)
        } catch (e: Exception) {
            Log.e(TAG, "Error processing bitmap: ${e.message}")
        }
    }
    
    /**
     * Release resources
     */
    fun release() {
        handLandmarker?.close()
        handLandmarker = null
        _isInitialized.value = false
    }
}

/**
 * Single landmark point in 3D space
 */
data class LandmarkPoint(
    val x: Float,  // Normalized 0-1
    val y: Float,  // Normalized 0-1
    val z: Float   // Depth (relative to wrist)
)

/**
 * Result containing all landmarks for one hand
 */
data class HandLandmarkResult(
    val landmarks: List<LandmarkPoint>,  // 21 landmarks
    val handedness: String,  // "Left" or "Right"
    val timestamp: Long
)
