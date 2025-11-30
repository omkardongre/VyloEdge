package com.vyloedge.app.accessibility

import android.content.Context
import android.util.Log
import com.vyloedge.app.tts.TextToSpeechService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Visual Accessibility Service
 * 
 * Provides real-time assistance for visually impaired users:
 * - Scene description (what's in front of the camera)
 * - Object detection with spatial audio cues
 * - Text reading (OCR)
 * - Currency recognition
 * - Face recognition for familiar people
 * - Navigation assistance
 * 
 * Uses Edge Impulse models + on-device LLM for intelligent descriptions
 */
class VisualAccessibilityService(
    private val context: Context,
    private val ttsService: TextToSpeechService
) {
    
    companion object {
        private const val TAG = "VisualAccessibility"
        
        // Object categories important for navigation
        val NAVIGATION_OBJECTS = setOf(
            "person", "car", "bicycle", "motorcycle", "bus", "truck",
            "traffic light", "stop sign", "stairs", "door", "chair", "table"
        )
        
        // Obstacle categories
        val OBSTACLES = setOf(
            "chair", "table", "couch", "bed", "potted plant", "suitcase",
            "backpack", "umbrella", "bench", "fire hydrant", "parking meter"
        )
        
        // Currency (basic - can be enhanced with dedicated model)
        val CURRENCY_COLORS = mapOf(
            "green" to "Possibly a dollar bill",
            "blue" to "Possibly a 100 dollar bill"
        )
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private val _currentMode = MutableStateFlow(AccessibilityMode.SCENE_DESCRIPTION)
    val currentMode: StateFlow<AccessibilityMode> = _currentMode.asStateFlow()
    
    private val _lastDescription = MutableStateFlow("")
    val lastDescription: StateFlow<String> = _lastDescription.asStateFlow()
    
    // Cooldown to prevent repetitive announcements
    private var lastAnnouncementTime = 0L
    private val announcementCooldownMs = 3000L
    
    // Tracked objects to announce only new ones
    private val recentlyAnnounced = mutableSetOf<String>()
    private var lastObjectClearTime = 0L
    
    /**
     * Enable/disable accessibility mode
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        if (enabled) {
            ttsService.speak("Visual accessibility mode enabled. Point your camera to explore.")
        } else {
            ttsService.speak("Visual accessibility mode disabled.")
        }
        Log.i(TAG, "Visual accessibility ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Set accessibility mode
     */
    fun setMode(mode: AccessibilityMode) {
        _currentMode.value = mode
        val modeDescription = when (mode) {
            AccessibilityMode.SCENE_DESCRIPTION -> "Scene description mode. I'll describe what I see."
            AccessibilityMode.NAVIGATION -> "Navigation mode. I'll alert you to obstacles."
            AccessibilityMode.TEXT_READING -> "Text reading mode. Point at text to read it."
            AccessibilityMode.OBJECT_FINDER -> "Object finder mode. Tell me what you're looking for."
        }
        ttsService.speak(modeDescription)
    }
    
    /**
     * Process detected objects and provide audio feedback
     */
    fun processDetectedObjects(objects: List<DetectedObject>) {
        if (!_isEnabled.value) return
        
        val currentTime = System.currentTimeMillis()
        
        // Clear old announcements periodically
        if (currentTime - lastObjectClearTime > 10000) {
            recentlyAnnounced.clear()
            lastObjectClearTime = currentTime
        }
        
        when (_currentMode.value) {
            AccessibilityMode.SCENE_DESCRIPTION -> {
                announceScene(objects, currentTime)
            }
            AccessibilityMode.NAVIGATION -> {
                announceObstacles(objects, currentTime)
            }
            AccessibilityMode.TEXT_READING -> {
                // Handled separately via OCR
            }
            AccessibilityMode.OBJECT_FINDER -> {
                // Handled via voice command
            }
        }
    }
    
    /**
     * Announce scene description
     */
    private fun announceScene(objects: List<DetectedObject>, currentTime: Long) {
        if (currentTime - lastAnnouncementTime < announcementCooldownMs) return
        if (objects.isEmpty()) return
        
        // Group objects by type
        val objectCounts = objects.groupBy { it.label }.mapValues { it.value.size }
        
        // Build natural description
        val description = buildSceneDescription(objectCounts)
        
        if (description.isNotBlank() && description != _lastDescription.value) {
            _lastDescription.value = description
            ttsService.speak(description)
            lastAnnouncementTime = currentTime
            Log.d(TAG, "Scene: $description")
        }
    }
    
    private fun buildSceneDescription(objectCounts: Map<String, Int>): String {
        if (objectCounts.isEmpty()) return ""
        
        val parts = mutableListOf<String>()
        
        // People first (most important)
        objectCounts["person"]?.let { count ->
            parts.add(if (count == 1) "one person" else "$count people")
        }
        
        // Then other objects
        for ((label, count) in objectCounts) {
            if (label == "person") continue
            val objectName = if (count == 1) label else "${label}s"
            parts.add(if (count == 1) "a $objectName" else "$count $objectName")
        }
        
        return when {
            parts.isEmpty() -> ""
            parts.size == 1 -> "I see ${parts[0]}."
            parts.size == 2 -> "I see ${parts[0]} and ${parts[1]}."
            else -> "I see ${parts.dropLast(1).joinToString(", ")}, and ${parts.last()}."
        }
    }
    
    /**
     * Announce obstacles for navigation
     */
    private fun announceObstacles(objects: List<DetectedObject>, currentTime: Long) {
        // Find obstacles in path (center of view, close)
        val obstacles = objects.filter { 
            OBSTACLES.contains(it.label.lowercase()) || NAVIGATION_OBJECTS.contains(it.label.lowercase())
        }
        
        for (obj in obstacles) {
            // Only announce new obstacles or if they've moved significantly
            val objKey = "${obj.label}_${obj.position}"
            if (recentlyAnnounced.contains(objKey)) continue
            
            val direction = getDirectionFromPosition(obj.centerX, obj.centerY)
            val distance = estimateDistance(obj.boundingBoxArea)
            
            val announcement = buildObstacleAnnouncement(obj.label, direction, distance)
            
            if (announcement.isNotBlank()) {
                ttsService.speak(announcement)
                recentlyAnnounced.add(objKey)
                lastAnnouncementTime = currentTime
                Log.d(TAG, "Obstacle: $announcement")
            }
        }
    }
    
    private fun buildObstacleAnnouncement(label: String, direction: String, distance: String): String {
        // Prioritize important warnings
        return when (label.lowercase()) {
            "person" -> "Person $direction, $distance."
            "car", "truck", "bus" -> "Warning! Vehicle $direction."
            "bicycle", "motorcycle" -> "$label $direction."
            "stairs" -> "Stairs $direction."
            "door" -> "Door $direction."
            in OBSTACLES -> "$label $direction, $distance."
            else -> ""
        }
    }
    
    private fun getDirectionFromPosition(centerX: Float, centerY: Float): String {
        // Assume normalized coordinates (0-1)
        return when {
            centerX < 0.33f -> "on your left"
            centerX > 0.67f -> "on your right"
            else -> "ahead"
        }
    }
    
    private fun estimateDistance(boundingBoxArea: Float): String {
        // Larger bounding box = closer object
        return when {
            boundingBoxArea > 0.3f -> "very close"
            boundingBoxArea > 0.15f -> "nearby"
            boundingBoxArea > 0.05f -> "ahead"
            else -> "in the distance"
        }
    }
    
    /**
     * Process OCR text for reading
     */
    fun processOCRText(text: String) {
        if (!_isEnabled.value) return
        if (_currentMode.value != AccessibilityMode.TEXT_READING) return
        if (text.isBlank()) return
        
        val cleanText = text.trim()
        if (cleanText.length > 3) { // Ignore very short text (noise)
            ttsService.speak("Text says: $cleanText")
            Log.d(TAG, "OCR: $cleanText")
        }
    }
    
    /**
     * Search for specific object
     */
    fun findObject(targetObject: String, detectedObjects: List<DetectedObject>) {
        if (!_isEnabled.value) return
        
        val found = detectedObjects.find { 
            it.label.lowercase().contains(targetObject.lowercase())
        }
        
        if (found != null) {
            val direction = getDirectionFromPosition(found.centerX, found.centerY)
            ttsService.speak("Found ${found.label} $direction.")
        } else {
            ttsService.speak("$targetObject not found. Try moving your camera.")
        }
    }
    
    /**
     * Provide detailed scene description using LLM
     */
    suspend fun getDetailedSceneDescription(
        objects: List<DetectedObject>,
        llmDescriber: suspend (String) -> String
    ): String {
        if (objects.isEmpty()) return "I don't see anything clearly."
        
        val objectList = objects.map { it.label }.distinct().joinToString(", ")
        val prompt = "Briefly describe a scene containing: $objectList. Keep it under 30 words, helpful for a visually impaired person."
        
        return try {
            llmDescriber(prompt)
        } catch (e: Exception) {
            buildSceneDescription(objects.groupBy { it.label }.mapValues { it.value.size })
        }
    }
    
    fun release() {
        scope.cancel()
    }
}

/**
 * Accessibility modes
 */
enum class AccessibilityMode {
    SCENE_DESCRIPTION,  // General scene description
    NAVIGATION,         // Obstacle detection and warnings
    TEXT_READING,       // OCR mode
    OBJECT_FINDER       // Find specific objects
}

/**
 * Detected object with spatial information
 */
data class DetectedObject(
    val label: String,
    val confidence: Float,
    val centerX: Float,        // Normalized 0-1
    val centerY: Float,        // Normalized 0-1
    val boundingBoxArea: Float, // Normalized area for distance estimation
    val position: String = ""   // "left", "center", "right"
)
