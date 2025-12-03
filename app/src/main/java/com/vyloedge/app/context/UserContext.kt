package com.vyloedge.app.context

/**
 * Represents aggregated user context from all sensors and perception systems
 * Used for building context-aware LLM prompts
 */
data class UserContext(
    // Activity recognition (from Edge Impulse IMU model)
    val currentActivity: String? = null,  // sitting, walking, running, etc.
    
    // Audio classification (from Edge Impulse audio model)
    val recentSounds: List<String> = emptyList(), // doorbell, music, speech, etc.
    
    // Acoustic scene classification (from Edge Impulse acoustic model)
    val acousticScene: String? = null,  // indoor, car, cafe, street, transit
    val acousticSceneConfidence: Float = 0f,
    
    // Vision detection (from MediaPipe object detection)
    val visibleObjects: List<String> = emptyList(), // laptop, cup, person, etc.
    
    // Time context
    val timeOfDay: String = "",  // morning, afternoon, evening, night
    val timestamp: Long = System.currentTimeMillis(),
    
    // Location context (optional - for future use)
    val location: LocationContext? = null,
    
    // Device state
    val batteryLevel: Int = 0,
    val networkAvailable: Boolean = false,
    
    // Conversation history (last N messages for context)
    val recentMessages: List<String> = emptyList(),
    
    // Health/Stress context (from rPPG analysis)
    val stressLevel: String? = null,       // low, medium, high
    val stressScore: Int = 0,              // 0-100
    val fatigueLevel: String? = null,      // none, mild, moderate, severe
    val healthAlertMessage: String? = null // Proactive health message if needed
)

/**
 * Location context for geographical awareness
 */
data class LocationContext(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float,
    val label: String? = null  // "home", "office", "gym" (user-defined labels)
)
