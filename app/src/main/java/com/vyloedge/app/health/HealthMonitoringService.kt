package com.vyloedge.app.health

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.*

/**
 * Health Monitoring Service
 * 
 * Provides passive health insights using on-device AI:
 * - Activity tracking with health context
 * - Cough detection (respiratory health awareness)
 * - Sedentary reminders
 * - Sleep quality estimation
 * - Daily health summary
 * 
 * All processing happens on-device for privacy
 */
class HealthMonitoringService(private val context: Context) {
    
    companion object {
        private const val TAG = "HealthMonitoring"
        
        // Activity MET values for calorie estimation
        val ACTIVITY_MET = mapOf(
            "sitting" to 1.3f,
            "standing" to 1.8f,
            "walking" to 3.5f,
            "running" to 8.0f,
            "cycling" to 6.0f,
            "driving" to 1.5f,
            "lying" to 1.0f
        )
        
        // Sedentary threshold
        const val SEDENTARY_REMINDER_MINUTES = 45
        
        // Cough tracking
        const val COUGH_CONCERN_THRESHOLD = 10 // coughs per hour
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private val _dailySummary = MutableStateFlow(DailyHealthSummary())
    val dailySummary: StateFlow<DailyHealthSummary> = _dailySummary.asStateFlow()
    
    private val _currentHealthStatus = MutableStateFlow(HealthStatus.NORMAL)
    val currentHealthStatus: StateFlow<HealthStatus> = _currentHealthStatus.asStateFlow()
    
    private val _sedentaryAlert = MutableStateFlow(false)
    val sedentaryAlert: StateFlow<Boolean> = _sedentaryAlert.asStateFlow()
    
    // Activity tracking
    private var lastActivityTime = System.currentTimeMillis()
    private var lastActivity = "sitting"
    private var sedentaryStartTime = System.currentTimeMillis()
    
    // Cough tracking
    private val coughTimestamps = mutableListOf<Long>()
    
    // Sleep tracking
    private var sleepStartTime: Long? = null
    private var sleepEndTime: Long? = null
    
    // Daily stats
    private var dailySteps = 0
    private var dailyActiveMinutes = 0
    private var dailyCalories = 0f
    
    private var sedentaryCheckJob: Job? = null
    
    /**
     * Enable/disable health monitoring
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        if (enabled) {
            startSedentaryMonitoring()
        } else {
            sedentaryCheckJob?.cancel()
        }
        Log.i(TAG, "Health monitoring ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Process activity classification
     */
    fun processActivity(activity: String, confidence: Float) {
        if (!_isEnabled.value) return
        if (confidence < 0.6f) return
        
        val currentTime = System.currentTimeMillis()
        val normalizedActivity = activity.lowercase()
        
        // Calculate duration of previous activity
        val durationMs = currentTime - lastActivityTime
        val durationMinutes = (durationMs / 60000).toInt()
        
        // Update daily stats
        updateDailyStats(lastActivity, durationMinutes)
        
        // Check for sedentary behavior
        if (isSedentaryActivity(normalizedActivity)) {
            if (!isSedentaryActivity(lastActivity)) {
                sedentaryStartTime = currentTime
            }
        } else {
            sedentaryStartTime = currentTime
            _sedentaryAlert.value = false
        }
        
        lastActivityTime = currentTime
        lastActivity = normalizedActivity
        
        // Update summary
        updateDailySummary()
        
        Log.d(TAG, "Activity: $normalizedActivity, duration: $durationMinutes min")
    }
    
    private fun isSedentaryActivity(activity: String): Boolean {
        return activity in setOf("sitting", "lying", "standing")
    }
    
    private fun updateDailyStats(activity: String, durationMinutes: Int) {
        if (durationMinutes <= 0) return
        
        // Estimate calories burned
        val met = ACTIVITY_MET[activity] ?: 1.5f
        val caloriesPerMinute = met * 0.0175f * 70f // Assume 70kg body weight
        dailyCalories += caloriesPerMinute * durationMinutes
        
        // Track active minutes (MET > 3.0)
        if (met > 3.0f) {
            dailyActiveMinutes += durationMinutes
        }
        
        // Estimate steps for walking/running
        if (activity == "walking") {
            dailySteps += durationMinutes * 100 // ~100 steps per minute
        } else if (activity == "running") {
            dailySteps += durationMinutes * 150 // ~150 steps per minute
        }
    }
    
    /**
     * Start sedentary monitoring
     */
    private fun startSedentaryMonitoring() {
        sedentaryCheckJob?.cancel()
        sedentaryCheckJob = scope.launch {
            while (isActive && _isEnabled.value) {
                delay(60000) // Check every minute
                
                val sedentaryMinutes = ((System.currentTimeMillis() - sedentaryStartTime) / 60000).toInt()
                
                if (sedentaryMinutes >= SEDENTARY_REMINDER_MINUTES && !_sedentaryAlert.value) {
                    _sedentaryAlert.value = true
                    Log.i(TAG, "⚠️ Sedentary alert: $sedentaryMinutes minutes without movement")
                }
            }
        }
    }
    
    /**
     * Dismiss sedentary alert
     */
    fun dismissSedentaryAlert() {
        _sedentaryAlert.value = false
        sedentaryStartTime = System.currentTimeMillis()
    }
    
    /**
     * Process cough detection from audio
     */
    fun processCoughDetection(isCough: Boolean, confidence: Float) {
        if (!_isEnabled.value) return
        if (!isCough || confidence < 0.7f) return
        
        val currentTime = System.currentTimeMillis()
        coughTimestamps.add(currentTime)
        
        // Remove old coughs (older than 1 hour)
        val oneHourAgo = currentTime - 3600000
        coughTimestamps.removeAll { it < oneHourAgo }
        
        // Check if cough frequency is concerning
        if (coughTimestamps.size >= COUGH_CONCERN_THRESHOLD) {
            _currentHealthStatus.value = HealthStatus.ATTENTION_NEEDED
            Log.w(TAG, "⚠️ Frequent coughing detected: ${coughTimestamps.size} in last hour")
        }
        
        // Update summary
        _dailySummary.update { it.copy(coughCount = it.coughCount + 1) }
        
        Log.d(TAG, "Cough detected. Total in last hour: ${coughTimestamps.size}")
    }
    
    /**
     * Start sleep tracking
     */
    fun startSleepTracking() {
        sleepStartTime = System.currentTimeMillis()
        Log.i(TAG, "Sleep tracking started")
    }
    
    /**
     * End sleep tracking
     */
    fun endSleepTracking() {
        sleepEndTime = System.currentTimeMillis()
        
        sleepStartTime?.let { start ->
            val durationHours = (sleepEndTime!! - start) / 3600000f
            _dailySummary.update { it.copy(sleepHours = durationHours) }
            
            // Evaluate sleep quality
            val quality = when {
                durationHours >= 7f && durationHours <= 9f -> SleepQuality.GOOD
                durationHours >= 6f -> SleepQuality.FAIR
                else -> SleepQuality.POOR
            }
            
            Log.i(TAG, "Sleep ended: ${durationHours}h, quality: $quality")
        }
        
        sleepStartTime = null
        sleepEndTime = null
    }
    
    /**
     * Update daily summary
     */
    private fun updateDailySummary() {
        _dailySummary.update {
            it.copy(
                steps = dailySteps,
                activeMinutes = dailyActiveMinutes,
                caloriesBurned = dailyCalories.toInt(),
                lastActivity = lastActivity,
                lastUpdate = System.currentTimeMillis()
            )
        }
    }
    
    /**
     * Get health insights using LLM
     */
    suspend fun getHealthInsights(llmAnalyzer: suspend (String) -> String): String {
        val summary = _dailySummary.value
        
        val prompt = """
Based on today's health data:
- Steps: ${summary.steps}
- Active minutes: ${summary.activeMinutes}
- Calories burned: ${summary.caloriesBurned}
- Sleep: ${summary.sleepHours}h
- Coughs: ${summary.coughCount}
- Current activity: ${summary.lastActivity}

Provide a brief (2-3 sentences) personalized health tip. Be encouraging but mention any concerns.
        """.trimIndent()
        
        return try {
            llmAnalyzer(prompt)
        } catch (e: Exception) {
            generateBasicInsight(summary)
        }
    }
    
    private fun generateBasicInsight(summary: DailyHealthSummary): String {
        val insights = mutableListOf<String>()
        
        if (summary.steps < 5000) {
            insights.add("Try to get more steps today - aim for 10,000!")
        }
        
        if (summary.activeMinutes < 30) {
            insights.add("Consider adding some physical activity to your day.")
        }
        
        if (summary.coughCount > 5) {
            insights.add("You've been coughing frequently. Stay hydrated and rest.")
        }
        
        if (summary.sleepHours > 0 && summary.sleepHours < 7) {
            insights.add("You might not have gotten enough sleep. Aim for 7-9 hours.")
        }
        
        return if (insights.isEmpty()) {
            "You're doing great! Keep up the healthy habits."
        } else {
            insights.joinToString(" ")
        }
    }
    
    /**
     * Reset daily stats (call at midnight)
     */
    fun resetDailyStats() {
        dailySteps = 0
        dailyActiveMinutes = 0
        dailyCalories = 0f
        coughTimestamps.clear()
        _dailySummary.value = DailyHealthSummary()
        _currentHealthStatus.value = HealthStatus.NORMAL
        Log.i(TAG, "Daily health stats reset")
    }
    
    private inline fun <T> MutableStateFlow<T>.update(transform: (T) -> T) {
        value = transform(value)
    }
    
    fun release() {
        scope.cancel()
        sedentaryCheckJob?.cancel()
    }
}

/**
 * Daily health summary
 */
data class DailyHealthSummary(
    val steps: Int = 0,
    val activeMinutes: Int = 0,
    val caloriesBurned: Int = 0,
    val sleepHours: Float = 0f,
    val coughCount: Int = 0,
    val lastActivity: String = "unknown",
    val lastUpdate: Long = System.currentTimeMillis()
)

/**
 * Overall health status
 */
enum class HealthStatus {
    NORMAL,
    ATTENTION_NEEDED,
    URGENT
}

/**
 * Sleep quality
 */
enum class SleepQuality {
    GOOD,
    FAIR,
    POOR
}
