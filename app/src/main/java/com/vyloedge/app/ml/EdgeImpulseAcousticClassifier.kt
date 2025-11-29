package com.vyloedge.app.ml

import android.util.Log

/**
 * Edge Impulse Acoustic Scene Classifier
 * 
 * Classifies ambient audio into acoustic scenes:
 * - cafe: Restaurant/cafe environments
 * - car: Inside vehicle
 * - indoor: Home, office, library (quiet indoor spaces)
 * - street: Urban outdoor (traffic, pedestrians)
 * - transit: Public transport (bus, train, metro, tram)
 * 
 * Model: VyloEdge-AcousticScenes-v2
 * Input: 3 seconds of audio @ 16kHz (48000 samples)
 * Accuracy: 81.4% validation, 77.2% test
 */
class EdgeImpulseAcousticClassifier {
    
    companion object {
        private const val TAG = "EdgeImpulseAcoustic"
        
        private var libraryLoaded = false
        private var loadError: String? = null
        
        init {
            try {
                System.loadLibrary("vyloedge_acoustic")
                libraryLoaded = true
                Log.i(TAG, "✅ Acoustic scene classifier native library loaded")
            } catch (e: UnsatisfiedLinkError) {
                loadError = e.message
                Log.e(TAG, "❌ Failed to load native library: ${e.message}")
            } catch (e: Exception) {
                loadError = e.message
                Log.e(TAG, "❌ Error loading native library: ${e.message}")
            }
        }
        
        fun isAvailable(): Boolean = libraryLoaded
        fun getLoadError(): String? = loadError
    }
    
    // Native methods
    private external fun nativeClassify(audioData: FloatArray): FloatArray?
    private external fun getSampleCount(): Int
    private external fun getFrequency(): Int
    private external fun getLabels(): Array<String>
    private external fun getLabelCount(): Int
    
    // Get scene labels from model
    val SCENE_LABELS: Array<String> by lazy {
        try {
            getLabels()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get labels from model", e)
            arrayOf("cafe", "car", "indoor", "street", "transit")
        }
    }
    
    // Required sample count (3 seconds @ 16kHz = 48000)
    val requiredSampleCount: Int
        get() = try { getSampleCount() } catch (e: Exception) { 48000 }
    
    // Sample frequency (16kHz)
    val sampleFrequency: Int
        get() = try { getFrequency() } catch (e: Exception) { 16000 }
    
    /**
     * Classification result for acoustic scene
     */
    data class SceneResult(
        val scene: String,
        val confidence: Float,
        val index: Int
    ) {
        val confidencePercent: Int
            get() = (confidence * 100).toInt()
    }
    
    /**
     * Classify acoustic scene from audio data
     * 
     * @param audioData FloatArray of audio samples (48000 samples for 3 seconds @ 16kHz)
     *                  Values should be normalized to [-1.0, 1.0]
     * @return List of scene results sorted by confidence
     */
    fun classify(audioData: FloatArray): List<SceneResult> {
        if (!libraryLoaded) {
            Log.e(TAG, "❌ Cannot classify: native library not loaded. Error: $loadError")
            return emptyList()
        }
        
        Log.d(TAG, "classify() - received ${audioData.size} audio samples")
        
        // Verify input size
        val expectedSize = requiredSampleCount
        if (audioData.size != expectedSize) {
            Log.w(TAG, "⚠️ Expected $expectedSize samples, got ${audioData.size}")
            // Pad or truncate if necessary
            val adjustedData = when {
                audioData.size < expectedSize -> {
                    // Pad with zeros
                    FloatArray(expectedSize).also { 
                        audioData.copyInto(it)
                    }
                }
                audioData.size > expectedSize -> {
                    // Truncate
                    audioData.copyOf(expectedSize)
                }
                else -> audioData
            }
            return classifyInternal(adjustedData)
        }
        
        return classifyInternal(audioData)
    }
    
    private fun classifyInternal(audioData: FloatArray): List<SceneResult> {
        // Run native classification
        val scores = nativeClassify(audioData)
        if (scores == null) {
            Log.e(TAG, "❌ Native classification failed, returning empty")
            return emptyList()
        }
        
        // Convert scores to results
        val results = SCENE_LABELS.mapIndexed { index, label ->
            SceneResult(
                scene = label,
                confidence = scores.getOrNull(index) ?: 0f,
                index = index
            )
        }.sortedByDescending { it.confidence }
        
        // Log top result
        val top = results.firstOrNull()
        if (top != null) {
            Log.d(TAG, "🏠 Top scene: ${top.scene} (${top.confidencePercent}%)")
        }
        
        return results
    }
    
    /**
     * Get top acoustic scene prediction
     */
    fun getTopScene(audioData: FloatArray): SceneResult? {
        return classify(audioData).firstOrNull()
    }
    
    /**
     * Get top scene with minimum confidence threshold
     * Returns null if top prediction is below threshold
     */
    fun getTopSceneWithThreshold(audioData: FloatArray, minConfidence: Float = 0.5f): SceneResult? {
        val top = getTopScene(audioData)
        return if (top != null && top.confidence >= minConfidence) top else null
    }
}
