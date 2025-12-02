package com.vyloedge.app.intelligence

/**
 * Fused context combining all sensor inputs with intelligent interpretation
 * 
 * This represents the unified understanding of user's situation by combining:
 * - Audio events (Edge Impulse)
 * - Activity recognition (Edge Impulse)
 * - Acoustic scene (Edge Impulse)
 * - Gesture control (Edge Impulse)
 */
data class FusedContext(
    val environment: EnvironmentType,
    val userActivity: String,
    val activityConfidence: Float,
    val detectedSounds: List<DetectedSound>,
    val acousticScene: String?,
    val currentGesture: String?,
    val contextSummary: String,
    val fusionSuggestion: FusionSuggestion?,
    val overallConfidence: Float,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Environment type derived from acoustic scene + audio events
 */
enum class EnvironmentType {
    INDOOR_QUIET,
    INDOOR_BUSY,
    OUTDOOR_STREET,
    IN_VEHICLE,
    TRANSIT,
    UNKNOWN;
    
    companion object {
        fun fromAcousticScene(scene: String?): EnvironmentType {
            return when (scene?.lowercase()) {
                "indoor" -> INDOOR_QUIET
                "cafe" -> INDOOR_BUSY
                "car" -> IN_VEHICLE
                "street" -> OUTDOOR_STREET
                "transit" -> TRANSIT
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Detected sound with priority classification
 */
data class DetectedSound(
    val label: String,
    val confidence: Float,
    val priority: SoundPriority,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Sound priority for determining alert importance
 */
enum class SoundPriority {
    EMERGENCY,    // siren, alarm, glass_breaking
    ATTENTION,    // doorbell, baby_cry
    INFORMATIONAL // speech, other sounds
}

/**
 * Fusion-generated suggestion based on combined context
 * (Separate from ProactiveSuggestion in ProactiveAssistant)
 */
data class FusionSuggestion(
    val type: FusionSuggestionType,
    val title: String,
    val message: String,
    val priority: Int,  // 1 = highest
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Types of fusion suggestions
 */
enum class FusionSuggestionType {
    EMERGENCY_ALERT,
    ATTENTION_NEEDED,
    CONTEXTUAL_INFO,
    HEALTH_REMINDER
}
