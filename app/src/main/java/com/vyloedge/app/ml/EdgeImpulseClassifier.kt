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
                System.loadLibrary("vyloedge_audio_v2")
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
     * Run classification on audio data
     * 
     * @param audioData Float array of audio samples
     * @return List of classification results sorted by confidence (highest first)
     */
    fun classify(audioData: FloatArray): List<ClassificationResult> {
        Log.d(TAG, "📊 classify() START - received ${audioData.size} samples")
        Log.d(TAG, "📊 First 5 samples: [${audioData.take(5).joinToString(", ") { "%.4f".format(it) }}]")
        Log.d(TAG, "📊 Min: %.4f, Max: %.4f, Avg: %.4f".format(
            audioData.minOrNull() ?: 0f,
            audioData.maxOrNull() ?: 0f,
            audioData.average().toFloat()
        ))
        
        try {
            Log.d(TAG, "📊 Calling nativeClassify()...")
            val scores = nativeClassify(audioData)
            
            if (scores == null) {
                Log.e(TAG, "❌ nativeClassify() returned NULL!")
                return emptyList()
            }
            
            Log.d(TAG, "✅ nativeClassify() returned ${scores.size} scores")
            
            val labels = getLabels()
            val results = labels.mapIndexed { index, label ->
                ClassificationResult(label, scores[index], index)
            }.sortedByDescending { it.score }
            
            Log.d(TAG, "📊 Top 3 results:")
            results.take(3).forEach { result ->
                Log.d(TAG, "   ${result.label}: ${(result.score * 100).toInt()}%")
            }
            
            return results
            
        } catch (e: Exception) {
            Log.e(TAG, "❌ Exception in classify(): ${e.message}", e)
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
