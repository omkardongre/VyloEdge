package com.vyloedge.app.ml

import android.util.Log

/**
 * Edge Impulse Audio Classifier
 * Wrapper for native C++ audio classification model
 */
class EdgeImpulseClassifier {
    
    companion object {
        private const val TAG = "EdgeImpulseClassifier"
        
        init {
            try {
                System.loadLibrary("vyloedge_audio_classifier")
                Log.i(TAG, "Native library loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load native library", e)
            }
        }
    }
    
    // Native method declarations
    private external fun nativeGetLabel(index: Int): String
    private external fun nativeGetLabelCount(): Int
    private external fun nativeClassify(audioData: FloatArray): FloatArray?
    private external fun nativeGetFrequency(): Int
    private external fun nativeGetSampleCount(): Int
    
    /**
     * Classification result
     */
    data class ClassificationResult(
        val label: String,
        val score: Float,
        val index: Int
    )
    
    /**
     * Get all class labels
     */
    fun getLabels(): List<String> {
        val count = nativeGetLabelCount()
        return (0 until count).map { nativeGetLabel(it) }
    }
    
    /**
     * Get number of classes
     */
    fun getLabelCount(): Int = nativeGetLabelCount()
    
    /**
     * Get model sample rate (Hz)
     */
    fun getFrequency(): Int = nativeGetFrequency()
    
    /**
     * Get required number of audio samples
     */
    fun getSampleCount(): Int = nativeGetSampleCount()
    
    /**
     * Classify audio data
     * 
     * @param audioData Float array of audio samples
     * @return List of classification results sorted by score (highest first)
     */
    fun classify(audioData: FloatArray): List<ClassificationResult> {
        try {
            val scores = nativeClassify(audioData)
            
            if (scores == null) {
                Log.e(TAG, "Classification failed - native method returned null")
                return emptyList()
            }
            
            val labels = getLabels()
            val results = scores.mapIndexed { index, score ->
                ClassificationResult(
                    label = labels.getOrElse(index) { "unknown_$index" },
                    score = score,
                    index = index
                )
            }
            
            // Sort by score descending
            return results.sortedByDescending { it.score }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during classification", e)
            return emptyList()
        }
    }
    
    /**
     * Get top prediction
     */
    fun getTopPrediction(audioData: FloatArray): ClassificationResult? {
        return classify(audioData).firstOrNull()
    }
}
