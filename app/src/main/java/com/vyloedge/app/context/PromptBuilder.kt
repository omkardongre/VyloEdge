package com.vyloedge.app.context

import android.util.Log

/**
 * Builds context-aware prompts for LLM
 * Aggregates multimodal context into structured prompts
 */
class PromptBuilder {
    
    companion object {
        private const val TAG = "PromptBuilder"
    }
    
    /**
     * Build a contextual prompt with all available information
     * This is the main prompt builder that includes all sensor context
     */
    fun buildContextualPrompt(
        userQuery: String,
        context: UserContext
    ): String {
        val contextSection = buildContextSection(context)
        
        Log.d(TAG, "Building contextual prompt with: $contextSection")
        
        return """
You are VyloEdge, a personal AI assistant running on an Android phone.
You have access to real-time sensor data from the user's device.
Use this context to provide helpful, relevant responses.

$contextSection
User: $userQuery
Assistant:""".trimIndent()
    }
    
    /**
     * Build context section from UserContext
     * Public for RAG integration
     */
    fun buildContextSection(context: UserContext): String {
        val parts = mutableListOf<String>()
        
        // Activity (from accelerometer/gyroscope)
        context.currentActivity?.let { activity ->
            if (activity.isNotBlank() && activity != "unknown") {
                parts.add("User activity: $activity (detected from motion sensors)")
            }
        }
        
        // Acoustic scene (environment type from audio classification)
        context.acousticScene?.let { scene ->
            if (scene.isNotBlank()) {
                parts.add("Environment type: $scene")
            }
        }
        
        // Audio environment (specific sounds detected)
        if (context.recentSounds.isNotEmpty()) {
            val sounds = context.recentSounds.filter { it.isNotBlank() }
            if (sounds.isNotEmpty()) {
                parts.add("Detected sounds: ${sounds.joinToString(", ")}")
            }
        }
        
        // Vision (objects detected by camera)
        if (context.visibleObjects.isNotEmpty()) {
            val objects = context.visibleObjects.filter { it.isNotBlank() }
            if (objects.isNotEmpty()) {
                parts.add("Camera sees: ${objects.joinToString(", ")}")
            }
        }
        
        // Time
        if (context.timeOfDay.isNotEmpty()) {
            parts.add("Time: ${context.timeOfDay}")
        }
        
        // Location (if available)
        context.location?.label?.let { label ->
            if (label.isNotBlank()) {
                parts.add("Location: $label")
            }
        }
        
        // Health/Stress context (from rPPG analysis)
        context.stressLevel?.let { stress ->
            if (stress.isNotBlank()) {
                val fatigueInfo = context.fatigueLevel?.let { " (fatigue: $it)" } ?: ""
                parts.add("User wellbeing: stress level is $stress$fatigueInfo")
            }
        }
        
        // Health alert if present
        context.healthAlertMessage?.let { alert ->
            if (alert.isNotBlank()) {
                parts.add("Health note: $alert")
            }
        }
        
        val result = if (parts.isEmpty()) {
            ""
        } else {
            "Current context:\n- ${parts.joinToString("\n- ")}\n"
        }
        
        Log.d(TAG, "Context section: $result")
        return result
    }
    
    /**
     * Build prompt for "point and ask" scenarios
     * When user points camera and asks "what's that?"
     */
    fun buildPointAndAskPrompt(
        userQuery: String,
        visibleObjects: List<String>
    ): String {
        val objects = visibleObjects.filter { it.isNotBlank() }
        Log.d(TAG, "Building point-and-ask prompt with objects: $objects")
        
        return """
You are VyloEdge. The user is pointing their phone camera and asking about what they see.

Objects detected in camera: ${objects.joinToString(", ")}

User: $userQuery
Assistant: Based on what I can see in the camera,""".trimIndent()
    }
    
    /**
     * Build simple prompt without context
     * Fallback for when no context is available
     */
    fun buildSimplePrompt(userQuery: String): String {
        Log.d(TAG, "Building simple prompt (no context)")
        return """
You are VyloEdge, a personal AI assistant running on an Android phone.

User: $userQuery
Assistant:""".trimIndent()
    }
    
    /**
     * Detect if query is a "pointing" question
     */
    fun isPointingQuestion(query: String): Boolean {
        val lowerQuery = query.lowercase()
        val isPointing = lowerQuery.contains("what") && (
            lowerQuery.contains("this") ||
            lowerQuery.contains("that") ||
            lowerQuery.contains("see") ||
            lowerQuery.contains("looking at") ||
            lowerQuery.contains("front of me") ||
            lowerQuery.contains("camera")
        )
        Log.d(TAG, "Is pointing question '$query': $isPointing")
        return isPointing
    }
}
