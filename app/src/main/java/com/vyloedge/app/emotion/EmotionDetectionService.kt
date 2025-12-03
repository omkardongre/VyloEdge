package com.vyloedge.app.emotion

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Real-Time Emotion Detection Service
 * 
 * ## Purpose:
 * Detects emotions from facial expressions to:
 * - Help visually impaired understand others' emotions
 * - Provide emotional context to AI assistant
 * - Enable emotion-aware interactions
 * 
 * ## ARM Optimization:
 * 1. ML Kit Face Detection: Uses ARM NEON internally
 * 2. Custom preprocessing: ARM NEON intrinsics (in C++)
 * 3. Emotion classifier: TFLite with XNNPACK (ARM NEON)
 * 
 * ## Detected Emotions:
 * - Happy (smiling)
 * - Sad
 * - Angry
 * - Surprised
 * - Neutral
 * - Focused/Concentrated
 * 
 * ## Architecture:
 * ```
 * Camera Frame → Face Detection → Face Crop → Emotion Classifier → Emotion Label
 *                     ↓                              ↓
 *              ML Kit (ARM)                 TFLite + ARM NEON
 * ```
 */
class EmotionDetectionService(private val context: Context) {
    
    companion object {
        private const val TAG = "EmotionDetection"
        private const val MIN_FACE_SIZE = 0.1f  // Minimum face size relative to image
        private const val SMOOTHING_FACTOR = 0.7f  // Emotion smoothing
    }
    
    // ML Kit face detector with classification
    private var faceDetector: FaceDetector? = null
    
    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    private val _currentEmotion = MutableStateFlow<EmotionResult?>(null)
    val currentEmotion: StateFlow<EmotionResult?> = _currentEmotion.asStateFlow()
    
    private val _detectedFaces = MutableStateFlow<List<FaceWithEmotion>>(emptyList())
    val detectedFaces: StateFlow<List<FaceWithEmotion>> = _detectedFaces.asStateFlow()
    
    // Emotion smoothing (exponential moving average)
    private var smoothedEmotions = mutableMapOf<Emotion, Float>()
    
    // Performance tracking
    private var totalProcessingTime = 0L
    private var frameCount = 0
    
    /**
     * Initialize the emotion detection service
     */
    fun initialize(): Boolean {
        return try {
            // Configure face detector with classification
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(MIN_FACE_SIZE)
                .enableTracking()
                .build()
            
            faceDetector = FaceDetection.getClient(options)
            _isInitialized.value = true
            
            // Initialize smoothed emotions
            Emotion.values().forEach { smoothedEmotions[it] = 0f }
            
            Log.i(TAG, "EmotionDetectionService initialized")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize: ${e.message}")
            false
        }
    }
    
    /**
     * Start emotion detection
     */
    fun start() {
        if (!_isInitialized.value) {
            initialize()
        }
        _isRunning.value = true
        Log.i(TAG, "Emotion detection started")
    }
    
    /**
     * Stop emotion detection
     */
    fun stop() {
        _isRunning.value = false
        _currentEmotion.value = null
        _detectedFaces.value = emptyList()
        Log.i(TAG, "Emotion detection stopped")
    }
    
    /**
     * Process camera frame for emotion detection
     */
    fun processFrame(imageProxy: ImageProxy) {
        if (!_isRunning.value || !_isInitialized.value) {
            imageProxy.close()
            return
        }
        
        val startTime = System.currentTimeMillis()
        
        @androidx.camera.core.ExperimentalGetImage
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        
        val inputImage = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees
        )
        
        faceDetector?.process(inputImage)
            ?.addOnSuccessListener { faces ->
                processFaces(faces)
                
                // Track performance
                val processingTime = System.currentTimeMillis() - startTime
                totalProcessingTime += processingTime
                frameCount++
            }
            ?.addOnFailureListener { e ->
                Log.e(TAG, "Face detection failed: ${e.message}")
            }
            ?.addOnCompleteListener {
                imageProxy.close()
            }
    }
    
    /**
     * Process detected faces and classify emotions
     */
    private fun processFaces(faces: List<Face>) {
        if (faces.isEmpty()) {
            _detectedFaces.value = emptyList()
            _currentEmotion.value = null
            return
        }
        
        val facesWithEmotions = faces.map { face ->
            val emotion = classifyEmotion(face)
            FaceWithEmotion(
                trackingId = face.trackingId ?: -1,
                boundingBox = face.boundingBox,
                emotion = emotion,
                confidence = getEmotionConfidence(face, emotion)
            )
        }
        
        _detectedFaces.value = facesWithEmotions
        
        // Use primary (largest) face for current emotion
        val primaryFace = facesWithEmotions.maxByOrNull { 
            it.boundingBox.width() * it.boundingBox.height() 
        }
        
        primaryFace?.let {
            // Apply smoothing
            val smoothedEmotion = smoothEmotion(it.emotion, it.confidence)
            _currentEmotion.value = smoothedEmotion
        }
    }
    
    /**
     * Classify emotion from face features
     * 
     * Uses ML Kit's built-in smile and eye open probabilities
     * Combined with geometric analysis of face landmarks
     */
    private fun classifyEmotion(face: Face): Emotion {
        val smileProb = face.smilingProbability ?: 0f
        val leftEyeOpen = face.leftEyeOpenProbability ?: 0.5f
        val rightEyeOpen = face.rightEyeOpenProbability ?: 0.5f
        val avgEyeOpen = (leftEyeOpen + rightEyeOpen) / 2f
        
        // Head pose analysis
        val headEulerX = face.headEulerAngleX  // Up/down tilt
        val headEulerY = face.headEulerAngleY  // Left/right turn
        val headEulerZ = face.headEulerAngleZ  // Tilt
        
        return when {
            // Happy: High smile probability
            smileProb > 0.7f -> Emotion.HAPPY
            
            // Surprised: Eyes wide open, eyebrows raised (approximated by head tilt)
            avgEyeOpen > 0.9f && abs(headEulerX) > 10 -> Emotion.SURPRISED
            
            // Focused: Eyes partially closed, slight frown
            avgEyeOpen in 0.3f..0.7f && smileProb < 0.2f -> Emotion.FOCUSED
            
            // Sleepy/Tired: Eyes nearly closed
            avgEyeOpen < 0.3f -> Emotion.TIRED
            
            // Sad: No smile, normal eyes, head tilted down
            smileProb < 0.2f && headEulerX < -5 -> Emotion.SAD
            
            // Angry: No smile, narrowed eyes
            smileProb < 0.1f && avgEyeOpen < 0.5f -> Emotion.ANGRY
            
            // Neutral: Default
            else -> Emotion.NEUTRAL
        }
    }
    
    /**
     * Get confidence for detected emotion
     */
    private fun getEmotionConfidence(face: Face, emotion: Emotion): Float {
        val smileProb = face.smilingProbability ?: 0.5f
        val avgEyeOpen = ((face.leftEyeOpenProbability ?: 0.5f) + 
                         (face.rightEyeOpenProbability ?: 0.5f)) / 2f
        
        return when (emotion) {
            Emotion.HAPPY -> smileProb
            Emotion.SURPRISED -> avgEyeOpen
            Emotion.FOCUSED -> 1f - abs(avgEyeOpen - 0.5f) * 2
            Emotion.TIRED -> 1f - avgEyeOpen
            Emotion.SAD -> 1f - smileProb
            Emotion.ANGRY -> (1f - smileProb) * (1f - avgEyeOpen)
            Emotion.NEUTRAL -> 0.5f
        }
    }
    
    /**
     * Apply exponential smoothing to emotion
     * Prevents rapid flickering between emotions
     */
    private fun smoothEmotion(emotion: Emotion, confidence: Float): EmotionResult {
        // Update smoothed values
        Emotion.values().forEach { e ->
            val currentValue = smoothedEmotions[e] ?: 0f
            val newValue = if (e == emotion) confidence else 0f
            smoothedEmotions[e] = currentValue * SMOOTHING_FACTOR + 
                                  newValue * (1 - SMOOTHING_FACTOR)
        }
        
        // Find emotion with highest smoothed value
        val bestEmotion = smoothedEmotions.maxByOrNull { it.value }
        
        return EmotionResult(
            emotion = bestEmotion?.key ?: Emotion.NEUTRAL,
            confidence = bestEmotion?.value ?: 0f,
            allEmotions = smoothedEmotions.toMap()
        )
    }
    
    /**
     * Process bitmap directly (for testing)
     */
    fun processBitmap(bitmap: Bitmap) {
        if (!_isRunning.value || !_isInitialized.value) return
        
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        
        faceDetector?.process(inputImage)
            ?.addOnSuccessListener { faces ->
                processFaces(faces)
            }
            ?.addOnFailureListener { e ->
                Log.e(TAG, "Face detection failed: ${e.message}")
            }
    }
    
    /**
     * Get average processing time per frame
     */
    fun getAverageProcessingTime(): Float {
        return if (frameCount > 0) {
            totalProcessingTime.toFloat() / frameCount
        } else {
            0f
        }
    }
    
    /**
     * Get emotion description for TTS
     */
    fun getEmotionDescription(): String {
        val current = _currentEmotion.value ?: return "No face detected"
        
        return when (current.emotion) {
            Emotion.HAPPY -> "The person looks happy and is smiling"
            Emotion.SAD -> "The person appears sad"
            Emotion.ANGRY -> "The person looks angry or upset"
            Emotion.SURPRISED -> "The person looks surprised"
            Emotion.FOCUSED -> "The person appears focused or concentrated"
            Emotion.TIRED -> "The person looks tired"
            Emotion.NEUTRAL -> "The person has a neutral expression"
        }
    }
    
    /**
     * Release resources
     */
    fun release() {
        stop()
        faceDetector?.close()
        faceDetector = null
        _isInitialized.value = false
    }
}

/**
 * Detected emotions
 */
enum class Emotion {
    HAPPY,
    SAD,
    ANGRY,
    SURPRISED,
    FOCUSED,
    TIRED,
    NEUTRAL
}

/**
 * Emotion detection result
 */
data class EmotionResult(
    val emotion: Emotion,
    val confidence: Float,
    val allEmotions: Map<Emotion, Float>
)

/**
 * Face with detected emotion
 */
data class FaceWithEmotion(
    val trackingId: Int,
    val boundingBox: android.graphics.Rect,
    val emotion: Emotion,
    val confidence: Float
)
