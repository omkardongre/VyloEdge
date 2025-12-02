package com.vyloedge.app.intelligence

import android.util.Log
import com.vyloedge.app.context.ContextManager
import com.vyloedge.app.context.UserContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Context Fusion Engine
 * 
 * Combines data from all 4 Edge Impulse models to create unified context:
 * - Audio Events (ClassificationService)
 * - Activity Recognition (ActivityRecognitionService)
 * - Acoustic Scene (AcousticSceneService)
 * - Gesture Control (GestureRecognitionService)
 * 
 * Integrates with ProactiveAssistant for intelligent suggestions.
 */
class ContextFusionEngine(
    private val contextManager: ContextManager,
    private val proactiveAssistant: ProactiveAssistant? = null
) {
    companion object {
        private const val TAG = "ContextFusion"
        private const val FUSION_INTERVAL_MS = 2000L  // Fuse every 2 seconds
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var fusionJob: Job? = null
    
    private val _fusedContext = MutableStateFlow<FusedContext?>(null)
    val fusedContext: StateFlow<FusedContext?> = _fusedContext.asStateFlow()
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    // Sound priority mapping
    private val emergencySounds = setOf("siren", "alarm", "glass_breaking")
    private val attentionSounds = setOf("doorbell", "baby_cry")
    
    // Recent sounds with timestamps for deduplication
    private val recentSoundTimestamps = mutableMapOf<String, Long>()
    private val soundCooldownMs = 30_000L  // Don't repeat same sound within 30 seconds
    
    // Track last suggestion to prevent spam
    private var lastSuggestionKey: String? = null
    private var lastSuggestionTime: Long = 0
    private val suggestionCooldownMs = 60_000L  // Don't repeat same suggestion within 60 seconds
    
    /**
     * Start continuous context fusion
     */
    fun start() {
        if (_isRunning.value) {
            Log.d(TAG, "Fusion already running")
            return
        }
        
        _isRunning.value = true
        fusionJob = scope.launch {
            Log.i(TAG, "Context fusion started")
            
            while (isActive && _isRunning.value) {
                try {
                    val fused = fuseContext()
                    _fusedContext.value = fused
                    
                    // Update ProactiveAssistant with fused context
                    proactiveAssistant?.updateContext(
                        activity = fused.userActivity,
                        acousticScene = fused.acousticScene,
                        sounds = fused.detectedSounds.map { it.label }
                    )
                    
                    if (fused.fusionSuggestion != null) {
                        Log.i(TAG, "Fusion suggestion: ${fused.fusionSuggestion.title}")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Fusion error: ${e.message}", e)
                }
                
                delay(FUSION_INTERVAL_MS)
            }
        }
    }
    
    /**
     * Stop context fusion
     */
    fun stop() {
        Log.i(TAG, "Stopping context fusion")
        _isRunning.value = false
        fusionJob?.cancel()
        fusionJob = null
    }
    
    /**
     * Perform single context fusion
     */
    fun fuseContext(): FusedContext {
        val userContext = contextManager.getCurrentContext()
        
        // Determine environment from acoustic scene
        val environment = determineEnvironment(userContext)
        
        // Process detected sounds with priority
        val detectedSounds = processSounds(userContext.recentSounds)
        
        // Generate context summary
        val summary = generateSummary(userContext, environment, detectedSounds)
        
        // Generate proactive suggestion if needed
        val suggestion = generateSuggestion(environment, userContext, detectedSounds)
        
        // Calculate overall confidence
        val confidence = calculateConfidence(userContext, detectedSounds)
        
        return FusedContext(
            environment = environment,
            userActivity = userContext.currentActivity ?: "unknown",
            activityConfidence = 0.8f,  // TODO: Get from service
            detectedSounds = detectedSounds,
            acousticScene = userContext.acousticScene,
            currentGesture = null,  // Updated separately via gesture service
            contextSummary = summary,
            fusionSuggestion = suggestion,
            overallConfidence = confidence
        )
    }
    
    /**
     * Determine environment type from acoustic scene and sounds
     */
    private fun determineEnvironment(context: UserContext): EnvironmentType {
        val scene = context.acousticScene
        val sounds = context.recentSounds
        
        // Check for vehicle-specific indicators
        if (scene == "car" || sounds.any { it == "siren" && scene == "car" }) {
            return EnvironmentType.IN_VEHICLE
        }
        
        // Check for busy indoor (speech detected in indoor)
        if (scene == "indoor" && sounds.any { it == "speech" }) {
            return EnvironmentType.INDOOR_BUSY
        }
        
        return EnvironmentType.fromAcousticScene(scene)
    }
    
    /**
     * Process sounds and assign priorities
     */
    private fun processSounds(sounds: List<String>): List<DetectedSound> {
        val now = System.currentTimeMillis()
        
        return sounds.mapNotNull { sound ->
            // Check cooldown to avoid duplicate alerts
            val lastSeen = recentSoundTimestamps[sound]
            if (lastSeen != null && (now - lastSeen) < soundCooldownMs) {
                return@mapNotNull null
            }
            
            recentSoundTimestamps[sound] = now
            
            val priority = when {
                sound in emergencySounds -> SoundPriority.EMERGENCY
                sound in attentionSounds -> SoundPriority.ATTENTION
                else -> SoundPriority.INFORMATIONAL
            }
            
            DetectedSound(
                label = sound,
                confidence = 0.85f,  // TODO: Get actual confidence
                priority = priority,
                timestamp = now
            )
        }
    }
    
    /**
     * Generate human-readable context summary
     */
    private fun generateSummary(
        context: UserContext,
        environment: EnvironmentType,
        sounds: List<DetectedSound>
    ): String {
        val parts = mutableListOf<String>()
        
        // Activity
        context.currentActivity?.let { activity ->
            parts.add("User is $activity")
        }
        
        // Environment
        val envStr = when (environment) {
            EnvironmentType.INDOOR_QUIET -> "in a quiet indoor space"
            EnvironmentType.INDOOR_BUSY -> "in a busy indoor space"
            EnvironmentType.OUTDOOR_STREET -> "outdoors on the street"
            EnvironmentType.IN_VEHICLE -> "in a vehicle"
            EnvironmentType.TRANSIT -> "in transit"
            EnvironmentType.UNKNOWN -> ""
        }
        if (envStr.isNotEmpty()) {
            parts.add(envStr)
        }
        
        // Sounds
        val importantSounds = sounds.filter { it.priority != SoundPriority.INFORMATIONAL }
        if (importantSounds.isNotEmpty()) {
            parts.add("detected: ${importantSounds.joinToString(", ") { it.label }}")
        }
        
        return if (parts.isEmpty()) {
            "Monitoring environment..."
        } else {
            parts.joinToString(", ")
        }
    }
    
    /**
     * Generate proactive suggestion based on context
     * Includes cooldown to prevent spam
     */
    private fun generateSuggestion(
        environment: EnvironmentType,
        context: UserContext,
        sounds: List<DetectedSound>
    ): FusionSuggestion? {
        // Check for emergency sounds first
        val emergencySound = sounds.find { it.priority == SoundPriority.EMERGENCY }
        if (emergencySound != null) {
            val suggestion = createEmergencySuggestion(emergencySound, environment)
            return applySuggestionCooldown(suggestion, emergencySound.label)
        }
        
        // Check for attention sounds
        val attentionSound = sounds.find { it.priority == SoundPriority.ATTENTION }
        if (attentionSound != null) {
            val suggestion = createAttentionSuggestion(attentionSound, context)
            return applySuggestionCooldown(suggestion, attentionSound.label)
        }
        
        // Activity-based suggestions (no sound required)
        val activitySuggestion = generateActivitySuggestion(context.currentActivity, environment)
        if (activitySuggestion != null) {
            return applySuggestionCooldown(activitySuggestion, "activity_${context.currentActivity}")
        }
        
        return null
    }
    
    /**
     * Apply cooldown to prevent suggestion spam
     */
    private fun applySuggestionCooldown(suggestion: FusionSuggestion, key: String): FusionSuggestion? {
        val now = System.currentTimeMillis()
        
        // Check if same suggestion was shown recently
        if (key == lastSuggestionKey && (now - lastSuggestionTime) < suggestionCooldownMs) {
            return null  // Skip - on cooldown
        }
        
        // Update tracking
        lastSuggestionKey = key
        lastSuggestionTime = now
        
        return suggestion
    }
    
    /**
     * Generate suggestions based on activity (no sound required)
     */
    private fun generateActivitySuggestion(activity: String?, environment: EnvironmentType): FusionSuggestion? {
        if (activity == null) return null
        
        return when {
            // Driving safety
            activity == "driving" || (activity == "sitting" && environment == EnvironmentType.IN_VEHICLE) -> {
                FusionSuggestion(
                    type = FusionSuggestionType.CONTEXTUAL_INFO,
                    title = "🚗 Driving Mode",
                    message = "Drive safely. I'll handle notifications.",
                    priority = 3
                )
            }
            // Walking outdoors - be aware
            activity == "walking" && environment == EnvironmentType.OUTDOOR_STREET -> {
                FusionSuggestion(
                    type = FusionSuggestionType.CONTEXTUAL_INFO,
                    title = "🚶 Walking Outside",
                    message = "Stay aware of your surroundings.",
                    priority = 4
                )
            }
            else -> null
        }
    }
    
    /**
     * Create emergency alert suggestion
     */
    private fun createEmergencySuggestion(
        sound: DetectedSound,
        environment: EnvironmentType
    ): FusionSuggestion {
        val (title, message) = when (sound.label) {
            "siren" -> {
                if (environment == EnvironmentType.IN_VEHICLE) {
                    "Emergency Vehicle" to "Emergency vehicle nearby. Consider pulling over safely."
                } else {
                    "Siren Detected" to "Emergency vehicle in the area. Stay alert."
                }
            }
            "glass_breaking" -> {
                "Glass Breaking" to "Possible break-in detected. Check your surroundings."
            }
            "alarm" -> {
                "Alarm Detected" to "An alarm is sounding. Check if action is needed."
            }
            else -> {
                sound.label.replaceFirstChar { it.uppercase() } to "${sound.label} detected nearby."
            }
        }
        
        return FusionSuggestion(
            type = FusionSuggestionType.EMERGENCY_ALERT,
            title = "⚠️ $title",
            message = message,
            priority = 1
        )
    }
    
    /**
     * Create attention suggestion
     */
    private fun createAttentionSuggestion(
        sound: DetectedSound,
        context: UserContext
    ): FusionSuggestion {
        val (title, message) = when (sound.label) {
            "doorbell" -> {
                "Doorbell" to "Someone is at the door."
            }
            "baby_cry" -> {
                "Baby Crying" to "Baby needs attention."
            }
            else -> {
                sound.label.replaceFirstChar { it.uppercase() } to "${sound.label} detected."
            }
        }
        
        return FusionSuggestion(
            type = FusionSuggestionType.ATTENTION_NEEDED,
            title = "🔔 $title",
            message = message,
            priority = 2
        )
    }
    
    /**
     * Calculate overall confidence from all inputs
     */
    private fun calculateConfidence(
        context: UserContext,
        sounds: List<DetectedSound>
    ): Float {
        var totalConfidence = 0f
        var count = 0
        
        // Acoustic scene confidence
        if (context.acousticScene != null) {
            totalConfidence += context.acousticSceneConfidence
            count++
        }
        
        // Sound confidences
        sounds.forEach { sound ->
            totalConfidence += sound.confidence
            count++
        }
        
        // Activity confidence (placeholder)
        if (context.currentActivity != null) {
            totalConfidence += 0.8f
            count++
        }
        
        return if (count > 0) totalConfidence / count else 0f
    }
    
    /**
     * Clear sound cooldowns (call when resetting)
     */
    fun clearCooldowns() {
        recentSoundTimestamps.clear()
    }
}
