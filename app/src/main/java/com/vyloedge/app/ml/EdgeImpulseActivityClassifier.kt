package com.vyloedge.app.ml

import android.util.Log

/**
 * Edge Impulse Activity Classifier
 * 
 * Placeholder for Edge Impulse activity recognition model
 * Model will be trained on Edge Impulse Studio and exported as .aar
 * 
 * Expected activities: walking, running, sitting, standing, driving, lying
 */
class EdgeImpulseActivityClassifier {
    
    companion object {
        private const val TAG = "ActivityClassifier"
        
        init {
            try {
                System.loadLibrary("vyloedge_activity")
                Log.i(TAG, "✅ Activity classifier native library loaded")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "❌ Failed to load native library", e)
                throw e
            }
        }
    }
    
    // Native methods
    private external fun nativeClassify(imuData: FloatArray): FloatArray?
    private external fun getSampleCount(): Int
    private external fun getFrequency(): Int
    private external fun getLabels(): Array<String>
    
    // Get activity labels from model
    val ACTIVITY_LABELS: Array<String> by lazy {
        try {
            getLabels()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get labels from model", e)
            arrayOf("laying", "sitting", "standing", "walking", "walking_downstairs", "walking_upstairs")
        }
    }
    
    /**
     * Classification result for activity
     */
    data class ActivityResult(
        val activity: String,
        val confidence: Float,
        val index: Int
    )
    
    /**
     * Classify activity from IMU data
     * 
     * @param imuData FloatArray of IMU samples (200 samples * 6 features = 1200 floats)
     * @return List of activity results sorted by confidence
     */
    fun classify(imuData: FloatArray): List<ActivityResult> {
        Log.d(TAG, "classify() - received ${imuData.size} IMU samples")
        
        // Verify input size
        val expectedSize = try { getSampleCount() } catch (e: Exception) { 1200 }
        if (imuData.size != expectedSize) {
            Log.w(TAG, "⚠️ Expected $expectedSize samples, got ${imuData.size}")
        }
        
        // Run native classification
        val scores = nativeClassify(imuData)
        if (scores == null) {
            Log.e(TAG, "❌ Native classification failed, returning empty")
            return emptyList()
        }
        
        // Convert scores to results
        val results = ACTIVITY_LABELS.mapIndexed { index, label ->
            ActivityResult(
                activity = label,
                confidence = scores.getOrNull(index) ?: 0f,
                index = index
            )
        }.sortedByDescending { it.confidence }
        
        // Log top result
        val top = results.firstOrNull()
        if (top != null) {
            val confidencePercent = (top.confidence * 100).toInt()
            Log.d(TAG, "🏃 Top activity: ${top.activity} ($confidencePercent%)")
        }
        
        return results
    }
    
    /**
     * Get top activity prediction
     */
    fun getTopActivity(imuData: FloatArray): ActivityResult? {
        return classify(imuData).firstOrNull()
    }
    
    // TODO: Add native methods for actual Edge Impulse model
    // private external fun nativeClassify(imuData: FloatArray): FloatArray?
}
