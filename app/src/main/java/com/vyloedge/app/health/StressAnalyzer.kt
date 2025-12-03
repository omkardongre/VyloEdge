package com.vyloedge.app.health

import android.util.Log

/**
 * Analyzes rPPG data to determine stress and fatigue levels
 * 
 * Unlike Ojas (which shows heart rate number for medical monitoring),
 * we convert physiological signals into actionable stress/fatigue alerts
 * for accessibility and safety purposes.
 * 
 * Key Differences from Competitors:
 * - Output: Stress level (Low/Medium/High) not BPM number
 * - Purpose: Proactive safety alerts not medical monitoring
 * - Integration: Fuses with activity + audio context
 */
class StressAnalyzer {
    
    companion object {
        private const val TAG = "StressAnalyzer"
        
        // Heart rate ranges (BPM)
        private const val RESTING_HR_LOW = 60.0
        private const val RESTING_HR_HIGH = 100.0
        private const val ELEVATED_HR_THRESHOLD = 100.0
        private const val HIGH_HR_THRESHOLD = 120.0
        
        // HRV thresholds (RMSSD in ms)
        private const val HRV_LOW_STRESS = 50.0      // High HRV = Low stress
        private const val HRV_MEDIUM_STRESS = 30.0   // Medium HRV = Medium stress
        // Below 30 = High stress
        
        // Stress score weights
        private const val HR_WEIGHT = 0.4
        private const val HRV_WEIGHT = 0.6
        
        // Fatigue detection
        private const val SUSTAINED_STRESS_THRESHOLD = 70  // Stress score
        private const val SUSTAINED_STRESS_DURATION_MS = 5 * 60 * 1000L  // 5 minutes
    }
    
    // Rolling history for trend analysis
    private val stressHistory = mutableListOf<StressReading>()
    private val maxHistorySize = 60  // Keep 1 minute of readings at 1 Hz
    
    private var sustainedStressStartTime: Long? = null
    
    data class StressReading(
        val timestamp: Long,
        val heartRate: Double,
        val hrv: Double,
        val stressScore: Int
    )
    
    enum class StressLevel {
        LOW,      // Relaxed state
        MEDIUM,   // Normal/alert state
        HIGH,     // Stressed state
        UNKNOWN   // Insufficient data
    }
    
    enum class FatigueLevel {
        NONE,
        MILD,     // Consider taking a break
        MODERATE, // Should take a break
        SEVERE    // Urgent: rest needed
    }
    
    data class StressResult(
        val stressLevel: StressLevel,
        val stressScore: Int,           // 0-100
        val heartRate: Double,          // BPM (internal use)
        val hrv: Double,                // RMSSD (internal use)
        val fatigueLevel: FatigueLevel,
        val message: String,            // Human-readable message
        val shouldAlert: Boolean        // Whether to proactively alert user
    )
    
    /**
     * Analyze heart rate and HRV to determine stress level
     * 
     * @param heartRate Current heart rate in BPM
     * @param hrv Heart Rate Variability (RMSSD) in ms
     * @param activityLevel Current activity level (from activity recognition)
     * @param isLoudEnvironment Whether user is in loud environment (from audio)
     */
    fun analyze(
        heartRate: Double,
        hrv: Double,
        activityLevel: String? = null,
        isLoudEnvironment: Boolean = false
    ): StressResult {
        // Calculate stress score from HR and HRV
        val hrScore = calculateHRStressScore(heartRate, activityLevel)
        val hrvScore = calculateHRVStressScore(hrv)
        
        // Weighted combination
        var stressScore = (hrScore * HR_WEIGHT + hrvScore * HRV_WEIGHT).toInt()
        
        // Environmental adjustments
        if (isLoudEnvironment) {
            // Loud environment naturally elevates stress - account for this
            stressScore = (stressScore * 0.9).toInt()
        }
        
        // Clamp to 0-100
        stressScore = stressScore.coerceIn(0, 100)
        
        // Determine stress level
        val stressLevel = when {
            heartRate <= 0 || hrv <= 0 -> StressLevel.UNKNOWN
            stressScore < 30 -> StressLevel.LOW
            stressScore < 60 -> StressLevel.MEDIUM
            else -> StressLevel.HIGH
        }
        
        // Record reading
        val reading = StressReading(
            timestamp = System.currentTimeMillis(),
            heartRate = heartRate,
            hrv = hrv,
            stressScore = stressScore
        )
        addToHistory(reading)
        
        // Check for fatigue (sustained stress)
        val fatigueLevel = checkFatigue(stressScore)
        
        // Generate message
        val message = generateMessage(stressLevel, fatigueLevel, activityLevel)
        
        // Determine if we should alert
        val shouldAlert = shouldAlertUser(stressLevel, fatigueLevel)
        
        Log.d(TAG, "Stress analysis: HR=$heartRate, HRV=$hrv, Score=$stressScore, Level=$stressLevel")
        
        return StressResult(
            stressLevel = stressLevel,
            stressScore = stressScore,
            heartRate = heartRate,
            hrv = hrv,
            fatigueLevel = fatigueLevel,
            message = message,
            shouldAlert = shouldAlert
        )
    }
    
    /**
     * Calculate stress score from heart rate (0-100)
     * Adjusted based on activity level
     */
    private fun calculateHRStressScore(heartRate: Double, activityLevel: String?): Double {
        // Adjust thresholds based on activity
        val adjustedHighThreshold = when (activityLevel?.lowercase()) {
            "walking" -> HIGH_HR_THRESHOLD + 20
            "running" -> HIGH_HR_THRESHOLD + 50
            "cycling" -> HIGH_HR_THRESHOLD + 40
            else -> HIGH_HR_THRESHOLD  // Sitting/standing/unknown
        }
        
        return when {
            heartRate < RESTING_HR_LOW -> 10.0  // Very low HR might indicate issue
            heartRate <= RESTING_HR_HIGH -> {
                // Normal resting range = low stress
                val normalized = (heartRate - RESTING_HR_LOW) / (RESTING_HR_HIGH - RESTING_HR_LOW)
                10.0 + normalized * 20  // 10-30 range
            }
            heartRate <= ELEVATED_HR_THRESHOLD -> {
                // Slightly elevated
                30.0 + ((heartRate - RESTING_HR_HIGH) / (ELEVATED_HR_THRESHOLD - RESTING_HR_HIGH)) * 30
            }
            heartRate <= adjustedHighThreshold -> {
                // Elevated
                60.0 + ((heartRate - ELEVATED_HR_THRESHOLD) / (adjustedHighThreshold - ELEVATED_HR_THRESHOLD)) * 30
            }
            else -> 100.0  // Very high
        }
    }
    
    /**
     * Calculate stress score from HRV (0-100)
     * Lower HRV = Higher stress
     */
    private fun calculateHRVStressScore(hrv: Double): Double {
        return when {
            hrv >= HRV_LOW_STRESS -> {
                // High HRV = Low stress
                val normalized = ((hrv - HRV_LOW_STRESS) / HRV_LOW_STRESS).coerceAtMost(1.0)
                20.0 - normalized * 20  // 0-20 range
            }
            hrv >= HRV_MEDIUM_STRESS -> {
                // Medium HRV = Medium stress
                val normalized = (HRV_LOW_STRESS - hrv) / (HRV_LOW_STRESS - HRV_MEDIUM_STRESS)
                20.0 + normalized * 40  // 20-60 range
            }
            hrv > 0 -> {
                // Low HRV = High stress
                val normalized = (HRV_MEDIUM_STRESS - hrv) / HRV_MEDIUM_STRESS
                60.0 + normalized * 40  // 60-100 range
            }
            else -> 50.0  // Unknown
        }
    }
    
    /**
     * Check for fatigue based on sustained stress
     */
    private fun checkFatigue(currentStressScore: Int): FatigueLevel {
        val now = System.currentTimeMillis()
        
        if (currentStressScore >= SUSTAINED_STRESS_THRESHOLD) {
            if (sustainedStressStartTime == null) {
                sustainedStressStartTime = now
            }
            
            val duration = now - (sustainedStressStartTime ?: now)
            
            return when {
                duration >= SUSTAINED_STRESS_DURATION_MS * 3 -> FatigueLevel.SEVERE
                duration >= SUSTAINED_STRESS_DURATION_MS * 2 -> FatigueLevel.MODERATE
                duration >= SUSTAINED_STRESS_DURATION_MS -> FatigueLevel.MILD
                else -> FatigueLevel.NONE
            }
        } else {
            // Reset if stress drops
            sustainedStressStartTime = null
            return FatigueLevel.NONE
        }
    }
    
    /**
     * Generate human-readable message for TTS
     */
    private fun generateMessage(
        stressLevel: StressLevel,
        fatigueLevel: FatigueLevel,
        activityLevel: String?
    ): String {
        // Fatigue takes priority
        if (fatigueLevel != FatigueLevel.NONE) {
            return when (fatigueLevel) {
                FatigueLevel.MILD -> "I notice you might be getting tired. Consider taking a short break soon."
                FatigueLevel.MODERATE -> "You seem fatigued. I recommend taking a break to rest."
                FatigueLevel.SEVERE -> "You appear very fatigued. Please take a rest for your well-being."
                else -> ""
            }
        }
        
        // Stress messages
        return when (stressLevel) {
            StressLevel.HIGH -> {
                if (activityLevel?.lowercase() in listOf("walking", "running")) {
                    "Your stress level seems elevated. Take a moment to breathe if you can."
                } else {
                    "You seem stressed. Would you like me to suggest some relaxation tips?"
                }
            }
            StressLevel.MEDIUM -> "You're doing well. Your stress level is normal."
            StressLevel.LOW -> "You appear relaxed. Great job!"
            StressLevel.UNKNOWN -> "I'm still calibrating. Please hold steady for a moment."
        }
    }
    
    /**
     * Determine if we should proactively alert the user
     */
    private fun shouldAlertUser(stressLevel: StressLevel, fatigueLevel: FatigueLevel): Boolean {
        return fatigueLevel != FatigueLevel.NONE || stressLevel == StressLevel.HIGH
    }
    
    /**
     * Add reading to history, maintaining max size
     */
    private fun addToHistory(reading: StressReading) {
        stressHistory.add(reading)
        while (stressHistory.size > maxHistorySize) {
            stressHistory.removeAt(0)
        }
    }
    
    /**
     * Get stress trend (increasing, stable, decreasing)
     */
    fun getStressTrend(): String {
        if (stressHistory.size < 10) return "insufficient_data"
        
        val recent = stressHistory.takeLast(10).map { it.stressScore }
        val older = stressHistory.dropLast(10).takeLast(10).map { it.stressScore }
        
        if (older.isEmpty()) return "stable"
        
        val recentAvg = recent.average()
        val olderAvg = older.average()
        
        return when {
            recentAvg > olderAvg + 10 -> "increasing"
            recentAvg < olderAvg - 10 -> "decreasing"
            else -> "stable"
        }
    }
    
    /**
     * Reset analyzer state
     */
    fun reset() {
        stressHistory.clear()
        sustainedStressStartTime = null
    }
}
