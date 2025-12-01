package com.vyloedge.app.intelligence

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.*

/**
 * Proactive AI Assistant
 * 
 * Combines all multimodal context to provide intelligent, proactive assistance:
 * - Context-aware suggestions based on activity, time, location, and environment
 * - Anomaly detection (unusual patterns in routine)
 * - Smart notifications (filter based on context)
 * - Predictive actions (anticipate user needs)
 * 
 * This is the "brain" that makes VyloEdge truly intelligent.
 */
class ProactiveAssistant(private val context: Context) {
    
    companion object {
        private const val TAG = "ProactiveAssistant"
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isEnabled = MutableStateFlow(true)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private val _currentSuggestion = MutableStateFlow<ProactiveSuggestion?>(null)
    val currentSuggestion: StateFlow<ProactiveSuggestion?> = _currentSuggestion.asStateFlow()
    
    private val _contextInsight = MutableStateFlow("")
    val contextInsight: StateFlow<String> = _contextInsight.asStateFlow()
    
    // Current context state
    private var currentActivity = "unknown"
    private var currentLocation = "unknown"
    private var currentAcousticScene = "unknown"
    private var currentTimeOfDay = TimeOfDay.AFTERNOON
    private var visibleObjects = listOf<String>()
    private var recentSounds = listOf<String>()
    
    // Pattern learning (simplified)
    private val activityPatterns = mutableMapOf<String, MutableList<Long>>()
    
    // Track dismissed suggestions to prevent re-showing
    private val dismissedSuggestions = mutableMapOf<String, Long>()
    private val dismissCooldownMs = 30 * 60 * 1000L  // 30 minutes cooldown after dismiss
    
    /**
     * Update context from all sensors
     */
    fun updateContext(
        activity: String? = null,
        location: String? = null,
        acousticScene: String? = null,
        objects: List<String>? = null,
        sounds: List<String>? = null
    ) {
        activity?.let { currentActivity = it }
        location?.let { currentLocation = it }
        acousticScene?.let { currentAcousticScene = it }
        objects?.let { visibleObjects = it }
        sounds?.let { recentSounds = it }
        
        currentTimeOfDay = getCurrentTimeOfDay()
        
        // Record activity pattern
        activity?.let {
            val timestamps = activityPatterns.getOrPut(it) { mutableListOf() }
            timestamps.add(System.currentTimeMillis())
            // Keep only last 100 entries
            if (timestamps.size > 100) timestamps.removeAt(0)
        }
        
        // Generate proactive suggestions
        generateProactiveSuggestion()
    }
    
    /**
     * Generate proactive suggestion based on current context
     */
    private fun generateProactiveSuggestion() {
        if (!_isEnabled.value) return
        
        val suggestion = when {
            // Morning routine
            currentTimeOfDay == TimeOfDay.MORNING && currentActivity == "lying" -> {
                ProactiveSuggestion(
                    type = SuggestionType.ROUTINE,
                    title = "Good morning!",
                    message = "Would you like to hear today's weather and schedule?",
                    action = "morning_briefing",
                    icon = "☀️"
                )
            }
            
            // Sedentary detection
            currentActivity == "sitting" && hasBeenSedentaryTooLong() -> {
                ProactiveSuggestion(
                    type = SuggestionType.HEALTH,
                    title = "Time to move!",
                    message = "You've been sitting for a while. A short walk can boost your energy.",
                    action = "suggest_walk",
                    icon = "🚶"
                )
            }
            
            // Doorbell response
            "doorbell" in recentSounds && currentActivity in setOf("sitting", "lying") -> {
                ProactiveSuggestion(
                    type = SuggestionType.ALERT,
                    title = "Someone at the door",
                    message = "I heard the doorbell. Would you like me to describe who's there?",
                    action = "check_door",
                    icon = "🚪"
                )
            }
            
            // Driving safety
            currentActivity == "driving" -> {
                ProactiveSuggestion(
                    type = SuggestionType.SAFETY,
                    title = "Drive safely",
                    message = "I'll handle notifications and read important messages aloud.",
                    action = "driving_mode",
                    icon = "🚗"
                )
            }
            
            // Meeting context
            currentAcousticScene == "office" && "speech" in recentSounds -> {
                ProactiveSuggestion(
                    type = SuggestionType.CONTEXT,
                    title = "Meeting detected",
                    message = "It sounds like you're in a meeting. Should I silence notifications?",
                    action = "meeting_mode",
                    icon = "💼"
                )
            }
            
            // Nighttime
            currentTimeOfDay == TimeOfDay.NIGHT && currentActivity != "lying" -> {
                ProactiveSuggestion(
                    type = SuggestionType.HEALTH,
                    title = "Getting late",
                    message = "It's getting late. Getting enough sleep is important for your health.",
                    action = "suggest_sleep",
                    icon = "🌙"
                )
            }
            
            // Kitchen context
            "kitchen" in currentLocation.lowercase() || visibleObjects.any { it in setOf("stove", "oven", "microwave") } -> {
                ProactiveSuggestion(
                    type = SuggestionType.CONTEXT,
                    title = "Cooking mode",
                    message = "Need help with recipes or cooking timers?",
                    action = "cooking_assistant",
                    icon = "👨‍🍳"
                )
            }
            
            // Baby crying
            "baby_cry" in recentSounds -> {
                ProactiveSuggestion(
                    type = SuggestionType.ALERT,
                    title = "Baby needs attention",
                    message = "I hear the baby crying. Would you like me to start a timer?",
                    action = "baby_alert",
                    icon = "👶"
                )
            }
            
            // Exercise encouragement
            currentActivity == "running" || currentActivity == "walking" -> {
                ProactiveSuggestion(
                    type = SuggestionType.HEALTH,
                    title = "Great job!",
                    message = "Keep up the good work! Want me to play some workout music?",
                    action = "workout_music",
                    icon = "💪"
                )
            }
            
            else -> null
        }
        
        suggestion?.let {
            // Check if this suggestion is on cooldown (was dismissed recently)
            if (isOnCooldown(it.action)) {
                Log.d(TAG, "Suggestion ${it.action} is on cooldown, skipping")
                return
            }
            _currentSuggestion.value = it
            Log.i(TAG, "Proactive suggestion: ${it.title}")
        }
    }
    
    private fun hasBeenSedentaryTooLong(): Boolean {
        val sittingTimes = activityPatterns["sitting"] ?: return false
        if (sittingTimes.isEmpty()) return false
        
        val now = System.currentTimeMillis()
        val recentSitting = sittingTimes.filter { now - it < 3600000 } // Last hour
        
        return recentSitting.size > 30 // More than 30 samples in an hour
    }
    
    private fun getCurrentTimeOfDay(): TimeOfDay {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> TimeOfDay.MORNING
            in 12..17 -> TimeOfDay.AFTERNOON
            in 18..21 -> TimeOfDay.EVENING
            else -> TimeOfDay.NIGHT
        }
    }
    
    /**
     * Dismiss current suggestion and add to cooldown
     */
    fun dismissSuggestion() {
        val current = _currentSuggestion.value
        if (current != null) {
            // Track dismissed suggestion to prevent re-showing
            dismissedSuggestions[current.action] = System.currentTimeMillis()
            Log.i(TAG, "Dismissed suggestion: ${current.action}, cooldown for 30 minutes")
        }
        _currentSuggestion.value = null
    }
    
    /**
     * Check if a suggestion action is on cooldown
     */
    private fun isOnCooldown(action: String): Boolean {
        val dismissTime = dismissedSuggestions[action] ?: return false
        val elapsed = System.currentTimeMillis() - dismissTime
        return elapsed < dismissCooldownMs
    }
    
    /**
     * Execute suggestion action
     */
    fun executeSuggestionAction(action: String): String {
        Log.i(TAG, "Executing action: $action")
        
        return when (action) {
            "morning_briefing" -> "Let me check today's weather and your schedule..."
            "suggest_walk" -> "Set a reminder to take a 5-minute walking break."
            "check_door" -> "Activating camera to show who's at the door."
            "driving_mode" -> "Driving mode activated. I'll read important messages aloud."
            "meeting_mode" -> "Meeting mode activated. Notifications silenced."
            "suggest_sleep" -> "Good night! I'll set your alarm for tomorrow."
            "cooking_assistant" -> "What would you like to cook? I can help with recipes and timers."
            "baby_alert" -> "Starting a timer. Let me know if you need anything."
            "workout_music" -> "Playing your workout playlist."
            else -> "Action completed."
        }
    }
    
    /**
     * Generate context-aware LLM prompt enhancement
     */
    fun getContextPromptEnhancement(): String {
        val timeStr = when (currentTimeOfDay) {
            TimeOfDay.MORNING -> "morning"
            TimeOfDay.AFTERNOON -> "afternoon"
            TimeOfDay.EVENING -> "evening"
            TimeOfDay.NIGHT -> "night"
        }
        
        return """
Current Context:
- Time: $timeStr
- Activity: $currentActivity
- Environment: $currentAcousticScene
- Nearby objects: ${visibleObjects.take(5).joinToString(", ").ifEmpty { "none detected" }}
- Recent sounds: ${recentSounds.take(3).joinToString(", ").ifEmpty { "quiet" }}

Consider this context when responding. Be helpful, concise, and proactive.
        """.trimIndent()
    }
    
    /**
     * Detect anomalies in user routine
     */
    fun detectRoutineAnomaly(): AnomalyResult? {
        // Simple anomaly detection based on typical patterns
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        
        // Example: User usually walks in morning but hasn't today
        if (hour in 8..10) {
            val morningWalks = activityPatterns["walking"]?.filter {
                val cal = Calendar.getInstance().apply { timeInMillis = it }
                cal.get(Calendar.HOUR_OF_DAY) in 6..10
            }?.size ?: 0
            
            if (morningWalks > 5 && currentActivity == "sitting") {
                return AnomalyResult(
                    type = "routine_change",
                    message = "You usually take a morning walk around this time.",
                    confidence = 0.7f
                )
            }
        }
        
        return null
    }
    
    fun release() {
        scope.cancel()
    }
}

/**
 * Time of day categories
 */
enum class TimeOfDay {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT
}

/**
 * Proactive suggestion
 */
data class ProactiveSuggestion(
    val type: SuggestionType,
    val title: String,
    val message: String,
    val action: String,
    val icon: String
)

/**
 * Suggestion types
 */
enum class SuggestionType {
    ROUTINE,    // Daily routine related
    HEALTH,     // Health and wellness
    SAFETY,     // Safety related
    ALERT,      // Important alert
    CONTEXT     // Context-aware help
}

/**
 * Anomaly detection result
 */
data class AnomalyResult(
    val type: String,
    val message: String,
    val confidence: Float
)
