package com.vyloedge.app.ml

import android.util.Log

/**
 * Edge Impulse Gesture Classifier
 * 
 * Classifies short intentional gestures from accelerometer data (3-axis).
 * Model trained on Edge Impulse Studio for gesture recognition.
 * 
 * Gestures: idle, snake, tap, thumbs_up, updown, wave
 * 
 * Model specs:
 * - Input: 125 samples × 3 axes = 375 features
 * - Sampling rate: 62.5 Hz
 * - Window size: 2000 ms
 */
class EdgeImpulseGestureClassifier {
    
    companion object {
        private const val TAG = "GestureClassifier"
        
        // Model parameters (from Edge Impulse model_metadata.h)
        const val RAW_SAMPLE_COUNT = 125        // EI_CLASSIFIER_RAW_SAMPLE_COUNT
        const val SAMPLES_PER_FRAME = 3         // EI_CLASSIFIER_RAW_SAMPLES_PER_FRAME (accX, accY, accZ)
        const val INPUT_FRAME_SIZE = 375        // EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE (125 * 3)
        const val SAMPLE_FREQUENCY_HZ = 62.5f   // 1000 / 16ms interval
        const val WINDOW_SIZE_MS = 2000         // 2 seconds window
        const val LABEL_COUNT = 6               // Number of gesture classes
        
        private var libraryLoaded = false
        
        init {
            try {
                System.loadLibrary("vyloedge_gesture")
                libraryLoaded = true
                Log.i(TAG, "✅ Gesture classifier native library loaded")
            } catch (e: UnsatisfiedLinkError) {
                libraryLoaded = false
                Log.w(TAG, "⚠️ Gesture native library not available, using fallback: ${e.message}")
            }
        }
    }
    
    // Native methods
    private external fun nativeClassify(imuData: FloatArray): FloatArray?
    private external fun getSampleCount(): Int
    private external fun getFrequency(): Int
    private external fun getLabels(): Array<String>
    private external fun getInputFrameSize(): Int
    private external fun getLabelCount(): Int
    private external fun getModelInfo(): String
    
    // Flag to check if native library is loaded
    private val isNativeAvailable: Boolean by lazy {
        if (!libraryLoaded) {
            false
        } else {
            try {
                getSampleCount()
                true
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Native method not available", e)
                false
            }
        }
    }
    
    // Gesture labels from model
    val GESTURE_LABELS: Array<String> by lazy {
        if (isNativeAvailable) {
            try {
                getLabels().also {
                    Log.i(TAG, "Model labels: ${it.joinToString()}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get labels from model", e)
                defaultLabels
            }
        } else {
            defaultLabels
        }
    }
    
    // Default labels matching Edge Impulse model
    private val defaultLabels = arrayOf(
        "idle",
        "snake",
        "tap",
        "thumbs_up",
        "updown",
        "wave"
    )
    
    /**
     * Gesture classification result
     */
    data class GestureResult(
        val gesture: String,
        val confidence: Float,
        val index: Int
    )
    
    // Anomaly score from last classification
    var lastAnomalyScore: Float = 0f
        private set
    
    /**
     * Classify gesture from accelerometer data window
     * 
     * @param imuData FloatArray of accelerometer samples (125 samples * 3 axes = 375 floats)
     * @return List of gesture results sorted by confidence
     */
    fun classify(imuData: FloatArray): List<GestureResult> {
        Log.d(TAG, "classify() - received ${imuData.size} features, expected $INPUT_FRAME_SIZE")
        
        // Validate input size
        if (imuData.size != INPUT_FRAME_SIZE) {
            Log.w(TAG, "Input size mismatch: got ${imuData.size}, expected $INPUT_FRAME_SIZE")
            // Try to adapt the input
            val adaptedData = adaptInputData(imuData)
            return if (isNativeAvailable) {
                classifyNative(adaptedData)
            } else {
                classifyFallback(adaptedData)
            }
        }
        
        return if (isNativeAvailable) {
            classifyNative(imuData)
        } else {
            classifyFallback(imuData)
        }
    }
    
    /**
     * Adapt input data to expected size
     */
    private fun adaptInputData(imuData: FloatArray): FloatArray {
        return when {
            imuData.size > INPUT_FRAME_SIZE -> {
                // Truncate to expected size
                imuData.copyOfRange(0, INPUT_FRAME_SIZE)
            }
            imuData.size < INPUT_FRAME_SIZE -> {
                // Pad with zeros
                FloatArray(INPUT_FRAME_SIZE).also { 
                    imuData.copyInto(it)
                }
            }
            else -> imuData
        }
    }
    
    /**
     * Native classification using Edge Impulse model
     */
    private fun classifyNative(imuData: FloatArray): List<GestureResult> {
        val scores = nativeClassify(imuData)
        if (scores == null) {
            Log.e(TAG, "❌ Native classification failed")
            return listOf(GestureResult("idle", 1.0f, 0))
        }
        
        // Last element is anomaly score
        if (scores.size > LABEL_COUNT) {
            lastAnomalyScore = scores[LABEL_COUNT]
        }
        
        return GESTURE_LABELS.mapIndexed { index, label ->
            GestureResult(
                gesture = label,
                confidence = scores.getOrNull(index) ?: 0f,
                index = index
            )
        }.sortedByDescending { it.confidence }
    }
    
    /**
     * Fallback classification using heuristics (3-axis accelerometer only)
     * Used when Edge Impulse model is not yet deployed
     */
    private fun classifyFallback(imuData: FloatArray): List<GestureResult> {
        val features = extractFeatures(imuData)
        val scores = mutableMapOf<String, Float>()
        
        // Wave detection: High variance in X/Y axes
        val waveScore = ((features.accVariance[0] + features.accVariance[1]) / 2f).coerceIn(0f, 1f)
        scores["wave"] = if (waveScore > 0.3f) waveScore else 0f
        
        // Tap detection: Sharp spike in Z axis
        val tapScore = features.accPeak[2].coerceIn(0f, 1f)
        scores["tap"] = if (tapScore > 0.7f && features.accVariance.sum() < 0.5f) tapScore else 0f
        
        // Thumbs up: Specific orientation change
        val thumbsUpScore = if (features.accMean[1] > 0.5f) features.accMean[1].coerceIn(0f, 1f) else 0f
        scores["thumbs_up"] = thumbsUpScore
        
        // Updown: Vertical movement pattern
        val updownScore = features.accVariance[2].coerceIn(0f, 1f)
        scores["updown"] = if (updownScore > 0.4f) updownScore else 0f
        
        // Snake: Horizontal S-pattern movement
        val snakeScore = ((features.accVariance[0] + features.accVariance[2]) / 2f).coerceIn(0f, 1f)
        scores["snake"] = if (snakeScore > 0.35f && features.accVariance[1] < 0.3f) snakeScore else 0f
        
        // Idle: Low variance in all axes
        val totalVariance = features.accVariance.sum()
        val idleScore = (1f - totalVariance / 3f).coerceIn(0f, 1f)
        scores["idle"] = if (idleScore > 0.7f) idleScore else 0f
        
        // Default to idle if no strong gesture detected
        val maxScore = scores.values.maxOrNull() ?: 0f
        if (maxScore < 0.3f) {
            scores["idle"] = 0.8f
        }
        
        lastAnomalyScore = 0f
        
        return GESTURE_LABELS.map { label ->
            GestureResult(
                gesture = label,
                confidence = scores[label] ?: 0f,
                index = GESTURE_LABELS.indexOf(label)
            )
        }.sortedByDescending { it.confidence }
    }
    
    /**
     * Extract statistical features from accelerometer data (3-axis)
     */
    private fun extractFeatures(imuData: FloatArray): AccelFeatures {
        val samplesCount = imuData.size / SAMPLES_PER_FRAME
        
        val accX = mutableListOf<Float>()
        val accY = mutableListOf<Float>()
        val accZ = mutableListOf<Float>()
        
        for (i in 0 until samplesCount) {
            val offset = i * SAMPLES_PER_FRAME
            if (offset + 2 < imuData.size) {
                accX.add(imuData[offset])
                accY.add(imuData[offset + 1])
                accZ.add(imuData[offset + 2])
            }
        }
        
        return AccelFeatures(
            accMean = floatArrayOf(accX.mean(), accY.mean(), accZ.mean()),
            accVariance = floatArrayOf(accX.variance(), accY.variance(), accZ.variance()),
            accPeak = floatArrayOf(accX.peak(), accY.peak(), accZ.peak())
        )
    }
    
    private data class AccelFeatures(
        val accMean: FloatArray,
        val accVariance: FloatArray,
        val accPeak: FloatArray
    )
    
    // Extension functions for statistics
    private fun List<Float>.mean(): Float = if (isEmpty()) 0f else sum() / size
    
    private fun List<Float>.variance(): Float {
        if (isEmpty()) return 0f
        val m = mean()
        return map { (it - m) * (it - m) }.sum() / size
    }
    
    private fun List<Float>.peak(): Float = if (isEmpty()) 0f else maxOf(maxOrNull() ?: 0f, -(minOrNull() ?: 0f))
    
    /**
     * Get top gesture prediction
     */
    fun getTopGesture(imuData: FloatArray): GestureResult? {
        return classify(imuData).firstOrNull()
    }
    
    /**
     * Check if a gesture is detected (not idle)
     */
    fun isGestureDetected(imuData: FloatArray, threshold: Float = 0.5f): Boolean {
        val top = getTopGesture(imuData) ?: return false
        return top.gesture != "idle" && top.confidence >= threshold
    }
}
