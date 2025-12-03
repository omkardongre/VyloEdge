package com.vyloedge.app.vision

import android.util.Log
import com.vyloedge.app.context.ContextManager
import com.vyloedge.app.ml.GemmaInferenceService
import com.vyloedge.app.tts.TextToSpeechService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Scene Narrator Service
 * 
 * Generates natural language descriptions of scenes for visually impaired users.
 * Combines object detection + audio context + LLM to create rich descriptions.
 * 
 * ## How It Works:
 * 1. Get detected objects from camera (ObjectDetectionService)
 * 2. Get audio context (sounds, acoustic scene)
 * 3. Use LLM to generate natural description
 * 4. Speak description via TTS
 * 
 * ## Key Difference from Img2LaTeX:
 * - Img2LaTeX: Math symbols → LaTeX code (for students)
 * - VyloEdge: Scene → Spoken description (for visually impaired)
 * 
 * ## ARM Optimization:
 * - Uses existing MediaPipe object detection (already ARM optimized)
 * - Uses existing Gemma LLM (already ARM optimized)
 * - Efficient prompt engineering for fast responses
 */
class SceneNarratorService(
    private val contextManager: ContextManager,
    private val llmService: GemmaInferenceService,
    private val ttsService: TextToSpeechService
) {
    companion object {
        private const val TAG = "SceneNarrator"
        private const val MIN_NARRATION_INTERVAL_MS = 5000L  // 5 seconds between narrations
        private const val MIN_OBJECTS_FOR_NARRATION = 1
    }
    
    private var lastNarrationTime = 0L
    private var lastNarratedObjects: Set<String> = emptySet()
    
    private val _isNarrating = MutableStateFlow(false)
    val isNarrating: StateFlow<Boolean> = _isNarrating.asStateFlow()
    
    private val _lastNarration = MutableStateFlow<String?>(null)
    val lastNarration: StateFlow<String?> = _lastNarration.asStateFlow()
    
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    /**
     * Enable/disable continuous narration mode
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        if (!enabled) {
            _lastNarration.value = null
        }
        Log.d(TAG, "Scene narration ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Generate scene description on demand
     * Called when user asks "what's in front of me?" or similar
     */
    suspend fun describeScene(): String {
        val context = contextManager.getCurrentContext()
        val objects = context.visibleObjects
        val sounds = context.recentSounds
        val scene = context.acousticScene
        val activity = context.currentActivity
        
        Log.d(TAG, "Describing scene: objects=$objects, sounds=$sounds, scene=$scene")
        
        // If no objects detected, give simple response
        if (objects.isEmpty()) {
            val response = buildNoObjectsResponse(sounds, scene)
            speakIfTTSEnabled(response)
            return response
        }
        
        // Generate rich description using LLM
        return generateLLMDescription(objects, sounds, scene, activity)
    }
    
    /**
     * Check if scene should be narrated (for continuous mode)
     * Only narrates if scene changed significantly
     */
    suspend fun checkAndNarrate(objects: List<String>) {
        if (!_isEnabled.value) return
        if (_isNarrating.value) return
        
        val now = System.currentTimeMillis()
        if (now - lastNarrationTime < MIN_NARRATION_INTERVAL_MS) return
        
        if (objects.size < MIN_OBJECTS_FOR_NARRATION) return
        
        // Check if scene changed significantly
        val currentSet = objects.toSet()
        val newObjects = currentSet - lastNarratedObjects
        val removedObjects = lastNarratedObjects - currentSet
        
        // Only narrate if significant change (new objects or many removed)
        if (newObjects.isEmpty() && removedObjects.size < 2) return
        
        // Narrate the scene
        _isNarrating.value = true
        try {
            val description = describeScene()
            _lastNarration.value = description
            lastNarrationTime = now
            lastNarratedObjects = currentSet
        } finally {
            _isNarrating.value = false
        }
    }
    
    /**
     * Generate simple response when no objects detected
     */
    private fun buildNoObjectsResponse(sounds: List<String>, scene: String?): String {
        return buildString {
            append("I don't see any clear objects right now. ")
            
            if (sounds.isNotEmpty()) {
                append("But I hear ${sounds.joinToString(", ")}. ")
            }
            
            if (scene != null) {
                append("You seem to be in a $scene environment.")
            }
        }
    }
    
    /**
     * Generate rich description using LLM
     */
    private suspend fun generateLLMDescription(
        objects: List<String>,
        sounds: List<String>,
        scene: String?,
        activity: String?
    ): String {
        // Check if LLM is ready
        if (!llmService.isReady()) {
            // Fallback to simple description
            return buildSimpleDescription(objects, sounds, scene)
        }
        
        // Build prompt optimized for accessibility
        val prompt = buildAccessibilityPrompt(objects, sounds, scene, activity)
        
        try {
            _isNarrating.value = true
            val response = llmService.generateResponse(prompt)
            speakIfTTSEnabled(response)
            _lastNarration.value = response
            return response
        } catch (e: Exception) {
            Log.e(TAG, "LLM description failed", e)
            // Fallback to simple description
            val fallback = buildSimpleDescription(objects, sounds, scene)
            speakIfTTSEnabled(fallback)
            return fallback
        } finally {
            _isNarrating.value = false
        }
    }
    
    /**
     * Build prompt for accessibility-focused scene description
     */
    private fun buildAccessibilityPrompt(
        objects: List<String>,
        sounds: List<String>,
        scene: String?,
        activity: String?
    ): String {
        return buildString {
            appendLine("You are helping a visually impaired person understand their surroundings.")
            appendLine("Describe the scene concisely and helpfully.")
            appendLine()
            appendLine("Objects detected: ${objects.joinToString(", ")}")
            
            if (sounds.isNotEmpty()) {
                appendLine("Sounds heard: ${sounds.joinToString(", ")}")
            }
            
            if (scene != null) {
                appendLine("Environment type: $scene")
            }
            
            if (activity != null && activity != "unknown") {
                appendLine("User is: $activity")
            }
            
            appendLine()
            appendLine("Provide a brief (1-2 sentences), helpful description focusing on:")
            appendLine("- What's around them")
            appendLine("- Any potential obstacles or hazards")
            appendLine("- Useful navigation hints")
            appendLine()
            appendLine("Description:")
        }.trimEnd()
    }
    
    /**
     * Build simple description without LLM (fallback)
     */
    private fun buildSimpleDescription(
        objects: List<String>,
        sounds: List<String>,
        scene: String?
    ): String {
        return buildString {
            // Group similar objects
            val objectCounts = objects.groupingBy { it }.eachCount()
            
            append("I see ")
            val descriptions = objectCounts.map { (obj, count) ->
                if (count > 1) "$count ${obj}s" else "a $obj"
            }
            append(descriptions.joinToString(", "))
            append(". ")
            
            if (sounds.isNotEmpty()) {
                append("I hear ${sounds.joinToString(", ")}. ")
            }
            
            if (scene != null) {
                append("This looks like a $scene environment.")
            }
        }
    }
    
    /**
     * Speak text if TTS is enabled
     */
    private fun speakIfTTSEnabled(text: String) {
        if (ttsService.isEnabled()) {
            ttsService.speak(text)
        }
    }
    
    /**
     * Quick narration for voice commands
     * Shorter, more immediate response
     */
    suspend fun quickNarration(): String {
        val context = contextManager.getCurrentContext()
        val objects = context.visibleObjects
        
        if (objects.isEmpty()) {
            val response = "I don't see anything clearly right now."
            speakIfTTSEnabled(response)
            return response
        }
        
        // Quick summary without LLM
        val response = buildString {
            val objectCounts = objects.groupingBy { it }.eachCount()
            append("I see ")
            val descriptions = objectCounts.map { (obj, count) ->
                if (count > 1) "$count ${obj}s" else "a $obj"
            }
            append(descriptions.joinToString(", "))
            append(".")
        }
        
        speakIfTTSEnabled(response)
        _lastNarration.value = response
        return response
    }
    
    /**
     * Reset state
     */
    fun reset() {
        _isEnabled.value = false
        _isNarrating.value = false
        _lastNarration.value = null
        lastNarratedObjects = emptySet()
        lastNarrationTime = 0L
    }
}
