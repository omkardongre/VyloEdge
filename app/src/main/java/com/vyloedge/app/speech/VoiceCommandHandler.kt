package com.vyloedge.app.speech

import android.util.Log
import com.vyloedge.app.context.ContextManager
import com.vyloedge.app.intelligence.ContextFusionEngine
import com.vyloedge.app.ml.GemmaInferenceService
import com.vyloedge.app.tts.TextToSpeechService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Voice Command Handler
 * 
 * Processes voice input with wake word detection and command recognition.
 * Uses fused context from Edge Impulse models for intelligent responses.
 * 
 * Wake words: "assistant", "hello", "listen"
 * 
 * Commands:
 * - "what do you hear" → Speaks detected sounds
 * - "what's around me" → Speaks full context (activity, sounds, stress)
 * - "what am I doing" → Speaks current activity
 * - "how stressed am I" / "check my stress" → Speaks stress/fatigue level
 * - "what do you see" / "describe scene" → Speaks visible objects (Scene Narrator)
 * - "emergency" → Triggers emergency mode
 * - "stop" → Stops listening
 * - Any other text → Passed to LLM for response
 */
class VoiceCommandHandler(
    private val contextManager: ContextManager,
    private val fusionEngine: ContextFusionEngine,
    private val llmService: GemmaInferenceService,
    private val ttsService: TextToSpeechService
) {
    companion object {
        private const val TAG = "VoiceCommand"
        // Simple wake words that are easy to detect
        // Includes common misrecognitions of "vylo" like "vilo", "bilo", "file"
        private val WAKE_WORDS = listOf(
            "assistant", "hello", "listen",  // Simple words
            "hey vylo", "hi vylo", "okay vylo",  // Original
            "hey vilo", "hi vilo", "hey bilo",  // Common misrecognitions
            "hey file", "hi file", "hey while"  // More misrecognitions
        )
        private const val ACTIVE_TIMEOUT_MS = 15_000L  // 15 seconds to give command
        private const val WAKE_WORD_COOLDOWN_MS = 3_000L  // 3 seconds between wake word activations
    }
    
    private var lastWakeWordTime: Long = 0
    
    private val _isActive = MutableStateFlow(false)
    val isActive: StateFlow<Boolean> = _isActive.asStateFlow()
    
    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()
    
    private val _lastCommand = MutableStateFlow<String?>(null)
    val lastCommand: StateFlow<String?> = _lastCommand.asStateFlow()
    
    private val _lastResponse = MutableStateFlow<String?>(null)
    val lastResponse: StateFlow<String?> = _lastResponse.asStateFlow()
    
    private var activationTime: Long = 0
    
    // Command patterns mapped to handlers
    private val commandPatterns = mapOf(
        listOf("what do you hear", "what sounds", "any sounds") to "hear",
        listOf("what's around me", "whats around me", "describe surroundings", "where am i") to "around",
        listOf("what am i doing", "my activity", "current activity") to "activity",
        listOf("how stressed", "check my stress", "am i stressed", "stress level", "how am i feeling", "am i tired", "fatigue level") to "stress",
        listOf("what do you see", "what's in front", "whats in front", "describe scene", "what can you see", "look around") to "see",
        listOf("emergency", "help me", "call for help") to "emergency",
        listOf("stop", "cancel", "never mind") to "stop"
    )
    
    /**
     * Process voice input text
     * Returns true if input was handled as voice command, false if should go to chat
     * 
     * Flow:
     * 1. If TTS is enabled, voice commands work directly (no wake word needed)
     * 2. Commands like "what do you hear" are handled and spoken
     * 3. Non-commands go to LLM and response is spoken
     */
    suspend fun processInput(text: String): Boolean {
        val lower = text.lowercase().trim()
        Log.d(TAG, "Processing: $lower")
        
        // Check for wake word first (optional activation)
        if (containsWakeWord(lower)) {
            activate()
            return true
        }
        
        // Check if TTS is enabled - if so, handle voice commands directly
        val ttsEnabled = ttsService.isEnabled()
        
        // Find command type
        val commandType = findCommandType(lower)
        
        // If it's a known command and TTS is enabled, handle it
        if (commandType != null && ttsEnabled) {
            Log.i(TAG, "Voice command detected: $commandType")
            _lastCommand.value = text
            _isProcessing.value = true
            
            try {
                when (commandType) {
                    "hear" -> handleWhatDoYouHear()
                    "around" -> handleWhatsAroundMe()
                    "activity" -> handleWhatAmIDoing()
                    "stress" -> handleStressCheck()
                    "see" -> handleWhatDoYouSee()
                    "emergency" -> handleEmergency()
                    "stop" -> handleStop()
                }
                return true
            } finally {
                _isProcessing.value = false
            }
        }
        
        // If wake word was said previously and still active, handle as command
        if (isActiveAndValid()) {
            _lastCommand.value = text
            _isProcessing.value = true
            
            try {
                if (commandType != null) {
                    when (commandType) {
                        "hear" -> handleWhatDoYouHear()
                        "around" -> handleWhatsAroundMe()
                        "activity" -> handleWhatAmIDoing()
                        "stress" -> handleStressCheck()
                        "see" -> handleWhatDoYouSee()
                        "emergency" -> handleEmergency()
                        "stop" -> handleStop()
                    }
                } else {
                    // Pass to LLM with context
                    return handleLlmQuery(text)
                }
                return true
            } finally {
                _isProcessing.value = false
                _isActive.value = false
            }
        }
        
        // Not a voice command, let chat handle it
        return false
    }
    
    /**
     * Check if text contains wake word
     */
    private fun containsWakeWord(text: String): Boolean {
        return WAKE_WORDS.any { text.contains(it) }
    }
    
    /**
     * Activate voice command mode
     * Only activates if not already active and cooldown has passed
     */
    private fun activate() {
        val now = System.currentTimeMillis()
        
        // Prevent repeated activation (already active)
        if (_isActive.value) {
            Log.d(TAG, "Already active, skipping activation")
            return
        }
        
        // Prevent rapid re-activation (cooldown)
        if (now - lastWakeWordTime < WAKE_WORD_COOLDOWN_MS) {
            Log.d(TAG, "Wake word on cooldown, skipping")
            return
        }
        
        _isActive.value = true
        activationTime = now
        lastWakeWordTime = now
        Log.i(TAG, "Activated - listening for command")
        
        ttsService.speak("I'm listening")
    }
    
    /**
     * Check if still active (within timeout)
     */
    private fun isActiveAndValid(): Boolean {
        if (!_isActive.value) return false
        
        val elapsed = System.currentTimeMillis() - activationTime
        if (elapsed > ACTIVE_TIMEOUT_MS) {
            _isActive.value = false
            Log.d(TAG, "Timed out")
            return false
        }
        
        return true
    }
    
    /**
     * Find matching command type
     */
    private fun findCommandType(text: String): String? {
        for ((patterns, type) in commandPatterns) {
            if (patterns.any { text.contains(it) }) {
                return type
            }
        }
        return null
    }
    
    /**
     * Handle "what do you hear" command
     */
    private fun handleWhatDoYouHear() {
        val context = contextManager.getCurrentContext()
        val sounds = context.recentSounds
        
        val response = if (sounds.isEmpty()) {
            "I don't hear any notable sounds right now."
        } else {
            "I hear ${sounds.joinToString(", ")}."
        }
        
        _lastResponse.value = response
        ttsService.speak(response)
        Log.i(TAG, "What do you hear: $response")
    }
    
    /**
     * Handle "what's around me" command - uses fused context including stress
     */
    private fun handleWhatsAroundMe() {
        val fused = fusionEngine.fusedContext.value
        val context = contextManager.getCurrentContext()
        
        val response = buildString {
            // Activity
            val activity = fused?.userActivity ?: context.currentActivity
            if (activity != null && activity != "unknown") {
                append("You are $activity. ")
            }
            
            // Environment
            val scene = fused?.acousticScene ?: context.acousticScene
            if (scene != null) {
                append("You're in a $scene environment. ")
            }
            
            // Sounds
            val sounds = fused?.detectedSounds?.map { it.label } ?: context.recentSounds
            if (sounds.isNotEmpty()) {
                append("I hear ${sounds.joinToString(", ")}. ")
            }
            
            // Stress level (if available)
            val stressLevel = context.stressLevel
            if (stressLevel != null && stressLevel.isNotBlank()) {
                when (stressLevel.lowercase()) {
                    "low" -> append("You seem relaxed. ")
                    "high" -> append("You appear stressed. ")
                    // Don't mention medium stress - it's normal
                }
            }
            
            // Time
            val time = context.timeOfDay
            if (time.isNotEmpty()) {
                append("It's $time.")
            }
            
            if (isEmpty()) {
                append("I'm still gathering information about your surroundings.")
            }
        }
        
        _lastResponse.value = response
        ttsService.speak(response)
        Log.i(TAG, "What's around me: $response")
    }
    
    /**
     * Handle "what am I doing" command
     */
    private fun handleWhatAmIDoing() {
        val fused = fusionEngine.fusedContext.value
        val activity = fused?.userActivity ?: contextManager.getCurrentContext().currentActivity
        
        val response = if (activity != null && activity != "unknown") {
            "You appear to be $activity."
        } else {
            "I'm not sure what you're doing right now."
        }
        
        _lastResponse.value = response
        ttsService.speak(response)
        Log.i(TAG, "What am I doing: $response")
    }
    
    /**
     * Handle "check my stress" / "how stressed am I" command
     * Uses rPPG-based stress detection data from context
     * 
     * Note: Stress detection requires front camera access which needs to be
     * enabled separately from the main object detection camera (back camera).
     */
    private fun handleStressCheck() {
        val context = contextManager.getCurrentContext()
        val stressLevel = context.stressLevel
        val fatigueLevel = context.fatigueLevel
        val stressScore = context.stressScore
        
        val response = buildString {
            if (stressLevel != null && stressLevel.isNotBlank() && stressLevel.lowercase() != "unknown") {
                when (stressLevel.lowercase()) {
                    "low" -> append("You seem relaxed. Your stress level is low. ")
                    "medium" -> append("Your stress level appears normal. ")
                    "high" -> append("You seem stressed. Consider taking a moment to relax. ")
                    else -> append("Your stress level is $stressLevel. ")
                }
                
                // Add fatigue info if present
                if (fatigueLevel != null && fatigueLevel.lowercase() != "none") {
                    when (fatigueLevel.lowercase()) {
                        "mild" -> append("You might be getting a bit tired.")
                        "moderate" -> append("You appear fatigued. A break would help.")
                        "severe" -> append("You seem very tired. Please rest soon.")
                    }
                }
            } else {
                // Stress detection not active - guide user to enable it
                append("To check your stress level, open the menu and tap 'Check Stress Level'. ")
                append("This will use the front camera to analyze your heart rate.")
            }
        }
        
        _lastResponse.value = response
        ttsService.speak(response)
        Log.i(TAG, "Stress check: $response (score: $stressScore)")
    }
    
    /**
     * Handle "what do you see" / "describe scene" command
     * Uses object detection context for scene description
     */
    private fun handleWhatDoYouSee() {
        val context = contextManager.getCurrentContext()
        val objects = context.visibleObjects
        val scene = context.acousticScene
        
        val response = buildString {
            if (objects.isEmpty()) {
                append("I don't see any clear objects right now. ")
                if (scene != null) {
                    append("But based on sounds, you seem to be in a $scene environment.")
                } else {
                    append("Make sure the camera is enabled and pointed at something.")
                }
            } else {
                // Group and count objects
                val objectCounts = objects.groupingBy { it }.eachCount()
                
                append("I see ")
                val descriptions = objectCounts.map { (obj, count) ->
                    if (count > 1) "$count ${obj}s" else "a $obj"
                }
                append(descriptions.joinToString(", "))
                append(". ")
                
                // Add context if available
                if (scene != null) {
                    append("This looks like a $scene environment.")
                }
            }
        }
        
        _lastResponse.value = response
        ttsService.speak(response)
        Log.i(TAG, "What do you see: $response")
    }
    
    /**
     * Handle emergency command
     */
    private fun handleEmergency() {
        val response = "Emergency mode activated. Stay calm."
        _lastResponse.value = response
        ttsService.speak(response)
        Log.i(TAG, "Emergency triggered via voice")
        // Note: Actual emergency handling is done by EmergencyDetectionService
    }
    
    /**
     * Handle stop command
     */
    private fun handleStop() {
        _isActive.value = false
        _lastResponse.value = "Stopped."
        ttsService.speak("Okay, stopped.")
        Log.i(TAG, "Stopped via voice command")
    }
    
    /**
     * Handle query that should go to LLM
     * Returns false to indicate chat should handle it
     */
    private suspend fun handleLlmQuery(text: String): Boolean {
        // Check if LLM is ready
        if (!llmService.isReady()) {
            ttsService.speak("The AI model is not ready yet.")
            return true
        }
        
        // Build context-aware prompt
        val fused = fusionEngine.fusedContext.value
        val contextPrompt = if (fused != null) {
            """
Context: User is ${fused.userActivity} in ${fused.environment.name.lowercase().replace("_", " ")} environment.
${if (fused.detectedSounds.isNotEmpty()) "Sounds: ${fused.detectedSounds.joinToString { it.label }}" else ""}

User says: $text

Respond briefly (1-2 sentences).
            """.trimIndent()
        } else {
            text
        }
        
        try {
            ttsService.speak("Let me think...")
            
            val response = llmService.generateResponse(contextPrompt)
            _lastResponse.value = response
            ttsService.speak(response)
            
            Log.i(TAG, "LLM response: $response")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "LLM error: ${e.message}")
            ttsService.speak("Sorry, I couldn't process that.")
            return true
        }
    }
    
    /**
     * Force deactivate
     */
    fun deactivate() {
        _isActive.value = false
        _isProcessing.value = false
    }
}
